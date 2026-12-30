#!/usr/bin/env node
// node tools/export-store-graphics.js -> writes Google Play store graphics to store/ (zero dependencies)
// Sources:
//   - android/app/src/main/res/drawable/ic_launcher_foreground.xml
//   - android/app/src/main/res/values/colors.xml
//   - android/shared/src/commonMain/composeResources/font/*.ttf
// Outputs:
//   - store/icon-512.png        512 x 512, 32-bit RGBA PNG (<= 1024 KB)
//   - store/feature-graphic.png 1024 x 500, 24-bit RGB PNG with no transparency
'use strict';

const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const root = path.join(__dirname, '..');
const storeDir = path.join(root, 'store');
const resDir = path.join(root, 'android', 'app', 'src', 'main', 'res');
const fontDir = path.join(root, 'android', 'shared', 'src', 'commonMain', 'composeResources', 'font');

// ── PNG encoder ──────────────────────────────────────────────────────────────
const crcTable = new Uint32Array(256);
for (let n = 0; n < 256; n++) {
  let c = n;
  for (let k = 0; k < 8; k++) c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1);
  crcTable[n] = c >>> 0;
}
function crc32(buf) {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) c = crcTable[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
  return (~c) >>> 0;
}
function pngChunk(type, data) {
  const body = Buffer.concat([Buffer.from(type, 'ascii'), data]);
  const len = Buffer.alloc(4);
  const sum = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  sum.writeUInt32BE(crc32(body), 0);
  return Buffer.concat([len, body, sum]);
}
function encodePng(w, h, rgbBuf, colorType) {
  const bpp = colorType === 6 ? 4 : 3;
  const stride = w * bpp;
  const raw = Buffer.alloc(h * (stride + 1));
  for (let y = 0; y < h; y++) {
    raw[y * (stride + 1)] = 0; // None filter
    if (bpp === 3) {
      rgbBuf.copy(raw, y * (stride + 1) + 1, y * w * 3, (y + 1) * w * 3);
    } else {
      let dst = y * (stride + 1) + 1;
      let src = y * w * 3;
      for (let x = 0; x < w; x++) {
        raw[dst++] = rgbBuf[src++];
        raw[dst++] = rgbBuf[src++];
        raw[dst++] = rgbBuf[src++];
        raw[dst++] = 255;
      }
    }
  }
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0);
  ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8; // bitDepth
  ihdr[9] = colorType; // 2 = 24-bit RGB, 6 = 32-bit RGBA
  return Buffer.concat([
    Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    pngChunk('IHDR', ihdr),
    pngChunk('IDAT', zlib.deflateSync(raw, { level: 9 })),
    pngChunk('IEND', Buffer.alloc(0)),
  ]);
}

// ── Color & anti-aliased RGB canvas ──────────────────────────────────────────
function parseHex(hex) {
  const s = hex.replace('#', '');
  return [
    parseInt(s.slice(0, 2), 16),
    parseInt(s.slice(2, 4), 16),
    parseInt(s.slice(4, 6), 16),
  ];
}

class Canvas {
  constructor(w, h, bgHex) {
    this.w = w;
    this.h = h;
    this.buf = Buffer.alloc(w * h * 3);
    const [r, g, b] = parseHex(bgHex);
    for (let i = 0; i < w * h; i++) {
      this.buf[i * 3] = r;
      this.buf[i * 3 + 1] = g;
      this.buf[i * 3 + 2] = b;
    }
  }

  blendPixel(x, y, col, alpha) {
    if (alpha <= 0 || x < 0 || y < 0 || x >= this.w || y >= this.h) return;
    const o = (y * this.w + x) * 3;
    if (alpha >= 1) {
      this.buf[o] = col[0];
      this.buf[o + 1] = col[1];
      this.buf[o + 2] = col[2];
      return;
    }
    const inv = 1 - alpha;
    this.buf[o] = Math.round(col[0] * alpha + this.buf[o] * inv);
    this.buf[o + 1] = Math.round(col[1] * alpha + this.buf[o + 1] * inv);
    this.buf[o + 2] = Math.round(col[2] * alpha + this.buf[o + 2] * inv);
  }

  fillEllipse(cx, cy, rx, ry, hex, opacity = 1) {
    const col = parseHex(hex);
    const x0 = Math.max(0, Math.floor(cx - rx - 1));
    const x1 = Math.min(this.w - 1, Math.ceil(cx + rx + 1));
    const y0 = Math.max(0, Math.floor(cy - ry - 1));
    const y1 = Math.min(this.h - 1, Math.ceil(cy + ry + 1));
    const ss = 4;
    for (let y = y0; y <= y1; y++) {
      for (let x = x0; x <= x1; x++) {
        let hits = 0;
        for (let sy = 0; sy < ss; sy++) {
          const dy = (y + (sy + 0.5) / ss - cy) / ry;
          const dy2 = dy * dy;
          for (let sx = 0; sx < ss; sx++) {
            const dx = (x + (sx + 0.5) / ss - cx) / rx;
            if (dx * dx + dy2 <= 1) hits++;
          }
        }
        if (hits > 0) this.blendPixel(x, y, col, (hits / (ss * ss)) * opacity);
      }
    }
  }

  fillRoundRect(x, y, w, h, radius, hex, opacity = 1) {
    const col = parseHex(hex);
    const r = Math.min(radius, w / 2, h / 2);
    const x0 = Math.max(0, Math.floor(x - 1));
    const x1 = Math.min(this.w - 1, Math.ceil(x + w + 1));
    const y0 = Math.max(0, Math.floor(y - 1));
    const y1 = Math.min(this.h - 1, Math.ceil(y + h + 1));
    const cx = x + w / 2;
    const cy = y + h / 2;
    const hx = w / 2 - r;
    const hy = h / 2 - r;
    for (let py = y0; py <= y1; py++) {
      for (let px = x0; px <= x1; px++) {
        const dx = Math.abs(px + 0.5 - cx) - hx;
        const dy = Math.abs(py + 0.5 - cy) - hy;
        const dist = Math.hypot(Math.max(dx, 0), Math.max(dy, 0)) + Math.min(Math.max(dx, dy), 0) - r;
        const cov = Math.max(0, Math.min(1, 0.5 - dist));
        if (cov > 0) this.blendPixel(px, py, col, cov * opacity);
      }
    }
  }

  strokeRoundRect(x, y, w, h, radius, strokeW, hex, opacity = 1) {
    const col = parseHex(hex);
    const r = Math.min(radius, w / 2, h / 2);
    const pad = Math.ceil(strokeW) + 2;
    const x0 = Math.max(0, Math.floor(x - pad));
    const x1 = Math.min(this.w - 1, Math.ceil(x + w + pad));
    const y0 = Math.max(0, Math.floor(y - pad));
    const y1 = Math.min(this.h - 1, Math.ceil(y + h + pad));
    const cx = x + w / 2;
    const cy = y + h / 2;
    const hx = w / 2 - r;
    const hy = h / 2 - r;
    const half = strokeW / 2;
    for (let py = y0; py <= y1; py++) {
      for (let px = x0; px <= x1; px++) {
        const dx = Math.abs(px + 0.5 - cx) - hx;
        const dy = Math.abs(py + 0.5 - cy) - hy;
        const sdf = Math.hypot(Math.max(dx, 0), Math.max(dy, 0)) + Math.min(Math.max(dx, dy), 0) - r;
        const dist = Math.abs(sdf) - half;
        const cov = Math.max(0, Math.min(1, 0.5 - dist));
        if (cov > 0) this.blendPixel(px, py, col, cov * opacity);
      }
    }
  }

  // Fill one or more closed contours with 4x supersampled scanline non-zero winding.
  fillPolygons(polygons, hex, opacity = 1, ss = 4) {
    const col = parseHex(hex);
    const edges = [];
    let minX = this.w, maxX = 0, minY = this.h, maxY = 0;
    for (const poly of polygons) {
      if (poly.length < 3) continue;
      for (let i = 0; i < poly.length; i++) {
        const [x0, y0] = poly[i];
        const [x1, y1] = poly[(i + 1) % poly.length];
        minX = Math.min(minX, x0, x1);
        maxX = Math.max(maxX, x0, x1);
        minY = Math.min(minY, y0, y1);
        maxY = Math.max(maxY, y0, y1);
        if (y0 === y1) continue;
        if (y0 < y1) {
          edges.push({ y0, y1, x0, dx: (x1 - x0) / (y1 - y0), dir: 1 });
        } else {
          edges.push({ y0: y1, y1: y0, x0: x1, dx: (x0 - x1) / (y0 - y1), dir: -1 });
        }
      }
    }
    if (edges.length === 0) return;

    const py0 = Math.max(0, Math.floor(minY));
    const py1 = Math.min(this.h - 1, Math.ceil(maxY));
    const px0 = Math.max(0, Math.floor(minX));
    const px1 = Math.min(this.w - 1, Math.ceil(maxX));
    const rowW = px1 - px0 + 1;
    if (rowW <= 0 || py1 < py0) return;
    const covRow = new Float32Array(rowW);
    const crossings = [];

    for (let py = py0; py <= py1; py++) {
      covRow.fill(0);
      for (let sy = 0; sy < ss; sy++) {
        const sampleY = py + (sy + 0.5) / ss;
        crossings.length = 0;
        for (let i = 0; i < edges.length; i++) {
          const e = edges[i];
          if (sampleY >= e.y0 && sampleY < e.y1) {
            crossings.push({ x: e.x0 + (sampleY - e.y0) * e.dx, dir: e.dir });
          }
        }
        if (crossings.length < 2) continue;
        crossings.sort((a, b) => a.x - b.x);
        let winding = 0;
        let spanStart = 0;
        for (let i = 0; i < crossings.length; i++) {
          const prevWinding = winding;
          winding += crossings[i].dir;
          if (prevWinding === 0 && winding !== 0) {
            spanStart = crossings[i].x;
          } else if (prevWinding !== 0 && winding === 0) {
            const spanEnd = crossings[i].x;
            const s0 = Math.max(px0, Math.floor(spanStart));
            const s1 = Math.min(px1, Math.floor(spanEnd));
            for (let px = s0; px <= s1; px++) {
              const left = Math.max(px, spanStart);
              const right = Math.min(px + 1, spanEnd);
              if (right > left) covRow[px - px0] += (right - left) / ss;
            }
          }
        }
      }
      for (let i = 0; i < rowW; i++) {
        const c = covRow[i];
        if (c > 0) this.blendPixel(px0 + i, py, col, Math.min(1, c) * opacity);
      }
    }
  }

  // Round-cap anti-aliased stroke along a polyline.
  strokePolyline(points, width, hex, opacity = 1) {
    if (points.length < 2) return;
    const col = parseHex(hex);
    const radius = width / 2;
    let minX = this.w, maxX = 0, minY = this.h, maxY = 0;
    for (const [x, y] of points) {
      minX = Math.min(minX, x); maxX = Math.max(maxX, x);
      minY = Math.min(minY, y); maxY = Math.max(maxY, y);
    }
    const pad = Math.ceil(radius) + 2;
    const x0 = Math.max(0, Math.floor(minX - pad));
    const x1 = Math.min(this.w - 1, Math.ceil(maxX + pad));
    const y0 = Math.max(0, Math.floor(minY - pad));
    const y1 = Math.min(this.h - 1, Math.ceil(maxY + pad));
    for (let py = y0; py <= y1; py++) {
      const cy = py + 0.5;
      for (let px = x0; px <= x1; px++) {
        const cx = px + 0.5;
        let best = Infinity;
        for (let i = 0; i < points.length - 1; i++) {
          const [ax, ay] = points[i];
          const [bx, by] = points[i + 1];
          const dx = bx - ax, dy = by - ay;
          const len2 = dx * dx + dy * dy;
          const t = len2 > 0 ? Math.max(0, Math.min(1, ((cx - ax) * dx + (cy - ay) * dy) / len2)) : 0;
          const d = Math.hypot(cx - (ax + dx * t), cy - (ay + dy * t));
          if (d < best) best = d;
        }
        const cov = Math.max(0, Math.min(1, radius + 0.5 - best));
        if (cov > 0) this.blendPixel(px, py, col, cov * opacity);
      }
    }
  }
}

// ── Android VectorDrawable parser (for ic_launcher_foreground.xml) ───────────
function parseSvgPathData(d) {
  const tokens = d.match(/[a-zA-Z]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?/g) || [];
  const subpaths = [];
  let current = [];
  let cx = 0, cy = 0, sx = 0, sy = 0;
  let i = 0;
  let cmd = '';

  const num = () => parseFloat(tokens[i++]);
  const isCmd = t => /^[a-zA-Z]$/.test(t);

  while (i < tokens.length) {
    if (isCmd(tokens[i])) cmd = tokens[i++];
    if (cmd === 'M' || cmd === 'm') {
      if (current.length) subpaths.push(current);
      const x = num(), y = num();
      cx = cmd === 'm' ? cx + x : x;
      cy = cmd === 'm' ? cy + y : y;
      sx = cx; sy = cy;
      current = [[cx, cy]];
      cmd = cmd === 'm' ? 'l' : 'L';
    } else if (cmd === 'L' || cmd === 'l') {
      const x = num(), y = num();
      cx = cmd === 'l' ? cx + x : x;
      cy = cmd === 'l' ? cy + y : y;
      current.push([cx, cy]);
    } else if (cmd === 'Q' || cmd === 'q') {
      let x1 = num(), y1 = num(), x2 = num(), y2 = num();
      if (cmd === 'q') { x1 += cx; y1 += cy; x2 += cx; y2 += cy; }
      const steps = 32;
      for (let s = 1; s <= steps; s++) {
        const t = s / steps;
        const u = 1 - t;
        current.push([
          u * u * cx + 2 * u * t * x1 + t * t * x2,
          u * u * cy + 2 * u * t * y1 + t * t * y2,
        ]);
      }
      cx = x2; cy = y2;
    } else if (cmd === 'A' || cmd === 'a') {
      let rx = Math.abs(num()), ry = Math.abs(num());
      const xRot = (num() * Math.PI) / 180;
      const largeArc = num() !== 0;
      const sweep = num() !== 0;
      let ex = num(), ey = num();
      if (cmd === 'a') { ex += cx; ey += cy; }
      // Standard SVG endpoint-to-center arc conversion
      const cosR = Math.cos(xRot), sinR = Math.sin(xRot);
      const dx2 = (cx - ex) / 2, dy2 = (cy - ey) / 2;
      const x1p = cosR * dx2 + sinR * dy2;
      const y1p = -sinR * dx2 + cosR * dy2;
      const lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry);
      if (lambda > 1) { const s = Math.sqrt(lambda); rx *= s; ry *= s; }
      const numSq = Math.max(0, rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p);
      const denSq = rx * rx * y1p * y1p + ry * ry * x1p * x1p;
      const coef = (largeArc === sweep ? -1 : 1) * Math.sqrt(denSq > 0 ? numSq / denSq : 0);
      const cxp = coef * ((rx * y1p) / ry);
      const cyp = coef * (-(ry * x1p) / rx);
      const acx = cosR * cxp - sinR * cyp + (cx + ex) / 2;
      const acy = sinR * cxp + cosR * cyp + (cy + ey) / 2;
      const angle = (ux, uy, vx, vy) => {
        const dot = ux * vx + uy * vy;
        const mag = Math.hypot(ux, uy) * Math.hypot(vx, vy);
        const a = Math.acos(Math.max(-1, Math.min(1, dot / mag)));
        return (ux * vy - uy * vx < 0) ? -a : a;
      };
      const theta1 = angle(1, 0, (x1p - cxp) / rx, (y1p - cyp) / ry);
      let dTheta = angle((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry);
      if (!sweep && dTheta > 0) dTheta -= 2 * Math.PI;
      if (sweep && dTheta < 0) dTheta += 2 * Math.PI;
      const steps = 48;
      for (let s = 1; s <= steps; s++) {
        const th = theta1 + (dTheta * s) / steps;
        const px = rx * Math.cos(th), py = ry * Math.sin(th);
        current.push([cosR * px - sinR * py + acx, sinR * px + cosR * py + acy]);
      }
      cx = ex; cy = ey;
    } else if (cmd === 'Z' || cmd === 'z') {
      if (current.length) { subpaths.push(current); current = []; }
      cx = sx; cy = sy;
    } else {
      throw new Error(`Unsupported SVG path command: ${cmd}`);
    }
  }
  if (current.length) subpaths.push(current);
  return subpaths;
}

function loadAndroidLauncherIcon() {
  const colorsXml = fs.readFileSync(path.join(resDir, 'values', 'colors.xml'), 'utf8');
  const bgMatch = colorsXml.match(/name="ic_launcher_background"\s*>\s*(#[0-9A-Fa-f]{6})\s*</);
  if (!bgMatch) throw new Error('Missing ic_launcher_background in colors.xml');

  const fgXml = fs.readFileSync(path.join(resDir, 'drawable', 'ic_launcher_foreground.xml'), 'utf8');
  const vpW = parseFloat(fgXml.match(/android:viewportWidth="([^"]+)"/)[1]);
  const vpH = parseFloat(fgXml.match(/android:viewportHeight="([^"]+)"/)[1]);
  const tx = parseFloat((fgXml.match(/android:translateX="([^"]+)"/) || [0, '0'])[1]);
  const ty = parseFloat((fgXml.match(/android:translateY="([^"]+)"/) || [0, '0'])[1]);

  const paths = [];
  for (const m of fgXml.matchAll(/<path\b([\s\S]*?)\/>/g)) {
    const attrs = m[1];
    const get = name => {
      const am = attrs.match(new RegExp(`android:${name}="([^"]+)"`));
      return am ? am[1] : null;
    };
    paths.push({
      subpaths: parseSvgPathData(get('pathData')),
      fillColor: get('fillColor'),
      strokeColor: get('strokeColor'),
      strokeWidth: get('strokeWidth') ? parseFloat(get('strokeWidth')) : 0,
    });
  }
  return { bgHex: bgMatch[1], vpW, vpH, tx, ty, paths };
}

function drawAndroidIcon(canvas, icon, destX, destY, destSize, cropSpan = 1000) {
  const cropMinX = (icon.vpW - cropSpan) / 2;
  const cropMinY = (icon.vpH - cropSpan) / 2;
  const scale = destSize / cropSpan;
  const xform = ([x, y]) => [
    destX + (x + icon.tx - cropMinX) * scale,
    destY + (y + icon.ty - cropMinY) * scale,
  ];

  for (const p of icon.paths) {
    const transformed = p.subpaths.map(sp => sp.map(xform));
    if (p.fillColor) {
      canvas.fillPolygons(transformed, p.fillColor);
    }
    if (p.strokeColor && p.strokeWidth > 0) {
      for (const sp of transformed) {
        canvas.strokePolyline(sp, p.strokeWidth * scale, p.strokeColor);
      }
    }
  }
}

// ── Minimal TrueType (glyf) font parser & rasterizer ─────────────────────────
class TrueTypeFont {
  constructor(ttfPath) {
    this.buf = fs.readFileSync(ttfPath);
    const numTables = this.buf.readUInt16BE(4);
    this.tables = {};
    for (let i = 0; i < numTables; i++) {
      const off = 12 + i * 16;
      const tag = this.buf.subarray(off, off + 4).toString('ascii');
      this.tables[tag] = {
        offset: this.buf.readUInt32BE(off + 8),
        length: this.buf.readUInt32BE(off + 12),
      };
    }
    const head = this.tables.head.offset;
    this.unitsPerEm = this.buf.readUInt16BE(head + 18);
    this.indexToLocFormat = this.buf.readInt16BE(head + 50);

    const hhea = this.tables.hhea.offset;
    this.ascender = this.buf.readInt16BE(hhea + 4);
    this.descender = this.buf.readInt16BE(hhea + 6);
    this.numOfLongHorMetrics = this.buf.readUInt16BE(hhea + 34);

    this.numGlyphs = this.buf.readUInt16BE(this.tables.maxp.offset + 4);
    this.cmap = this._parseCmap();
    this.glyphCache = new Map();
  }

  _parseCmap() {
    const base = this.tables.cmap.offset;
    const numSub = this.buf.readUInt16BE(base + 2);
    let fmt4Off = null;
    for (let i = 0; i < numSub; i++) {
      const off = base + 4 + i * 8;
      const plat = this.buf.readUInt16BE(off);
      const enc = this.buf.readUInt16BE(off + 2);
      const subOff = base + this.buf.readUInt32BE(off + 4);
      const fmt = this.buf.readUInt16BE(subOff);
      if (fmt === 4 && ((plat === 3 && enc === 1) || plat === 0)) {
        fmt4Off = subOff;
        break;
      }
    }
    if (fmt4Off === null) throw new Error('TTF missing format 4 cmap');
    const segCount = this.buf.readUInt16BE(fmt4Off + 6) / 2;
    const endOff = fmt4Off + 14;
    const startOff = endOff + segCount * 2 + 2;
    const deltaOff = startOff + segCount * 2;
    const rangeOff = deltaOff + segCount * 2;
    const map = new Map();
    for (let s = 0; s < segCount; s++) {
      const endCode = this.buf.readUInt16BE(endOff + s * 2);
      const startCode = this.buf.readUInt16BE(startOff + s * 2);
      const idDelta = this.buf.readInt16BE(deltaOff + s * 2);
      const idRangeOffset = this.buf.readUInt16BE(rangeOff + s * 2);
      if (startCode === 0xffff) break;
      for (let cp = startCode; cp <= endCode; cp++) {
        let gid;
        if (idRangeOffset === 0) {
          gid = (cp + idDelta) & 0xffff;
        } else {
          const roPos = rangeOff + s * 2 + idRangeOffset + (cp - startCode) * 2;
          const rawGid = this.buf.readUInt16BE(roPos);
          gid = rawGid === 0 ? 0 : (rawGid + idDelta) & 0xffff;
        }
        map.set(cp, gid);
      }
    }
    return map;
  }

  advanceWidth(gid) {
    const hmtx = this.tables.hmtx.offset;
    if (gid < this.numOfLongHorMetrics) return this.buf.readUInt16BE(hmtx + gid * 4);
    return this.buf.readUInt16BE(hmtx + (this.numOfLongHorMetrics - 1) * 4);
  }

  _glyphOffset(gid) {
    const loca = this.tables.loca.offset;
    if (this.indexToLocFormat === 0) {
      const a = this.buf.readUInt16BE(loca + gid * 2) * 2;
      const b = this.buf.readUInt16BE(loca + (gid + 1) * 2) * 2;
      return [a, b];
    }
    const a = this.buf.readUInt32BE(loca + gid * 4);
    const b = this.buf.readUInt32BE(loca + (gid + 1) * 4);
    return [a, b];
  }

  glyphContours(gid) {
    if (this.glyphCache.has(gid)) return this.glyphCache.get(gid);
    const [start, end] = this._glyphOffset(gid);
    if (start === end) {
      this.glyphCache.set(gid, []);
      return [];
    }
    const off = this.tables.glyf.offset + start;
    const numContours = this.buf.readInt16BE(off);
    let contours = [];
    if (numContours > 0) {
      let p = off + 10;
      const endPts = [];
      for (let i = 0; i < numContours; i++) { endPts.push(this.buf.readUInt16BE(p)); p += 2; }
      const nPts = endPts[endPts.length - 1] + 1;
      const insLen = this.buf.readUInt16BE(p);
      p += 2 + insLen;
      const flags = [];
      while (flags.length < nPts) {
        const f = this.buf[p++];
        flags.push(f);
        if (f & 8) {
          const rep = this.buf[p++];
          for (let r = 0; r < rep; r++) flags.push(f);
        }
      }
      const xs = new Array(nPts);
      let x = 0;
      for (let i = 0; i < nPts; i++) {
        const f = flags[i];
        if (f & 2) x += (f & 16) ? this.buf[p++] : -this.buf[p++];
        else if (!(f & 16)) { x += this.buf.readInt16BE(p); p += 2; }
        xs[i] = x;
      }
      const ys = new Array(nPts);
      let y = 0;
      for (let i = 0; i < nPts; i++) {
        const f = flags[i];
        if (f & 4) y += (f & 32) ? this.buf[p++] : -this.buf[p++];
        else if (!(f & 32)) { y += this.buf.readInt16BE(p); p += 2; }
        ys[i] = y;
      }
      let first = 0;
      for (const last of endPts) {
        const pts = [];
        for (let i = first; i <= last; i++) pts.push({ x: xs[i], y: ys[i], on: (flags[i] & 1) !== 0 });
        contours.push(this._flattenContour(pts));
        first = last + 1;
      }
    } else if (numContours < 0) {
      let p = off + 10;
      let more = true;
      while (more) {
        const flags = this.buf.readUInt16BE(p); p += 2;
        const compGid = this.buf.readUInt16BE(p); p += 2;
        let dx = 0, dy = 0;
        if (flags & 1) { dx = this.buf.readInt16BE(p); dy = this.buf.readInt16BE(p + 2); p += 4; }
        else { dx = this.buf.readInt8(p); dy = this.buf.readInt8(p + 1); p += 2; }
        let a = 1, b = 0, c = 0, d = 1;
        if (flags & 8) { a = d = this.buf.readInt16BE(p) / 16384; p += 2; }
        else if (flags & 64) { a = this.buf.readInt16BE(p) / 16384; d = this.buf.readInt16BE(p + 2) / 16384; p += 4; }
        else if (flags & 128) {
          a = this.buf.readInt16BE(p) / 16384; b = this.buf.readInt16BE(p + 2) / 16384;
          c = this.buf.readInt16BE(p + 4) / 16384; d = this.buf.readInt16BE(p + 6) / 16384;
          p += 8;
        }
        const sub = this.glyphContours(compGid);
        for (const poly of sub) {
          contours.push(poly.map(([px, py]) => [a * px + c * py + dx, b * px + d * py + dy]));
        }
        more = (flags & 32) !== 0;
      }
    }
    this.glyphCache.set(gid, contours);
    return contours;
  }

  _flattenContour(pts) {
    // Expand implied on-curve midpoints between consecutive off-curve points
    const expanded = [];
    const n = pts.length;
    for (let i = 0; i < n; i++) {
      const a = pts[i], b = pts[(i + 1) % n];
      expanded.push(a);
      if (!a.on && !b.on) expanded.push({ x: (a.x + b.x) / 2, y: (a.y + b.y) / 2, on: true });
    }
    let startIdx = expanded.findIndex(p => p.on);
    if (startIdx < 0) {
      const mid = { x: (expanded[0].x + expanded[expanded.length - 1].x) / 2, y: (expanded[0].y + expanded[expanded.length - 1].y) / 2, on: true };
      expanded.unshift(mid);
      startIdx = 0;
    }
    const ordered = expanded.slice(startIdx).concat(expanded.slice(0, startIdx));
    const poly = [];
    let i = 0;
    while (i < ordered.length) {
      const p0 = ordered[i];
      const p1 = ordered[(i + 1) % ordered.length];
      if (p1.on) {
        poly.push([p0.x, p0.y]);
        i += 1;
      } else {
        const p2 = ordered[(i + 2) % ordered.length];
        const steps = 10;
        for (let s = 0; s < steps; s++) {
          const t = s / steps, u = 1 - t;
          poly.push([
            u * u * p0.x + 2 * u * t * p1.x + t * t * p2.x,
            u * u * p0.y + 2 * u * t * p1.y + t * t * p2.y,
          ]);
        }
        i += 2;
      }
    }
    return poly;
  }

  measure(text, fontSize, trackingPx = 0) {
    const scale = fontSize / this.unitsPerEm;
    let w = 0;
    const chars = Array.from(text);
    for (let i = 0; i < chars.length; i++) {
      const gid = this.cmap.get(chars[i].codePointAt(0)) || 0;
      w += this.advanceWidth(gid) * scale;
      if (i < chars.length - 1) w += trackingPx;
    }
    return w;
  }

  drawText(canvas, text, x, baselineY, fontSize, hex, { trackingPx = 0, opacity = 1 } = {}) {
    const scale = fontSize / this.unitsPerEm;
    let cursorX = x;
    const allPolys = [];
    for (const ch of Array.from(text)) {
      const gid = this.cmap.get(ch.codePointAt(0)) || 0;
      const contours = this.glyphContours(gid);
      for (const poly of contours) {
        allPolys.push(poly.map(([gx, gy]) => [cursorX + gx * scale, baselineY - gy * scale]));
      }
      cursorX += this.advanceWidth(gid) * scale + trackingPx;
    }
    if (allPolys.length) canvas.fillPolygons(allPolys, hex, opacity, 4);
    return cursorX - x;
  }
}

// ── 1) 512 x 512 Play Store icon from Android launcher icon ──────────────────
function buildStoreIcon(icon) {
  const size = 512;
  const c = new Canvas(size, size, icon.bgHex);
  // Subtle ground shadow under the tentacles (matches iOS/app visual polish)
  c.fillEllipse(size / 2, size * 0.850, size * 0.255, size * 0.026, '#B6CEB0', 0.65);
  // Crop span 1000 of the 1400x1400 adaptive viewport puts Octo-pet comfortably inside Play's mask safe zone
  drawAndroidIcon(c, icon, 0, -6, size, 1000);
  return encodePng(size, size, c.buf, 6); // 32-bit RGBA PNG
}

// ── 2) 1024 x 500 Play Store feature graphic (24-bit RGB PNG, no alpha) ──────
function buildFeatureGraphic(icon, fonts) {
  const W = 1024;
  const H = 500;
  const PAPER = '#FAF7F2';
  const PAPER_DEEP = '#F2EDE3';
  const PAPER_LINE = '#EBE4D5';
  const INK = '#1A1A1A';
  const INK_SOFT = '#4A4A4A';
  const MOSS = '#5A8F52';
  const MOSS_DEEP = '#3D6E3A';
  const MOSS_SOFT = '#D6EDD2';
  const CORAL_SOFT = '#FAE3DA';
  const CORAL = '#D96B4A';
  const LAVENDER_SOFT = '#EDE7FA';
  const LAVENDER = '#9278D4';
  const BUTTER_SOFT = '#FAF3DC';
  const BUTTER = '#C59A2B';
  const HEAT = ['#EBE4D5', '#C3DFC0', '#85BE82', '#539652', '#306830'];

  const c = new Canvas(W, H, PAPER);

  // Subtle decorative heatmap strip along the right backdrop
  const cols = 14;
  const rows = 13;
  const cell = 24;
  const gap = 8;
  const gridStartX = 562;
  const gridStartY = 46;
  let seed = 42;
  const nextRand = () => { seed = (seed * 9301 + 49297) % 233280; return seed / 233280; };
  for (let col = 0; col < cols; col++) {
    for (let row = 0; row < rows; row++) {
      const r = nextRand();
      const level = r < 0.25 ? 0 : r < 0.52 ? 1 : r < 0.76 ? 2 : r < 0.92 ? 3 : 4;
      const gx = gridStartX + col * (cell + gap);
      const gy = gridStartY + row * (cell + gap);
      // Soft fade near the left edge of the grid
      const fade = Math.min(1, (col + 1) / 3);
      c.fillRoundRect(gx, gy, cell, cell, 6, HEAT[level], 0.34 * fade);
    }
  }

  // Right-side showcase card framing the Octo-pet companion
  const cardX = 594;
  const cardY = 58;
  const cardW = 372;
  const cardH = 384;
  // Soft card shadow
  c.fillRoundRect(cardX, cardY + 8, cardW, cardH, 36, '#DFD8C8', 0.45);
  // White card panel with subtle border
  c.fillRoundRect(cardX, cardY, cardW, cardH, 36, '#FFFFFF');
  c.strokeRoundRect(cardX, cardY, cardW, cardH, 36, 2, PAPER_LINE);

  // Inner soft moss stage area inside card
  const stageX = cardX + 20;
  const stageY = cardY + 20;
  const stageW = cardW - 40;
  const stageH = 274;
  c.fillRoundRect(stageX, stageY, stageW, stageH, 26, icon.bgHex);

  // Ground shadow + Octo-pet hero from Android launcher vector
  c.fillEllipse(stageX + stageW / 2, stageY + stageH - 34, 88, 10, '#B6CEB0', 0.7);
  drawAndroidIcon(c, icon, stageX + (stageW - 260) / 2, stageY + 6, 260, 960);

  // Mini contribution heatmap row at the bottom of the card
  const miniCols = 13;
  const miniCell = 18;
  const miniGap = 6;
  const miniW = miniCols * miniCell + (miniCols - 1) * miniGap;
  const miniX = cardX + (cardW - miniW) / 2;
  const miniY = cardY + cardH - 66;
  const miniPattern = [1, 2, 1, 3, 2, 4, 3, 2, 1, 3, 4, 3, 4];
  for (let i = 0; i < miniCols; i++) {
    c.fillRoundRect(miniX + i * (miniCell + miniGap), miniY, miniCell, miniCell, 5, HEAT[miniPattern[i]]);
  }
  const streakLabel = 'STAGE 3 · HATCHLING';
  const streakW = fonts.mono.measure(streakLabel, 13, 0.8);
  fonts.mono.drawText(c, streakLabel, cardX + (cardW - streakW) / 2, miniY + 42, 13, MOSS_DEEP, { trackingPx: 0.8 });

  // ── Left editorial column ──
  const leftX = 64;

  // Eyebrow pill
  const pillText = 'GITHUB CONTRIBUTION COMPANION';
  const pillFontSize = 13;
  const pillTextW = fonts.mono.measure(pillText, pillFontSize, 0.6);
  const pillW = Math.ceil(pillTextW) + 38;
  const pillH = 34;
  const pillY = 82;
  c.fillRoundRect(leftX, pillY, pillW, pillH, 17, MOSS_SOFT);
  c.strokeRoundRect(leftX, pillY, pillW, pillH, 17, 1.5, MOSS, 0.35);
  c.fillEllipse(leftX + 18, pillY + pillH / 2, 4.5, 4.5, MOSS);
  fonts.mono.drawText(c, pillText, leftX + 29, pillY + 22, pillFontSize, MOSS_DEEP, { trackingPx: 0.6 });

  // App title
  fonts.bold.drawText(c, 'Octo-pet', leftX - 3, 212, 86, INK, { trackingPx: -2.4 });

  // Tagline (2 crisp lines)
  fonts.medium.drawText(c, 'A little companion that grows', leftX, 274, 27, INK_SOFT, { trackingPx: -0.3 });
  fonts.medium.drawText(c, 'every time you ship code.', leftX, 312, 27, INK_SOFT, { trackingPx: -0.3 });

  // Feature pills row
  const pills = [
    { label: 'Commit XP', bg: MOSS_SOFT, dot: MOSS, fg: MOSS_DEEP },
    { label: 'Goals', bg: BUTTER_SOFT, dot: BUTTER, fg: INK_SOFT },
    { label: '12 Badges', bg: LAVENDER_SOFT, dot: LAVENDER, fg: INK_SOFT },
    { label: 'Demo Mode', bg: CORAL_SOFT, dot: CORAL, fg: INK_SOFT },
  ];
  let px = leftX;
  const rowY = 362;
  const rowH = 38;
  for (const p of pills) {
    const tw = fonts.mono.measure(p.label, 14, 0.1);
    const pw = Math.ceil(tw) + 36;
    c.fillRoundRect(px, rowY, pw, rowH, 19, p.bg);
    c.strokeRoundRect(px, rowY, pw, rowH, 19, 1.2, PAPER_LINE);
    c.fillEllipse(px + 16, rowY + rowH / 2, 4, 4, p.dot);
    fonts.mono.drawText(c, p.label, px + 26, rowY + 24, 14, p.fg, { trackingPx: 0.1 });
    px += pw + 10;
  }

  // Subtle footer accent line aligned to the pills row
  const dividerW = Math.max(440, px - 10 - leftX);
  c.fillRoundRect(leftX, 428, dividerW, 2, 1, PAPER_DEEP);
  fonts.mono.drawText(c, '5 growth stages · 8 colors · No ads · No analytics', leftX, 456, 13, '#6A655C', { trackingPx: 0.1 });

  return encodePng(W, H, c.buf, 2); // 24-bit RGB PNG, no transparency
}

fs.mkdirSync(storeDir, { recursive: true });
const icon = loadAndroidLauncherIcon();
const fonts = {
  bold: new TrueTypeFont(path.join(fontDir, 'space_grotesk_bold.ttf')),
  medium: new TrueTypeFont(path.join(fontDir, 'space_grotesk_medium.ttf')),
  mono: new TrueTypeFont(path.join(fontDir, 'jetbrains_mono_semibold.ttf')),
};

const iconBuf = buildStoreIcon(icon);
const featureBuf = buildFeatureGraphic(icon, fonts);
fs.writeFileSync(path.join(storeDir, 'icon-512.png'), iconBuf);
fs.writeFileSync(path.join(storeDir, 'feature-graphic.png'), featureBuf);
console.log(`store/icon-512.png: ${iconBuf.length} bytes`);
console.log(`store/feature-graphic.png: ${featureBuf.length} bytes`);

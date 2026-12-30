#!/usr/bin/env node
// node tools/check-store-assets.js -> verifies Play Store listing text, graphics, screenshots, and packaging isolation
'use strict';

const fs = require('fs');
const path = require('path');

const root = path.join(__dirname, '..');
const storeDir = path.join(root, 'store');
const allowMissingScreenshots = process.argv.includes('--allow-missing-screenshots');
const errors = [];
const fail = msg => errors.push(msg);
const EMAIL_RE = /[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/;

function readPngInfo(filePath) {
  const buf = fs.readFileSync(filePath);
  const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  if (buf.length < 33 || !buf.subarray(0, 8).equals(sig)) {
    throw new Error(`${path.relative(root, filePath)} is not a valid PNG`);
  }
  const width = buf.readUInt32BE(16);
  const height = buf.readUInt32BE(20);
  const bitDepth = buf[24];
  const colorType = buf[25];
  let hasTrns = false;
  let offset = 8;
  while (offset + 8 <= buf.length) {
    const len = buf.readUInt32BE(offset);
    const type = buf.subarray(offset + 4, offset + 8).toString('ascii');
    if (type === 'tRNS') hasTrns = true;
    offset += 12 + len;
    if (type === 'IEND') break;
  }
  return { width, height, bitDepth, colorType, hasTrns, bytes: buf.length };
}

function checkGraphic(relPath, spec) {
  const full = path.join(root, relPath);
  if (!fs.existsSync(full)) return fail(`missing ${relPath}`);
  let info;
  try {
    info = readPngInfo(full);
  } catch (err) {
    return fail(err.message);
  }
  if (spec.width && spec.height && (info.width !== spec.width || info.height !== spec.height)) {
    fail(`${relPath}: expected ${spec.width}x${spec.height}, got ${info.width}x${info.height}`);
  }
  if (spec.portrait && info.height <= info.width) {
    fail(`${relPath}: expected portrait phone screenshot (height > width), got ${info.width}x${info.height}`);
  }
  if (spec.minSide && Math.min(info.width, info.height) < spec.minSide) {
    fail(`${relPath}: minimum side ${Math.min(info.width, info.height)} < ${spec.minSide}`);
  }
  if (spec.maxSide && Math.max(info.width, info.height) > spec.maxSide) {
    fail(`${relPath}: maximum side ${Math.max(info.width, info.height)} > ${spec.maxSide}`);
  }
  if (info.bitDepth !== 8) {
    fail(`${relPath}: expected 8-bit channel depth, got ${info.bitDepth}`);
  }
  if (spec.colorTypes && !spec.colorTypes.includes(info.colorType)) {
    fail(`${relPath}: expected PNG colorType in [${spec.colorTypes.join(',')}], got ${info.colorType}`);
  }
  if (spec.noTransparency && (info.colorType === 4 || info.colorType === 6 || info.hasTrns)) {
    fail(`${relPath}: must be 24-bit RGB with no transparency (colorType=${info.colorType}, tRNS=${info.hasTrns})`);
  }
  if (spec.maxBytes && info.bytes > spec.maxBytes) {
    fail(`${relPath}: ${info.bytes} bytes exceeds ${spec.maxBytes} bytes`);
  }
  console.log(
    `OK ${relPath}: ${info.width}x${info.height}, bitDepth=${info.bitDepth}, colorType=${info.colorType}, tRNS=${info.hasTrns}, ${info.bytes} bytes`,
  );
}

function extractBlock(md, heading) {
  const re = new RegExp(`## ${heading}[\\s\\S]*?\`\`\`text\\n([\\s\\S]*?)\\n\`\`\``);
  const m = md.match(re);
  if (!m) {
    fail(`store/listing.md: missing \`\`\`text block under "## ${heading}"`);
    return '';
  }
  return m[1].trim();
}

// 1) Store icon & feature graphic
checkGraphic('store/icon-512.png', {
  width: 512,
  height: 512,
  colorTypes: [6], // 32-bit RGBA PNG
  maxBytes: 1024 * 1024,
});
checkGraphic('store/feature-graphic.png', {
  width: 1024,
  height: 500,
  colorTypes: [2], // 24-bit RGB PNG, no alpha
  noTransparency: true,
  maxBytes: 15 * 1024 * 1024,
});

// 2) Screenshots: 2 to 8 portrait phone screenshots, 24-bit RGB PNG (bitDepth 8, colorType 2, no tRNS, no alpha)
const shotsDir = path.join(storeDir, 'screenshots');
const pngs = fs.existsSync(shotsDir)
  ? fs.readdirSync(shotsDir).filter(f => f.endsWith('.png')).sort()
  : [];

if (pngs.length === 0) {
  if (!allowMissingScreenshots) {
    fail('store/screenshots/: expected 2 to 8 phone screenshots, found 0');
  } else {
    console.log('NOTE store/screenshots/: skipped missing screenshots check (--allow-missing-screenshots)');
  }
} else {
  if (pngs.length < 2 || pngs.length > 8) {
    fail(`store/screenshots/: expected 2 to 8 phone screenshots, found ${pngs.length}`);
  }
  for (const name of pngs) {
    checkGraphic(`store/screenshots/${name}`, {
      width: 1080,
      height: 1920,
      portrait: true,
      minSide: 320,
      maxSide: 3840,
      colorTypes: [2],
      noTransparency: true,
      maxBytes: 8 * 1024 * 1024,
    });
  }
}

// 3) Listing text limits and policy checks
const listingPath = path.join(storeDir, 'listing.md');
if (!fs.existsSync(listingPath)) {
  fail('missing store/listing.md');
} else {
  const listing = fs.readFileSync(listingPath, 'utf8');
  const appName = extractBlock(listing, 'App name');
  const shortDesc = extractBlock(listing, 'Short description');
  const fullDesc = extractBlock(listing, 'Full description');
  const releaseNotes = extractBlock(listing, 'Release notes draft \\(v1\\.0\\)');

  if (appName !== 'Octo-pet') fail(`App name must be "Octo-pet", got "${appName}"`);
  if (appName.length > 30) fail(`App name exceeds 30 chars (${appName.length})`);
  if (!shortDesc || shortDesc.length > 80) fail(`Short description must be 1..80 chars, got ${shortDesc.length}`);
  if (!fullDesc || fullDesc.length > 4000) fail(`Full description must be 1..4000 chars, got ${fullDesc.length}`);
  if (!releaseNotes || releaseNotes.length > 500) fail(`Release notes must be 1..500 chars, got ${releaseNotes.length}`);
  if (!listing.includes('https://jdanas.github.io/octopet/privacy.html')) {
    fail('store/listing.md must include https://jdanas.github.io/octopet/privacy.html');
  }
  if (!listing.includes('https://github.com/jdanas/octopet/issues')) {
    fail('store/listing.md must include https://github.com/jdanas/octopet/issues');
  }
  if (!listing.includes('com.kadelabs.octopet')) {
    fail('store/listing.md must include com.kadelabs.octopet');
  }
  if (!listing.includes('13+')) {
    fail('store/listing.md must specify target audience 13+');
  }
  if (EMAIL_RE.test(listing)) {
    fail('store/listing.md must not invent a contact email address');
  }

  // Avoid child-directed wording in public Play listing copy
  const publicCopy = `${appName}\n${shortDesc}\n${fullDesc}\n${releaseNotes}`;
  for (const banned of [/\bkids?\b/i, /\bchildren\b/i, /\bfor all ages\b/i, /\bfamily[- ]friendly\b/i]) {
    if (banned.test(publicCopy)) fail(`Public listing copy matched disallowed child-appeal phrase: ${banned}`);
  }

  console.log(
    `OK store/listing.md: appName=${appName.length}/30, short=${shortDesc.length}/80, full=${fullDesc.length}/4000, notes=${releaseNotes.length}/500`,
  );
}

// 4) Play Console forms draft checks
const formsPath = path.join(storeDir, 'forms.md');
if (!fs.existsSync(formsPath)) {
  fail('missing store/forms.md');
} else {
  const forms = fs.readFileSync(formsPath, 'utf8');
  const formsErrBefore = errors.length;
  if (!forms.includes('https://jdanas.github.io/octopet/privacy.html')) {
    fail('store/forms.md must include https://jdanas.github.io/octopet/privacy.html');
  }
  if (!forms.includes('https://github.com/jdanas/octopet/issues')) {
    fail('store/forms.md must include https://github.com/jdanas/octopet/issues');
  }
  if (!/draft/i.test(forms) || !forms.includes('Kade')) {
    fail('store/forms.md must be marked as a draft for Kade');
  }
  if (!forms.includes('13 and over')) {
    fail('store/forms.md must specify target audience 13 and over');
  }
  if (!forms.includes('GitHub') || !forms.includes('Demo mode')) {
    fail('store/forms.md must describe GitHub sign-in and Demo mode');
  }
  if (EMAIL_RE.test(forms)) {
    fail('store/forms.md must not contain an email address');
  }
  if (errors.length === formsErrBefore) {
    console.log('OK store/forms.md: draft marker, live privacy URL, GitHub issues URL, 13+ audience, GitHub & Demo mode, no email');
  }
}

// 5) Confirm Android and iOS build configs do not pack store/
const buildFiles = [
  'android/build.gradle.kts',
  'android/settings.gradle.kts',
  'android/app/build.gradle.kts',
  'android/shared/build.gradle.kts',
  'ios/Octopet.xcodeproj/project.pbxproj',
];
for (const rel of buildFiles) {
  const text = fs.readFileSync(path.join(root, rel), 'utf8');
  if (/(?:^|[\s"'(\/=])store(?:\/|["')])/m.test(text)) {
    fail(`${rel} references store/`);
  }
}
console.log('OK packaging check: store/ is not referenced by Android Gradle or Xcode project files');

if (errors.length > 0) {
  for (const e of errors) console.error('FAIL:', e);
  process.exit(1);
}
console.log('ALL STORE ASSET CHECKS PASSED');

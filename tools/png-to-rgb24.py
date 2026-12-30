#!/usr/bin/env python3
"""Converts 8-bit RGB/RGBA PNG files in place to flat 24-bit RGB PNG (colorType=2, no alpha, no tRNS)."""
import struct
import sys
import zlib

PNG_SIG = b"\x89PNG\r\n\x1a\n"


def _paeth(a: int, b: int, c: int) -> int:
    p = a + b - c
    pa = abs(p - a)
    pb = abs(p - b)
    pc = abs(p - c)
    if pa <= pb and pa <= pc:
        return a
    if pb <= pc:
        return b
    return c


def _chunk(chunk_type: bytes, data: bytes) -> bytes:
    crc = zlib.crc32(chunk_type + data) & 0xFFFFFFFF
    return struct.pack(">I", len(data)) + chunk_type + data + struct.pack(">I", crc)


def _read_chunks(blob: bytes):
    if len(blob) < 33 or blob[:8] != PNG_SIG:
        raise ValueError("not a valid PNG")
    pos = 8
    while pos + 12 <= len(blob):
        length = struct.unpack(">I", blob[pos:pos + 4])[0]
        ctype = blob[pos + 4:pos + 8]
        data = blob[pos + 8:pos + 8 + length]
        pos += 12 + length
        yield ctype, data
        if ctype == b"IEND":
            break


def convert_in_place(path: str, expect_size: tuple[int, int] | None = None) -> tuple[int, int, int]:
    with open(path, "rb") as f:
        blob = f.read()

    ihdr = None
    idat_parts: list[bytes] = []
    for ctype, data in _read_chunks(blob):
        if ctype == b"IHDR":
            ihdr = data
        elif ctype == b"IDAT":
            idat_parts.append(data)

    if ihdr is None or len(ihdr) != 13:
        raise ValueError(f"{path}: missing or invalid IHDR")

    width, height, bit_depth, color_type, compression, filter_method, interlace = struct.unpack(">IIBBBBB", ihdr)
    if bit_depth != 8 or color_type not in (2, 6) or compression != 0 or filter_method != 0 or interlace != 0:
        raise ValueError(
            f"{path}: unsupported PNG format (bitDepth={bit_depth}, colorType={color_type}, interlace={interlace})"
        )
    if expect_size is not None and (width, height) != expect_size:
        raise ValueError(f"{path}: expected {expect_size[0]}x{expect_size[1]}, got {width}x{height}")

    bpp = 4 if color_type == 6 else 3
    stride = width * bpp
    raw = zlib.decompress(b"".join(idat_parts))
    if len(raw) != height * (stride + 1):
        raise ValueError(f"{path}: unexpected decompressed size {len(raw)} != {height * (stride + 1)}")

    prev = bytearray(stride)
    out_rows = bytearray(height * (width * 3 + 1))
    rgb_stride = width * 3

    for y in range(height):
        src_off = y * (stride + 1)
        ftype = raw[src_off]
        row = bytearray(raw[src_off + 1:src_off + 1 + stride])
        if ftype == 0:
            pass
        elif ftype == 1:
            for i in range(bpp, stride):
                row[i] = (row[i] + row[i - bpp]) & 0xFF
        elif ftype == 2:
            for i in range(stride):
                row[i] = (row[i] + prev[i]) & 0xFF
        elif ftype == 3:
            for i in range(bpp):
                row[i] = (row[i] + (prev[i] >> 1)) & 0xFF
            for i in range(bpp, stride):
                row[i] = (row[i] + ((row[i - bpp] + prev[i]) >> 1)) & 0xFF
        elif ftype == 4:
            for i in range(bpp):
                row[i] = (row[i] + prev[i]) & 0xFF
            for i in range(bpp, stride):
                row[i] = (row[i] + _paeth(row[i - bpp], prev[i], prev[i - bpp])) & 0xFF
        else:
            raise ValueError(f"{path}: unsupported PNG filter type {ftype} at row {y}")

        dst_off = y * (rgb_stride + 1)
        out_rows[dst_off] = 0  # None filter
        if bpp == 4:
            rgb_row = bytearray(rgb_stride)
            rgb_row[0::3] = row[0::4]
            rgb_row[1::3] = row[1::4]
            rgb_row[2::3] = row[2::4]
            out_rows[dst_off + 1:dst_off + 1 + rgb_stride] = rgb_row
        else:
            out_rows[dst_off + 1:dst_off + 1 + rgb_stride] = row
        prev = row

    new_ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    out_blob = PNG_SIG + _chunk(b"IHDR", new_ihdr) + _chunk(b"IDAT", zlib.compress(bytes(out_rows), 9)) + _chunk(b"IEND", b"")

    with open(path, "wb") as f:
        f.write(out_blob)

    # Re-read and verify the written file directly.
    with open(path, "rb") as f:
        check_blob = f.read()
    has_trns = False
    verified_ihdr = None
    for ctype, data in _read_chunks(check_blob):
        if ctype == b"IHDR":
            verified_ihdr = data
        elif ctype == b"tRNS":
            has_trns = True
    if verified_ihdr is None:
        raise ValueError(f"{path}: verification failed (missing IHDR)")
    vw, vh, vdepth, vtype, _, _, _ = struct.unpack(">IIBBBBB", verified_ihdr)
    if (vw, vh) != (width, height) or vdepth != 8 or vtype != 2 or has_trns:
        raise ValueError(
            f"{path}: verification failed ({vw}x{vh}, bitDepth={vdepth}, colorType={vtype}, tRNS={has_trns})"
        )
    return vw, vh, len(check_blob)


def main(argv: list[str]) -> int:
    expect_size = None
    paths: list[str] = []
    i = 0
    while i < len(argv):
        if argv[i] == "--expect-size":
            if i + 1 >= len(argv) or "x" not in argv[i + 1]:
                print("ERROR: --expect-size requires WxH (e.g. 1080x1920)", file=sys.stderr)
                return 2
            w_s, h_s = argv[i + 1].split("x", 1)
            expect_size = (int(w_s), int(h_s))
            i += 2
        else:
            paths.append(argv[i])
            i += 1
    if not paths:
        print("Usage: png-to-rgb24.py [--expect-size WxH] <file.png> ...", file=sys.stderr)
        return 2
    for path in paths:
        w, h, nbytes = convert_in_place(path, expect_size=expect_size)
        print(f"OK {path}: {w}x{h}, bitDepth=8, colorType=2 (24-bit RGB, no tRNS), {nbytes} bytes")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

#!/usr/bin/env python3
"""Verify 64-bit shared libraries in an APK or AAB have >= 16 KB PT_LOAD alignment."""
import struct
import sys
import zipfile

MIN_ALIGN = 1 << 14  # 16384 bytes (16 KB)
PT_LOAD = 1
SIXTY_FOUR_BIT_ABIS = ("arm64-v8a", "x86_64")


def check_elf64_alignment(name: str, data: bytes) -> int:
    if len(data) < 64 or data[:4] != b"\x7fELF":
        raise ValueError(f"{name}: not an ELF file")
    ei_class = data[4]
    ei_data = data[5]
    if ei_class != 2:
        raise ValueError(f"{name}: expected 64-bit ELF (EI_CLASS=2), got {ei_class}")
    if ei_data == 1:
        endian = "<"
    elif ei_data == 2:
        endian = ">"
    else:
        raise ValueError(f"{name}: unknown endianness {ei_data}")

    e_phoff = struct.unpack_from(f"{endian}Q", data, 32)[0]
    e_phentsize, e_phnum = struct.unpack_from(f"{endian}HH", data, 54)
    if e_phentsize < 56 or e_phnum == 0:
        raise ValueError(f"{name}: invalid program headers (size={e_phentsize}, num={e_phnum})")

    load_aligns = []
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        if off + 56 > len(data):
            raise ValueError(f"{name}: truncated program header {i}")
        p_type = struct.unpack_from(f"{endian}I", data, off)[0]
        if p_type == PT_LOAD:
            p_align = struct.unpack_from(f"{endian}Q", data, off + 48)[0]
            load_aligns.append(p_align)

    if not load_aligns:
        raise ValueError(f"{name}: no PT_LOAD segments found")

    min_align = min(load_aligns)
    for align in load_aligns:
        if align < MIN_ALIGN or (align % MIN_ALIGN) != 0:
            raise ValueError(
                f"{name}: PT_LOAD p_align={align} (0x{align:x}) is less than 16 KB (0x{MIN_ALIGN:x})"
            )
    return min_align


def main() -> int:
    if len(sys.argv) != 2:
        print(f"usage: {sys.argv[0]} <apk-or-aab>", file=sys.stderr)
        return 2

    archive_path = sys.argv[1]
    seen_64_abis = {abi: 0 for abi in SIXTY_FOUR_BIT_ABIS}
    total_so = 0
    errors = []

    with zipfile.ZipFile(archive_path) as zf:
        for entry in sorted(zf.namelist()):
            if not entry.endswith(".so"):
                continue
            parts = entry.split("/")
            abi = None
            for idx, part in enumerate(parts[:-2]):
                if part == "lib":
                    abi = parts[idx + 1]
                    break
            if abi is None:
                continue
            total_so += 1
            if abi not in seen_64_abis:
                continue
            seen_64_abis[abi] += 1
            try:
                min_align = check_elf64_alignment(entry, zf.read(entry))
                print(f"OK {entry}: min PT_LOAD p_align={min_align} (0x{min_align:x})")
            except ValueError as exc:
                errors.append(str(exc))

    if total_so == 0:
        print(f"OK {archive_path}: no native libraries found")
        return 0

    if seen_64_abis["arm64-v8a"] == 0:
        errors.append("native libraries present without arm64-v8a 64-bit libraries")

    if errors:
        for err in errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

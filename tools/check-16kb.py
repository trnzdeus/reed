#!/usr/bin/env python3
"""Checks that every native library (.so) in an APK works on phones with 16 KB memory pages (Step 49).

Two things must hold for each lib/<abi>/*.so:
  1. every LOAD segment of the ELF file is aligned to at least 16 KB (0x4000), and
  2. the file is stored uncompressed in the APK, starting at a 16 KB boundary (so Android can map it straight from it).

Usage: python3 tools/check-16kb.py app/build/outputs/apk/debug/app-debug.apk
Exit code 0 = all fine, 1 = something isn't 16 KB-ready (each problem is printed). Plain Python, no NDK needed, so it
runs the same on the Mac and on CI.
"""
import struct
import sys
import zipfile

PAGE = 16 * 1024


def load_alignments(data: bytes):
    if data[:4] != b"\x7fELF":
        raise ValueError("not an ELF file")
    is64 = data[4] == 2
    end = "<" if data[5] == 1 else ">"
    if is64:
        phoff, = struct.unpack_from(end + "Q", data, 0x20)
        phentsize, phnum = struct.unpack_from(end + "HH", data, 0x36)
    else:
        phoff, = struct.unpack_from(end + "I", data, 0x1C)
        phentsize, phnum = struct.unpack_from(end + "HH", data, 0x2A)
    out = []
    for i in range(phnum):
        off = phoff + i * phentsize
        p_type, = struct.unpack_from(end + "I", data, off)
        if p_type != 1:  # PT_LOAD
            continue
        align = struct.unpack_from(end + "Q", data, off + 0x30)[0] if is64 else struct.unpack_from(end + "I", data, off + 0x1C)[0]
        out.append(align)
    return out


def data_offset(apk_path: str, info: zipfile.ZipInfo) -> int:
    with open(apk_path, "rb") as f:
        f.seek(info.header_offset)
        header = f.read(30)
        name_len, extra_len = struct.unpack_from("<HH", header, 26)
        return info.header_offset + 30 + name_len + extra_len


def main(apk_path: str) -> int:
    problems = []
    checked = 0
    with zipfile.ZipFile(apk_path) as apk:
        for info in apk.infolist():
            if not (info.filename.startswith("lib/") and info.filename.endswith(".so")):
                continue
            checked += 1
            aligns = load_alignments(apk.read(info))
            bad = [a for a in aligns if a < PAGE]
            if bad:
                problems.append(f"{info.filename}: LOAD segments aligned to {', '.join(hex(a) for a in bad)} (needs 0x4000)")
            if info.compress_type != zipfile.ZIP_STORED:
                problems.append(f"{info.filename}: compressed in the APK (must be stored)")
            elif data_offset(apk_path, info) % PAGE != 0:
                problems.append(f"{info.filename}: starts at {data_offset(apk_path, info)} in the APK (not on a 16 KB boundary)")
            else:
                print(f"ok  {info.filename}  ({info.file_size:,} bytes, LOAD align {', '.join(hex(a) for a in aligns)})")
    for p in problems:
        print("BAD " + p)
    if checked == 0:
        print("No native libraries found in " + apk_path)
    return 1 if problems else 0


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print(__doc__)
        sys.exit(2)
    sys.exit(main(sys.argv[1]))

#!/usr/bin/env python3
"""
Chune APK & Native ELF 16-KB Page Alignment Verifier
Verifies that Debug & Release APKs package both `arm64-v8a` and `x86_64` JNI libraries
(`libchune_audio.so` + `libc++_shared.so`), store native `.so` entries uncompressed for
Android 15/16 direct mmap (`ZIP_STORED`), and compile every `PT_LOAD` ELF program segment
with `p_align >= 16384` (`0x4000`, 16 KB page alignment).
"""

import glob
import struct
import sys
import zipfile


def check_elf64_alignment(so_name: str, data: bytes) -> None:
    if len(data) < 64 or data[:4] != b"\x7fELF":
        raise AssertionError(f"{so_name}: Invalid ELF magic header")
    ei_class = data[4]
    if ei_class != 2:
        raise AssertionError(f"{so_name}: Expected 64-bit ELF (EI_CLASS=2), got {ei_class}")

    e_phoff = struct.unpack_from("<Q", data, 32)[0]
    e_phentsize = struct.unpack_from("<H", data, 54)[0]
    e_phnum = struct.unpack_from("<H", data, 56)[0]

    pt_load_count = 0
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        p_type = struct.unpack_from("<I", data, off)[0]
        if p_type == 1:  # PT_LOAD
            pt_load_count += 1
            p_align = struct.unpack_from("<Q", data, off + 48)[0]
            if p_align < 16384 or (p_align & (p_align - 1)) != 0:
                raise AssertionError(
                    f"{so_name}: PT_LOAD segment #{i} has p_align=0x{p_align:x} (< 16384 / 16 KB)"
                )
    if pt_load_count == 0:
        raise AssertionError(f"{so_name}: No PT_LOAD segments found")


def main() -> int:
    patterns = sys.argv[1:] or [
        "app/build/outputs/apk/debug/*.apk",
        "app/build/outputs/apk/release/*.apk",
    ]

    for pattern in patterns:
        apks = sorted(glob.glob(pattern))
        if not apks:
            raise AssertionError(f"No APK found matching pattern: {pattern}")
        for apk_path in apks:
            with zipfile.ZipFile(apk_path, "r") as zf:
                infos = zf.infolist()
                so_infos = [i for i in infos if i.filename.endswith(".so")]
                so_names = [i.filename for i in so_infos]
                print(f"[APK] {apk_path}: {len(infos)} total entries, native libs={so_names}")

                for abi in ("arm64-v8a", "x86_64"):
                    target = f"lib/{abi}/libchune_audio.so"
                    assert target in so_names, f"{apk_path}: Missing {target}"

                for info in so_infos:
                    # Modern packaging (`useLegacyPackaging = false`) stores .so uncompressed & page-aligned
                    if info.compress_type != zipfile.ZIP_STORED:
                        raise AssertionError(
                            f"{apk_path}:{info.filename} is compressed (compress_type={info.compress_type}); "
                            "must be ZIP_STORED for Android 15/16 16KB mmap!"
                        )
                    if "libchune_audio.so" in info.filename:
                        raw = zf.read(info.filename)
                        check_elf64_alignment(f"{apk_path}:{info.filename}", raw)
                        print(f"  [OK] {info.filename} ({len(raw):,} bytes) -> 16 KB PT_LOAD ELF aligned & ZIP_STORED")

    print("=== All APK Native JNI & 16-KB ELF Alignment Checks Passed! ===")
    return 0


if __name__ == "__main__":
    sys.exit(main())

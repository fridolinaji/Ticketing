#!/usr/bin/env python3
"""⭐ Guard ABI untuk APK Ticketing (Loket/Gate).

Kenapa guard ini wajib
---------------------
Library native VENDOR (`libnative-lib.so`, `libdc_mobile_mate.so`, ...)
hanya tersedia build **armeabi-v7a**. Kalau APK ikut memuat folder
`lib/arm64-v8a/` (mis. dari AndroidX), Android menetapkan
`primaryCpuAbi=arm64-v8a` dan **tidak** mengekstrak lib armeabi-v7a.

Akibatnya di tablet arm64-v8a:
  * `System.loadLibrary("native-lib")` GAGAL,
  * `verifyRuntimeKeyParity()` return false tanpa log,
  * UI menampilkan "Parity gagal: kunci native tidak cocok dengan material
    server" — padahal penyebabnya library native TIDAK TERMUAT.

Bukti: D2 Mini (arm64-v8a, Android 8.1), APK v0.3.4, 30 Des 2026.

Aturan guard
------------
1. APK **harus** punya `lib/armeabi-v7a/libnative-lib.so`.
2. APK **tidak boleh** punya folder ABI lain yang TIDAK lengkap vendor libs.
   (KITAWARKAN: presence folder arm64-v8a dengan .so AndroidX saja = bau.)

Pakai
-----
    python3 device-apps/tools/check-apk-abi.py path/ke/apk.apk
Exit code: 0 = aman, 1 = bermasalah.
"""

from __future__ import annotations

import sys
import zipfile
from collections import defaultdict

VENDOR_LIBS = (
    "libnative-lib.so",
    "libdc_mobile_mate.so",
)


def main(argv: list[str]) -> int:
    if len(argv) != 2:
        print(__doc__)
        return 1

    apk = argv[1]
    try:
        z = zipfile.ZipFile(apk)
    except (OSError, zipfile.BadZipFile) as exc:
        print(f"ERROR: APK tidak bisa dibaca: {exc}")
        return 1

    by_abi: dict[str, set[str]] = defaultdict(set)
    for name in z.namelist():
        if not name.startswith("lib/"):
            continue
        parts = name.split("/")
        if len(parts) < 3:
            continue
        by_abi[parts[1]].add(parts[2])

    print(f"APK: {apk}")
    print(f"ABI yang dipaketkan: {', '.join(sorted(by_abi)) or '(tidak ada)'}")
    for abi in sorted(by_abi):
        print(f"  lib/{abi}/  → {len(by_abi[abi])} file")

    problems: list[str] = []

    # 1) vendor libs wajib ada untuk armeabi-v7a
    v7a = by_abi.get("armeabi-v7a", set())
    for lib in VENDOR_LIBS:
        if lib not in v7a:
            problems.append(f"lib/armeabi-v7a/{lib} TIDAK ADA di APK")

    # 2) folder ABI lain harus lengkap vendor libs, atau tidak boleh ada sama sekali
    for abi in sorted(by_abi):
        if abi == "armeabi-v7a":
            continue
        missing = [lib for lib in VENDOR_LIBS if lib not in by_abi[abi]]
        if missing:
            problems.append(
                f"lib/{abi}/ ada tapi vendor libs tidak lengkap "
                f"(hilang: {', '.join(missing)}) — AKAN MEMBUAT primaryCpuAbi salah"
            )

    if problems:
        print("\n❌ APK TIDAK AMAN:")
        for p in problems:
            print(f"   - {p}")
        print(
            "\nFIX: build dengan `ndk { abiFilters += listOf(\"armeabi-v7a\") }` "
            "atau pasang dengan `adb install --abi armeabi-v7a <apk>`."
        )
        return 1

    print("\n✅ APK aman: vendor native lengkap untuk armeabi-v7a, tidak ada ABI lain.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))

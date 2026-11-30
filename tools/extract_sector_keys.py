#!/usr/bin/env python3
"""
Ekstrak kunci sektor literal (`static_key1`, `static_key2`) dari `libloket-lib.so`.

⭐ KONTRAK
---------
Vendor MDD menyematkan dua kunci 6 byte sebagai LITERAL di `.data` (file-backed,
bukan `.bss` ⇒ tidak ditimpa runtime):

    static_key1 -> vaddr 0x6000   (sektor 0: blok identitas 1-2)
    static_key2 -> vaddr 0x6006   (sektor 1,2,3,5,6,7,8: nilai produk + saldo)

Bukti pemakaiannya: disassembly `loketIsMyCard` (libloket-lib.so @0xda4) →
auth dengan key1, bila gagal fallback key2, lalu baca blok 12/13/14.

Mapping vaddr → file offset TIDAK boleh diasumsikan; dihitung dari program
header ELF (segment LOAD). Untuk libloket-lib.so:
    LOAD RW : file off 0x4e04, vaddr 0x5e04
    ⇒ file_offset(0x6000) = 0x4e04 + (0x6000 - 0x5e04) = 0x5000

⚠️ KEAMANAN: nilai kunci TIDAK PERNAH dicetak ke stdout/stderr/log/dokumen.
   Yang boleh keluar hanya fingerprint SHA-256 (16 hex char) + panjang.
   File keluaran ditulis dengan mode 600.

Penggunaan:
    python3 tools/extract_sector_keys.py \
        --so device-apps/card-reader-vendor/src/main/jniLibs/armeabi-v7a/libloket-lib.so \
        --out device-apps/card-reader-nfc/src/main/resources/sector_keys.json
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import stat
import struct
import sys
from typing import Dict, List, Optional, Tuple

# ---------------------------------------------------------------- konstanta

#: vaddr simbol `static_key1` di libloket-lib.so
STATIC_KEY1_VADDR = 0x6000
#: vaddr simbol `static_key2` di libloket-lib.so
STATIC_KEY2_VADDR = 0x6006
#: panjang kunci MIFARE Classic
KEY_LEN = 6

#: pola nama ELF: header 16 byte + e_phoff(4) + e_phentsize(2) + e_phnum(2)
PT_LOAD = 1


class ExtractionError(RuntimeError):
    """Kegagalan ekstraksi — pesan aman (tanpa nilai kunci)."""


# ------------------------------------------------------------------- ELF

def _read_elf_segments(data: bytes) -> List[Tuple[int, int, int]]:
    """Kembalikan daftar (vaddr, file_off, file_size) untuk setiap PT_LOAD."""
    if len(data) < 52 or data[:4] != b"\x7fELF":
        raise ExtractionError("bukan file ELF yang valid")
    if data[4] != 1:
        raise ExtractionError("hanya ELF 32-bit yang didukung")
    if data[5] != 1:
        raise ExtractionError("hanya little-endian yang didukung")

    e_phoff = struct.unpack_from("<I", data, 28)[0]
    e_phentsize = struct.unpack_from("<H", data, 42)[0]
    e_phnum = struct.unpack_from("<H", data, 44)[0]

    segments: List[Tuple[int, int, int]] = []
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        if off + 32 > len(data):
            break
        p_type = struct.unpack_from("<I", data, off)[0]
        if p_type != PT_LOAD:
            continue
        p_offset = struct.unpack_from("<I", data, off + 4)[0]
        p_vaddr = struct.unpack_from("<I", data, off + 8)[0]
        p_filesz = struct.unpack_from("<I", data, off + 16)[0]
        segments.append((p_vaddr, p_offset, p_filesz))
    if not segments:
        raise ExtractionError("tidak ada segment PT_LOAD")
    return segments


def vaddr_to_offset(vaddr: int, segments: List[Tuple[int, int, int]]) -> Optional[int]:
    """Mapping vaddr → file offset berdasarkan segment LOAD."""
    for seg_vaddr, seg_off, seg_filesz in segments:
        if seg_vaddr <= vaddr < seg_vaddr + seg_filesz:
            return seg_off + (vaddr - seg_vaddr)
    return None


# ------------------------------------------------------------- ekstraksi

def extract_keys(so_bytes: bytes) -> Dict[str, bytes]:
    """
    Ambil static_key1 & static_key2 dari isi `libloket-lib.so`.

    Mengembalikan dict {"key1": bytes(6), "key2": bytes(6)}.
    """
    segments = _read_elf_segments(so_bytes)

    out: Dict[str, bytes] = {}
    for label, vaddr in (("key1", STATIC_KEY1_VADDR), ("key2", STATIC_KEY2_VADDR)):
        off = vaddr_to_offset(vaddr, segments)
        if off is None:
            raise ExtractionError(
                f"vaddr 0x{vaddr:x} ({label}) tidak berada di segment PT_LOAD mana pun"
            )
        if off + KEY_LEN > len(so_bytes):
            raise ExtractionError(f"vaddr 0x{vaddr:x} ({label}) melewati akhir file")
        key = so_bytes[off:off + KEY_LEN]
        if len(key) != KEY_LEN:
            raise ExtractionError(f"panjang kunci {label} != {KEY_LEN}")
        out[label] = key
    return out


def fingerprint(key: bytes) -> str:
    """Fingerprint aman untuk log/dokumen (16 hex char pertama dari SHA-256)."""
    return hashlib.sha256(key).hexdigest()[:16]


# ------------------------------------------------------------------ main

def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Ekstrak static_key1/static_key2 dari libloket-lib.so (nilai tidak dicetak)."
    )
    parser.add_argument(
        "--so",
        default=(
            "device-apps/card-reader-vendor/src/main/jniLibs/armeabi-v7a/libloket-lib.so"
        ),
        help="path ke libloket-lib.so",
    )
    parser.add_argument(
        "--out",
        default="device-apps/card-reader-nfc/src/main/resources/sector_keys.json",
        help="path file JSON keluaran",
    )
    parser.add_argument(
        "--check",
        action="store_true",
        help="hanya verifikasi file keluaran, tanpa menulis ulang",
    )
    args = parser.parse_args(argv)

    try:
        with open(args.so, "rb") as fh:
            so_bytes = fh.read()
    except OSError as exc:
        print(f"ERROR: tidak bisa baca {args.so}: {exc}", file=sys.stderr)
        return 2

    try:
        keys = extract_keys(so_bytes)
    except ExtractionError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 3

    payload = {
        "source": os.path.basename(args.so),
        "key1": keys["key1"].hex(),
        "key2": keys["key2"].hex(),
        "key1_sha256_16": fingerprint(keys["key1"]),
        "key2_sha256_16": fingerprint(keys["key2"]),
        "sectors_key1": [0],
        "sectors_key2": [1, 2, 3, 5, 6, 7, 8],
    }

    if args.check:
        if not os.path.exists(args.out):
            print(f"MISSING: {args.out}", file=sys.stderr)
            return 4
        with open(args.out, "r", encoding="utf-8") as fh:
            current = json.load(fh)
        match = (
            current.get("key1_sha256_16") == payload["key1_sha256_16"]
            and current.get("key2_sha256_16") == payload["key2_sha256_16"]
        )
        print(
            f"{'OK' if match else 'MISMATCH'}: {args.out} "
            f"key1={payload['key1_sha256_16']} key2={payload['key2_sha256_16']}"
        )
        return 0 if match else 5

    out_dir = os.path.dirname(os.path.abspath(args.out))
    os.makedirs(out_dir, exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as fh:
        json.dump(payload, fh, indent=2, sort_keys=True)
        fh.write("\n")
    # mode 600 — file memuat material kunci
    os.chmod(args.out, stat.S_IRUSR | stat.S_IWUSR)

    # ⭐ hanya fingerprint yang dicetak — nilai kunci tidak pernah tampil
    print(
        f"OK: {args.out} (mode 600) "
        f"key1={payload['key1_sha256_16']} key2={payload['key2_sha256_16']}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

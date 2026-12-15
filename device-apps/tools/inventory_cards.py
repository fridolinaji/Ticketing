#!/usr/bin/env python3
"""
⭐⭐⭐ INVENTORY SCANNER KARTU — stock vs venue (read-only, 100% aman)

⭐⭐⭐ KENAPA INI PENTING
-----------------------
Kontrak dengan vendor sudah PUTUS ⇒ kartu tidak akan datang lagi. Jadi:
  1. Setiap kartu yang gagal diprovisioning = kartu **mati permanen**.
  2. Kita **tidak tahu** berapa kartu yang masih tipe stock vs venue.

Tool ini menjawab nomor 2 dengan bukti fisik, tanpa menulis ke kartu sama
sekali: untuk setiap kartu yang di-tap, ia baca sidik jari kunci kerja kartu
lalu membandingkannya dengan sidik jari key venue.

⭐⭐⭐ CARA PAKAI
---------------
  1. Nyalakan LOKET di tablet, hubungkan ADB (TCP).
  2. Letakkan kartu di reader DECARD.
  3. Jalankan:  ./inventory_cards.sh            # atau script python ini langsung
  4. Untuk kartu berikutnya: lepas kartu, pasang yang baru, ulangi tap.

Script ini menjalankan probe read-only per kartu dan menambahkan 1 baris
ke file CSV.

⭐⭐⭐ KEAMANAN
--------------
  - Probe yang dipakai: `VENDOR_SESSION_PROBE` → `mddTicketingActivate`
    (read blok 4 + blok 2) + `mddTicketingValidateKeyJNI` (perbandingan).
    **Nol write.** Tidak ada `mifareWriteBlock` / value-op.
  - Tidak pernah mencetak nilai kunci — hanya sidik jari SHA-256 6 hex.
  - Tidak menyentuh DB/server.
"""

import csv
import os
import re
import subprocess
import sys
import time
from datetime import datetime, timezone, timedelta

ADB = "/mnt/c/bstools/platform-tools/adb.exe"
SERIAL = "192.168.1.22:5555"
PKG = "id.mdd.ticketing.loket.debug"
ACTION = "id.mdd.ticketing.cardreadervendor.VENDOR_SESSION_PROBE"
OUT_DIR = "/home/hype_amd/workspace/ticketing-wahana/vendor/mdd/dumps"
CSV_PATH = os.path.join(
    OUT_DIR, "inventory-cards-%s.csv" % datetime.now(timezone(timedelta(hours=7))).strftime("%Y%m%d-%H%M")
)

WIB = timezone(timedelta(hours=7))


def adb(*args, timeout=60):
    cmd = [ADB, "-s", SERIAL] + list(args)
    try:
        out = subprocess.run(cmd, capture_output=True, timeout=timeout)
        return out.stdout.decode("utf-8", "replace").replace("\r", "")
    except subprocess.TimeoutExpired:
        return ""


def logcat_dump():
    return adb("logcat", "-d", "-v", "brief", timeout=90)


def logcat_clear():
    adb("logcat", "-c", timeout=40)


def probe_once():
    """Jalankan 1 probe read-only; kembalikan dict hasil atau None."""
    logcat_clear()
    adb("shell", "am", "broadcast", "--include-stopped-packages",
        "-a", ACTION, "-p", PKG, timeout=40)
    deadline = time.time() + 45
    while time.time() < deadline:
        time.sleep(2)
        log = logcat_dump()
        if "probe: selesai" in log:
            break
    log = logcat_dump()
    return parse_probe(log)


def parse_probe(log):
    """Parse output probe → dict; None kalau kartu tidak terbaca."""
    out = {}

    m = re.search(r"kartu terdeteksi uid=([0-9A-Fa-f]+)", log)
    if not m:
        return None
    out["uid"] = m.group(1).upper()

    m = re.search(r"sidik jari key kartu=(\w+)", log)
    if m:
        out["card_key_fp"] = m.group(1).upper()

    m = re.search(r"WK venue=(\w+)", log)
    if m:
        out["venue_key_fp"] = m.group(1).upper()

    m = re.search(r"mddTicketingValidateKeyJNI -> (\w+)", log)
    if m:
        out["key_validated"] = m.group(1).lower() == "true"

    m = re.search(r"mddTicketingActivate -> (\w+) err=0x([0-9a-fA-F]+)", log)
    if m:
        out["activate_ok"] = m.group(1).lower() == "true"
        out["activate_err"] = "0x" + m.group(2).upper()

    # ⭐ Klasifikasi dari sidik jari kunci kerja kartu.
    # ATURAN: sidik jari == 374708 (16 byte NOL) ⇒ STOCK (belum provisioned).
    # ⚠️ JANGAN pakai `key_validated` (mddTicketingValidateKeyJNI): live di
    #    tablet 15 Des 2026, kartu VENUE 54082C39 dan MASTER CB77F59F juga
    #    melaporkan validate=false padahal top-up native BERHASIL.
    # ⚠️ JANGAN bandingkan dengan sidik jari venue: master CD5ADB ≠ 7FD365
    #    tapi master sudah ter-provisioning.
    out["jenis"] = classify_from_fields(out.get("card_key_fp"), out.get("venue_key_fp"))

    out["waktu"] = datetime.now(WIB).strftime("%Y-%m-%d %H:%M:%S")
    return out


# ⭐ Sidik jari SHA-256 6 hex dari 16 byte NOL.
# Bukti live (15 Des 2026): stock CBD9049F / AB02DF9E / 0B55F49F → 374708;
# venue 54082C39 → 7FD365; master CB77F59F → CD5ADB.
FINGERPRINT_BLANK_WORKING_KEY = "374708"


def classify_from_fields(fp_card, fp_venue):
    """Klasifikasi dari sidik jari kunci kerja kartu.

    - `374708` (16 byte nol) ⇒ STOCK (belum diprovisioning)
    - sidik jari lain ⇒ sudah ter-provisioning (VENUE/PERSONA-ULANG),
      termasuk master card (`CD5ADB`) yang sidik jarinya ≠ venue.
    """
    if not fp_card:
        return "GAGAL"
    if fp_card.upper() == FINGERPRINT_BLANK_WORKING_KEY:
        return "STOCK"
    return "VENUE"


def main():
    if len(sys.argv) > 1 and sys.argv[1] in ("-h", "--help"):
        print(__doc__)
        return 0

    os.makedirs(OUT_DIR, exist_ok=True)
    print("Inventory scanner — kartu di reader akan dipindai READ-ONLY.")
    print("Target CSV: %s" % CSV_PATH)
    print("Letakkan kartu di reader lalu tekan ENTER (Ctrl+C untuk berhenti)")
    print("")

    header = ["waktu", "uid", "jenis", "card_key_fp", "venue_key_fp",
              "key_validated", "activate_ok", "activate_err"]

    while True:
        try:
            input("  [ENTER untuk pindai kartu berikutnya] ")
        except (EOFError, KeyboardInterrupt):
            print("\nSelesai. CSV: %s" % CSV_PATH)
            return 0

        res = probe_once()
        if res is None:
            print("  ✗ kartu tidak terbaca — cek reader / tap ulang")
            continue

        res["jenis"] = classify_from_fields(res.get("card_key_fp"), res.get("venue_key_fp"))
        row = [res.get(h, "") for h in header]

        exists = os.path.exists(CSV_PATH)
        with open(CSV_PATH, "a", newline="", encoding="utf-8") as f:
            w = csv.writer(f)
            if not exists:
                w.writerow(header)
            w.writerow(row)

        tag = {"VENUE": "✅ VENUE  (sudah ter-provisioning)",
               "STOCK": "⚠ STOCK  (belum diprovisioning — butuh mode STOK)",
               "GAGAL": "✗ GAGAL"}[res["jenis"]]
        print("  %s  uid=%s  key_fp=%s  venue_fp=%s" %
              (tag, res["uid"], res.get("card_key_fp", "?"), res.get("venue_key_fp", "?")))
        print("  → %s" % CSV_PATH)


if __name__ == "__main__":
    sys.exit(main())

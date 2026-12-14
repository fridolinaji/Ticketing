#!/usr/bin/env python3
"""Tangkap dump 64 blok dari probe CARD_FULL_DUMP di tablet (streaming).

Buffer logcat Android 7.1 cepat penuh spam `debug_driver`, jadi blok awal
ter-evict. Solusinya: baca stream logcat **sambil** probe berjalan, filter
di sisi Python (tanpa grep/sed --line-buffered yang tidak tersedia).

Pakai:
    python vendor/mdd/tools/capture_card_dump.py <out> [serial]
"""
import re
import subprocess
import sys
import time

ADB = "/mnt/c/bstools/platform-tools/adb.exe"
SERIAL = sys.argv[2] if len(sys.argv) > 2 else "192.168.1.22:5555"
OUT = sys.argv[1] if len(sys.argv) > 1 else "/tmp/dump_post.txt"

PROBE_PKG = "id.mdd.ticketing.cardreadervendor"
APP_PKG = "id.mdd.ticketing.loket.debug"

# Format baris log probe:
#   "probe: S00 B0          1234567890ABCDEF..."
#   "probe: S03 B3(trailer) 1234567890ABCDEF..."
LINE_RE = re.compile(r"probe: S\d\d B(\d\d)(\(trailer\))?\s+([0-9A-Fa-f]{32})")


def adb(*args, timeout=120):
    return subprocess.run(
        [ADB, "-s", SERIAL] + list(args),
        capture_output=True, text=True, timeout=timeout,
    )


def main():
    # 1) Siapkan: matikan app (engine dimatikan → guard probe dump lolos)
    adb("shell", "am force-stop " + APP_PKG)
    time.sleep(2)

    # 2) Buka stream logcat dulu, supaya tidak ada blok yang ter-evict
    proc = subprocess.Popen(
        [ADB, "-s", SERIAL, "logcat", "-s", "VendorCardDump:V"],
        stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True,
        bufsize=1,
    )

    time.sleep(2)

    # 3) Trigger probe (background supaya stream logcat langsung menangkap)
    trigger = subprocess.Popen(
        [ADB, "-s", SERIAL, "shell",
         "am broadcast --include-stopped-packages -a "
         f"{PROBE_PKG}.CARD_FULL_DUMP -p {APP_PKG}"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )

    blocks = {}
    deadline = time.time() + 120
    while time.time() < deadline:
        if proc.stdout is None:
            break
        line = proc.stdout.readline()
        if not line:
            break
        m = LINE_RE.search(line)
        if m:
            blocks[int(m.group(1))] = m.group(3).upper()
        if len(blocks) == 64:
            break

    trigger.terminate()

    proc.terminate()
    try:
        proc.wait(timeout=5)
    except Exception:
        proc.kill()

    with open(OUT, "w", encoding="utf-8") as fh:
        for b in sorted(blocks):
            fh.write(f"B{b:02d} {blocks[b]}\n")

    print(f"blok tertangkap: {len(blocks)} -> {OUT}")
    missing = [b for b in range(64) if b not in blocks]
    if missing:
        print(f"blok hilang ({len(missing)}): {missing}")
    return 0 if len(blocks) == 64 else 1


if __name__ == "__main__":
    raise SystemExit(main())

#!/usr/bin/env bash
# =============================================================================
# run-probe-card-persona.sh
# Jalankan probe info-kartu (read-only) dan re-persona (WRITE) pada kartu venue.
#
# ⚠️ PERINGATAN: mode RE-PERSONA menulis persona + expiry ke kartu fisik.
#    Hanya jalankan atas izin eksplisit pemilik proyek.
#
# PEMAKAIAN:
#   bash device-apps/tools/run-probe-card-persona.sh info            # READ-ONLY
#   bash device-apps/tools/run-probe-card-persona.sh persona         # WRITE + verifikasi
#   bash device-apps/tools/run-probe-card-persona.sh both
#
# ENV (opsional):
#   ADB_SERIAL   default 192.168.1.45:5555
#   PKG          default id.mdd.ticketing.loket.debug
#   DELTA        default 31536000 (detik, untuk mode persona)
# =============================================================================
set -uo pipefail

ADB="${ADB_BIN:-/mnt/c/bstools/platform-tools/adb.exe}"
SERIAL="${ADB_SERIAL:-192.168.1.45:5555}"
PKG="${PKG:-id.mdd.ticketing.loket.debug}"
DELTA="${DELTA:-31536000}"
MODE="${1:-info}"

LIB="id.mdd.ticketing.cardreadervendor"
OUT_DIR="${OUT_DIR:-/home/hype_amd/.hermes/profiles/ticketing/cache/scratch}"
mkdir -p "$OUT_DIR"

say() { printf '\n=== %s ===\n' "$*"; }

# ── 0) Cek koneksi ───────────────────────────────────────────────────────────
if ! "$ADB" -s "$SERIAL" get-state >/dev/null 2>&1; then
  echo "ERROR: tablet tidak terjangkau di $SERIAL" >&2
  exit 1
fi

# ── 1) Stop app ─────────────────────────────────────────────────────────────
# Penting: engine native LOKET mengunci reader & menabrak "engine active".
say "stop LOKET (biar mesin native idle & reader tidak dikunci)"
"$ADB" -s "$SERIAL" shell "am force-stop $PKG" >/dev/null 2>&1 || true
sleep 2

# ── 2) Buffer logcat diperbesar + capture per tag ───────────────────────────
"$ADB" -s "$SERIAL" logcat -G 16M >/dev/null 2>&1 || true
LOG="$OUT_DIR/probe-persona.log"
: > "$LOG"

capture() {
  local tag="$1"
  "$ADB" -s "$SERIAL" logcat -s "$tag:V" > "$LOG" 2>&1 &
  echo $!
}

say "capture log per-tag"
CAP_PID="$(capture 'VendorCardInfo:V VendorPostPerso:V VendorSession:V MddNativeEngine:V AndroidRuntime:E')"
sleep 2

# ── 3) Broadcast probe ─────────────────────────────────────────────────────
run_probe() {
  local action="$1" comp="$2" wait_s="$3"
  say "broadcast $action (tunggu ${wait_s}s)"
  "$ADB" -s "$SERIAL" shell \
    "am broadcast -a ${LIB}.${action} -n ${PKG}/${LIB}.${comp}" 2>&1 | tr -d '\r' | tail -1
  sleep "$wait_s"
  printf '\n--- log probe ---\n'
  tr -d '\r' < "$LOG" | grep -vE 'debug_driver|wpa_supplicant|subsystem_ramdump|cnss-daemon' | tail -60
}

case "$MODE" in
  info)
    run_probe CARD_INFO_PROBE 'VendorCardInfoProbe$ProbeReceiver' 16
    ;;
  persona)
    run_probe POST_PERSONO_PROBE 'VendorPostPersoProbe$ProbeReceiver' 26
    ;;
  both)
    run_probe CARD_INFO_PROBE 'VendorCardInfoProbe$ProbeReceiver' 16
    run_probe POST_PERSONO_PROBE 'VendorPostPersoProbe$ProbeReceiver' 26
    run_probe CARD_INFO_PROBE 'VendorCardInfoProbe$ProbeReceiver' 16
    ;;
  *)
    echo "MODE tidak dikenal: $MODE (pakai: info | persona | both)" >&2
    kill "$CAP_PID" 2>/dev/null || true
    exit 2
    ;;
esac

kill "$CAP_PID" 2>/dev/null || true
say "selesai — log penuh: $LOG"

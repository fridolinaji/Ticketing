#!/usr/bin/env bash
# =============================================================================
# Provision payload venue (MDD_MK / MDD_MC / MDD_WK) ke storage privat LOKET.
# =============================================================================
# PAYLOAD ASLI VENUE — DIPULIHKAN 9 Des 2026
#   Sumber : log app ticketing vendor di tablet
#            /sdcard/Download/MultidayaLogging-01-01-1970.txt
#            (baris "D/debug_response: <944 hex>")
#   Bukti  : 944 hex + newline = 945 byte = ukuran file `vendor_dr.hex` asli
#            yang hilang saat APK LOKET diinstal ulang (9 Des 2026, 10:12).
#   Cadangan: backend/storage/app/private/venue_payload.hex      (mode 600, gitignored)
#              backend/storage/app/private/venue_payload_variants.json (4 varian)
#
# PAYLOAD INI RAHASIA (berisi kunci venue MDD) — JANGAN pernah commit.
#
# ⚠️ Script ini HANYA menulis file ke storage privat aplikasi.
#    Tidak menyentuh kartu fisik, tidak menyentuh data produksi server.
#
# PEMAKAIAN:
#   bash device-apps/tools/provision-venue-payload.sh [SERIAL] [VARIANT]
#
#   SERIAL  : default 192.168.1.45:5555  (TCP; ganti ke USB serial bila perlu)
#   VARIANT : 1..4 (default 1 = varian paling sering dipakai, 21 kemunculan)
# =============================================================================
set -euo pipefail

SERIAL="${1:-192.168.1.45:5555}"
VARIANT="${2:-1}"
PKG="id.mdd.ticketing.loket.debug"

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PRIV_DIR="${REPO_ROOT}/backend/storage/app/private"

# ── Locate adb (Windows build dipakai pada sesi ini) ────────────────────────
ADB="${ADB:-}"
if [[ -z "${ADB}" ]]; then
  for cand in \
      "/mnt/c/bstools/platform-tools/adb.exe" \
      "$(command -v adb 2>/dev/null || true)" \
      "${ANDROID_HOME:-}/platform-tools/adb"
  do
    if [[ -n "${cand}" && -x "${cand}" ]]; then ADB="${cand}"; break; fi
  done
fi
[[ -n "${ADB}" ]] || { echo "ERROR: adb tidak ditemukan (set ADB=...)" >&2; exit 1; }

# ── Pilih payload ───────────────────────────────────────────────────────────
PAYLOAD="${PRIV_DIR}/venue_payload.hex"
if [[ "${VARIANT}" != "1" ]]; then
  PAYLOAD="${PRIV_DIR}/venue_payload_variants.json"   # dibaca di bawah
fi

if [[ "${VARIANT}" == "1" ]]; then
  [[ -f "${PAYLOAD}" ]] || { echo "ERROR: ${PAYLOAD} tidak ada" >&2; exit 1; }
  HEX="$(tr -d ' \t\r\n' < "${PAYLOAD}")"
else
  [[ -f "${PAYLOAD}" ]] || { echo "ERROR: ${PAYLOAD} tidak ada" >&2; exit 1; }
  HEX="$(python3 - "$PAYLOAD" "$VARIANT" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
idx = int(sys.argv[2]) - 1
if not 0 <= idx < len(data):
    raise SystemExit(f"varian {sys.argv[2]} di luar rentang 1..{len(data)}")
print(data[idx]["hex"])
PY
)"
fi

BYTE_LEN=$(( ${#HEX} / 2 ))
echo "== provision payload venue =="
echo "   serial  : ${SERIAL}"
echo "   varian  : ${VARIANT}"
echo "   hex len : ${#HEX} (${BYTE_LEN} byte)"

# ── Pastikan perangkat terjangkau ────────────────────────────────────────────
if ! "${ADB}" -s "${SERIAL}" get-state >/dev/null 2>&1; then
  echo "ERROR: ${SERIAL} tidak terjangkau." >&2
  echo "       USB  : ${ADB} devices" >&2
  echo "       TCP  : ${ADB} -s <ip>:5555 connect   (lihat Panduan-Connect-Hardware.md)" >&2
  exit 1
fi

TMP_REMOTE="/data/local/tmp/vendor_dr_payload.hex"

# ── Push lewat adb push (BINARY-SAFE — jangan pakai 'adb shell cat >') ───────
# ⚠️ `adb shell` di Windows mengonversi LF→CRLF dan merusak file biner.
"${ADB}" -s "${SERIAL}" push "${PRIV_DIR}/venue_payload.hex" "${TMP_REMOTE}" >/dev/null 2>&1 \
  || { echo "ERROR: push gagal" >&2; exit 1; }

if [[ "${VARIANT}" != "1" ]]; then
  printf '%s\n' "${HEX}" > /tmp/_venue_payload.hex
  "${ADB}" -s "${SERIAL}" push /tmp/_venue_payload.hex "${TMP_REMOTE}" >/dev/null 2>&1 \
    || { echo "ERROR: push varian gagal" >&2; exit 1; }
  rm -f /tmp/_venue_payload.hex
fi

# ── Salin ke storage privat aplikasi ────────────────────────────────────────
"${ADB}" -s "${SERIAL}" shell \
  "run-as ${PKG} sh -c 'cat ${TMP_REMOTE} > files/vendor_dr.hex'" >/dev/null 2>&1 \
  || { echo "ERROR: '${PKG}' belum terpasang (build+install dulu)" >&2; exit 1; }

"${ADB}" -s "${SERIAL}" shell "run-as ${PKG} rm -f ${TMP_REMOTE}" >/dev/null 2>&1 || true

# ── Verifikasi: ukuran + prefix harus cocok ─────────────────────────────────
REMOTE_LEN="$( { "${ADB}" -s "${SERIAL}" shell "run-as ${PKG} sh -c 'wc -c < files/vendor_dr.hex'" 2>/dev/null | tr -d '\r\n ' ; } || true )"
REMOTE_HEAD="$( { "${ADB}" -s "${SERIAL}" shell "run-as ${PKG} sh -c 'dd if=files/vendor_dr.hex bs=32 count=1 2>/dev/null'" 2>/dev/null | tr -d '\r\n ' ; } || true )"

echo "   device  : ${REMOTE_LEN} byte, prefix ${REMOTE_HEAD}"

EXPECT_LEN=$(( ${#HEX} + 1 ))     # +1 untuk newline
if [[ "${REMOTE_LEN}" != "${EXPECT_LEN}" ]]; then
  echo "ERROR: ukuran di device ${REMOTE_LEN} != ${EXPECT_LEN}" >&2
  exit 1
fi
if [[ "${REMOTE_HEAD}" != "${HEX:0:32}" ]]; then
  echo "ERROR: prefix di device tidak cocok" >&2
  exit 1
fi

echo "OK — payload venue terpasang di files/vendor_dr.hex"
echo
echo "Langkah berikutnya (butuh reader DECARD terpasang):"
echo "  ${ADB} -s ${SERIAL} shell 'am broadcast -a id.mdd.ticketing.cardreadervendor.SELF_PROVISION_PROBE'"
echo "  ${ADB} -s ${SERIAL} logcat -d | grep -E 'activateDebug|triple venue|mddTicketingActivate'"

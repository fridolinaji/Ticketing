#!/usr/bin/env bash
# ⭐⭐⭐ Workaround input teks di tablet SUNMI (ADB).
#
# ⭐⭐⭐ MASALAH
# `adb shell input text` pada ROM SUNMI D2 Mini **mengKorup karakter**:
#   "DEV-TEST-0001" -> "E-EST0010"  (huruf hilang & tertukar)
# Per-keyevent dengan jeda 550 ms juga gagal — hanya karakter terakhir yang
# sampai ("d").
#
# ⭐ INI BUKAN BUG APLIKASI — ini kekacauan tooling ADB di ROM tersebut.
# (Bukti: dengan fix debounce di LoketViewModel, logcat tablet menunjukkan
#  1 request `card-validation` untuk 13 ketikan — logika app sudah benar.)
#
# ⭐⭐⭐ SOLUSI: **dua strategi**, pilih yang hasilnya PERSIS COCOK.
#
#   Strategi A — `input text` SATU karakter demi satu (jeda 1.2 s).
#     SDK `input text` mengirim 1 char per injeksi, jadi tidak ada
#     "burst" 13 karakter yang korup seperti `input text "DEV-TEST-0001"`.
#
#   Strategi B — `input keyevent` per karakter (huruf besar pakai
#     KEYCODE_SHIFT_LEFT + KEYCODE_<HURUF>).
#     ⚠️ tiap `input keyevent` = injeksi TERPISAIN ⇒ state shift TIDAK
#     selalu terbawa ⇒ huruf besar bisa jadi huruf kecil.
#     Karena itu B hanya dipakai kalau A gagal.
#
#   Verifikasi tiap strategi lewat `uiautomator dump` (isi field EditText).
#
# PEMAKAIAN:
#   ./adb-input.sh <serial> <teks>
#   ./adb-input.sh TN03201E40006 "DEV-TEST-0001"
#
# KELUARAN: 0 = PERSIS COCOK, 2 = TIDAK COCOK, 3 = tidak bisa verifikasi,
#           1 = device tidak terjangkau / tidak ada field.
#
# CATATAN PENTING: kalau hasilnya TIDAK COCOK, JANGAN lanjutkan
# (misal jangan konfirmasi top-up) — cek ulang dari awal.

set -uo pipefail

ADB="${ADB:-/mnt/c/bstools/platform-tools/adb.exe}"
SERIAL="${1:?serial device wajib}"
TEXT="${2:?teks wajib}"

DELAY_PER_CHAR="${DELAY_PER_CHAR:-1.2}"
DELAY_PER_DEL="${DELAY_PER_DEL:-0.08}"
MAX_DEL="${MAX_DEL:-30}"

log() { printf '%s\n' "$*"; }

SC="${TMPDIR:-/tmp}"
UI_XML="$SC/_adb_input_ui.xml"

dump_ui() {
  "$ADB" -s "$SERIAL" shell uiautomator dump /sdcard/_adb_input_ui.xml >/dev/null 2>&1 || return 1
  "$ADB" -s "$SERIAL" pull /sdcard/_adb_input_ui.xml "$UI_XML" >/dev/null 2>&1 || return 1
  [ -s "$UI_XML" ]
}

# ── parser XML: koordinat tengah & isi EditText pertama ────────────────────
parse_field() {
  python3 - "$UI_XML" "$1" <<'PY' 2>/dev/null
import re, sys
mode = sys.argv[2]
try:
    xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
except Exception:
    sys.exit(1)
for m in re.finditer(r'<node ([^>]*?)>', xml):
    a = m.group(1)
    if 'class="android.widget.EditText"' in a:
        if mode == "coord":
            b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', a)
            if not b:
                continue
            v = list(map(int, b.groups()))
            print((v[0] + v[2]) // 2, (v[1] + v[3]) // 2)
        else:
            t = re.search(r'text="([^"]*)"', a)
            print(t.group(1) if t else "")
        break
PY
}

field_coord() { parse_field coord; }
field_text()  { parse_field text; }

clear_field() {
  "$ADB" -s "$SERIAL" shell input keyevent KEYCODE_MOVE_END >/dev/null 2>&1
  sleep 0.3
  for _ in $(seq 1 "$MAX_DEL"); do
    "$ADB" -s "$SERIAL" shell input keyevent KEYCODE_DEL >/dev/null 2>&1
    sleep "$DELAY_PER_DEL"
  done
  sleep 0.6
}

# ── Strategi A: input text satu karakter ───────────────────────────────────
type_strategy_a() {
  local ch
  for (( i=0; i<${#TEXT}; i++ )); do
    ch="${TEXT:$i:1}"
    case "$ch" in
      '-') "$ADB" -s "$SERIAL" shell input keyevent KEYCODE_MINUS >/dev/null 2>&1 ;;
      *)   "$ADB" -s "$SERIAL" shell "input text '$ch'" >/dev/null 2>&1 ;;
    esac
    sleep "$DELAY_PER_CHAR"
  done
}

# ── Strategi B: keyevent per karakter (huruf besar + shift) ─────────────────
type_strategy_b() {
  local ch up
  for (( i=0; i<${#TEXT}; i++ )); do
    ch="${TEXT:$i:1}"
    case "$ch" in
      '-') "$ADB" -s "$SERIAL" shell input keyevent KEYCODE_MINUS >/dev/null 2>&1 ;;
      [0-9]) "$ADB" -s "$SERIAL" shell input keyevent "KEYCODE_$ch" >/dev/null 2>&1 ;;
      [a-z]) "$ADB" -s "$SERIAL" shell input keyevent "KEYCODE_$(printf '%s' "$ch" | tr 'a-z' 'A-Z')" >/dev/null 2>&1 ;;
      [A-Z]) "$ADB" -s "$SERIAL" shell input keyevent KEYCODE_SHIFT_LEFT >/dev/null 2>&1
             sleep 0.25
             "$ADB" -s "$SERIAL" shell input keyevent "KEYCODE_$ch" >/dev/null 2>&1 ;;
      *)   "$ADB" -s "$SERIAL" shell "input text '$ch'" >/dev/null 2>&1 ;;
    esac
    sleep "$DELAY_PER_CHAR"
  done
}

verify() {
  sleep 1.2
  dump_ui || return 1
  field_text
}

log "=== adb-input: serial=$SERIAL len=${#TEXT} ==="

if ! "$ADB" -s "$SERIAL" get-state >/dev/null 2>&1; then
  log "GAGAL: device $SERIAL tidak terjangkau"
  exit 1
fi

if ! dump_ui; then
  log "GAGAL: uiautomator dump tidak berhasil"
  exit 1
fi

COORD="$(field_coord)"
if [ -z "${COORD:-}" ]; then
  log "GAGAL: tidak ada EditText di layar"
  exit 1
fi
CX="${COORD%% *}"; CY="${COORD##* }"
log "field di ($CX,$CY)"

# ── percobaan per strategi ─────────────────────────────────────────────────
for STRAT in a b; do
  log "--- strategi $STRAT ---"
  "$ADB" -s "$SERIAL" shell "input tap $CX $CY" >/dev/null 2>&1
  sleep 1.0
  clear_field

  if [ "$STRAT" = "a" ]; then type_strategy_a; else type_strategy_b; fi

  FIELD="$(verify)" || { log "dump verifikasi gagal"; continue; }
  log "isi field akhir: '$FIELD'"

  if [ "$FIELD" = "$TEXT" ]; then
    log "HASIL: ✅ PERSIS COCOK (strategi $STRAT)"
    exit 0
  fi
  log "strategi $STRAT: TIDAK COCOK (panjang ${#FIELD} vs ${#TEXT})"
done

log "HASIL: ⚠ TIDAK COCOK dengan kedua strategi"
log "JANGAN lanjutkan (mis. konfirmasi top-up) — ulangi dari awal atau pakai keyboard manual"
exit 2

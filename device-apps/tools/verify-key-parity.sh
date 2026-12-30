#!/usr/bin/env bash
# ⭐⭐⭐ Verifikasi PARITY kunci 3DES device ↔ server (A3).
#
# ⭐⭐⭐ KENAPA INI ADA
# ------------------------------------------------------------------------
# `getKeyJNI()` (`libnative-lib.so` @ `0x3d8bc`) **tidak punya cabang** —
# disassembly membuktikan ia selalu memuat 24 byte dari `.rodata` @ `0x7d036`.
#   Dan 24 byte itu **sha256-identik** dengan `material->key()` yang dipegang server.
#   ⭐ Offset kanonik = 0x7d036 (kunci biner: e3 a3 + 22 byte ASCII).
#   ⚠️ 0x7d038 = ASCII penuh "1q2w3e4r5t6y7u8i9o0pazsx" itu OFF-BY-2 —
#      TIDAK boleh dipakai: native membaca 2 byte lebih awal. Dulu material
#      server dibuat dari offset itu ⇒ parity GAGAL di semua device.
#
# ⇒-- 3DES yang dipegang device = yang dipegang server, SECARA BAWAAN.
#   Key ceremony tidak perlu di-install untuk lapisan 3DES ini.
#
# ⭐ Skrip ini membandingkan **sidik jari non-reversible** (bukan nilai kunci)
# dari sisi device (logcat `CardProbe`) dengan sisi server (KeyMaterial).
# Nilai kunci tidak pernah dicetak, tidak pernah travels.
#
# ⭐ Format sidik jari = **6 hex char lowercase** = 3 byte pertama SHA-256.
# ⚠️ HARUS identik dengan `CardProbe.fingerprintBytes()` — kalau panjangnya
#    beda, perbandingan selalu gagal walau kuncinya sama.
#
# PEMAKAIAN:
#   ./verify-key-parity.sh <serial>      # default: TN03201E40006
#
# KELUARAN: "PARITY OK" / "PARITY MISMATCH" + sidik jari kedua sisi.

set -uo pipefail

ADB="${ADB:-/mnt/c/bstools/platform-tools/adb.exe}"
SERIAL="${1:-TN03201E40006}"
BACKEND="${BACKEND:-/home/hype_amd/workspace/ticketing-wahana/backend}"

log() { printf '%s\n' "$*"; }

log "=== verify-key-parity: serial=$SERIAL ==="

# ── 1. Sisi server: fingerprint material->key() ───────────────────────────────
# ⭐ Sidik jari = 6 hex char = 3 byte pertama SHA-256.
# ⚠️ HARUS sama persis dengan `CardProbe.fingerprintBytes()`:
#    digest.take(3).joinToString("") { "%02x".format(it) }
#    ⇒ 6 hex char lowercase.
SERVER_FP=$(cd "$BACKEND" && php artisan tinker --execute='
$m = app(\App\Services\Gate\KeyMaterial::class);
echo substr(hash("sha256", $m->key()), 0, 6);
' 2>/dev/null | tr -d '\r' | grep -oE '^[0-9a-f]{6}$' | tail -1)

if [ -z "${SERVER_FP:-}" ]; then
  log "GAGAL: tidak bisa ambil fingerprint material server (php artisan tinker)"
  exit 1
fi
log "server  material->key() fingerprint = $SERVER_FP"

# ── 2. Sisi device: picu probe, ambil sidik jari dari logcat ────────────────
if ! "$ADB" -s "$SERIAL" get-state >/dev/null 2>&1; then
  log "GAGAL: device $SERIAL tidak terjangkau via ADB"
  log "       (bisa juga lewat ADB WiFi: adb connect 192.168.1.20)"
  exit 1
fi

log "device  memicu probe CardProbe (butuh reader USB terpasang untuk tahap.reader)..."
"$ADB" -s "$SERIAL" logcat -c >/dev/null 2>&1

# ⭐ Component EKSPLISIT — lebih andal daripada implicit broadcast.
# `CardProbe$ProbeReceiver` terdaftar di manifest APP LOKET
# (bukan gate) => receiver hanya ada kalau APK loket terpasang.
# `wait=true` => probe terus mencoba sampai 120 detik (reader mungkin belum siap).
# ⭐ Broadcast IMPLISIT (component explicit tidak firing di ROM D2 Mini ini).
# ⭐ App loket HARUS aktif dulu: Android 7.1 memblokir broadcast ke app
#   yang berada di state stopped (setelah force-stop).
"$ADB" -s "$SERIAL" shell am start -n id.mdd.ticketing.loket.debug/id.mdd.ticketing.loket.MainActivity >/dev/null 2>&1
sleep 6
"$ADB" -s "$SERIAL" shell am broadcast \
  -a id.mdd.ticketing.cardreadervendor.PROBE --ez wait true >/dev/null 2>&1

DEVICE_FP=""
# 120 detik: probe punya masa hidup 120 detik & percobaan buka reader 5x jeda 1.5 dtk
for _ in $(seq 1 60); do
  sleep 2
  # ⭐ 6 hex char (lihat catatan di sisi server).
  DEVICE_FP=$("$ADB" -s "$SERIAL" logcat -d -s CardProbe 2>/dev/null \
    | grep -oE 'PARITY-3DES: fingerprint = [0-9a-f]{6}' \
    | grep -oE '[0-9a-f]{6}$' | tail -1)
  [ -n "$DEVICE_FP" ] && break
done

if [ -z "${DEVICE_FP:-}" ]; then
  log "GAGAL: sidik jari device tidak ditemukan dalam 120 detik"
  log "       cek manual: adb logcat -d -s CardProbe | grep PARITY"
  exit 2
fi
log "device  getKeyJNI() fingerprint     = $DEVICE_FP"

# ── 3. Bandingkan ────────────────────────────────────────────────────────────
if [ "$SERVER_FP" = "$DEVICE_FP" ]; then
  log ""
  log "HASIL: ✅ PARITY OK — device & server memegang kunci 3DES yang sama"
  log "        (parity bawaan dari .rodata @ 0x7d036 - kunci biner 2 byte non-ASCII di depan)"
  exit 0
fi

log ""
log "HASIL: ❌ PARITY MISMATCH"
log "        server=$SERVER_FP  device=$DEVICE_FP"
log "        ⇒ kunci 3DES device BEDA dari server."
log "          Kemungkinan .so vendor yang dipakai device berbeda, atau"
log "          perangkat memakai vendor app yang menimpa kunci."
exit 3

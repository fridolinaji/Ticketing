#!/bin/bash
# ⭐ Instrumentsi bersih untuk uji registrasi kartu (Sesi C Tahap 2B).
#
# Masalah yang diselesaikan:
#  - logcat ring buffer hanya 256KB & sudah penuh ⇒ log saat tap kartu hilang
#  - stdout server backend went ke PIPE ⇒ access log file tidak pernah terisi
#
# Yang dilakukan:
#  1. Buat direktori log khusus (mode 700)
#  2. Jalankan ulang backend `php -S` dengan stdout+stderr → file log
#  3. logcat → file log khusus (buffer penuh tidak masalah, fileemy grows)
#  4. Laporkan PID supaya bisa dihentikan
set -uo pipefail

ROOT="/home/hype_amd/workspace/ticketing-wahana"
LOGDIR="/home/hype_amd/.hermes/profiles/ticketing/cache/scratch/sesi-c2b"
ADB="/mnt/c/bstools/platform-tools/adb.exe"
TARGET="192.168.1.27:5555"

mkdir -p "$LOGDIR"; chmod 700 "$LOGDIR"

# ── 1. stop server lama ───────────────────────────────────────────────
OLD=$(pgrep -f "php8.5 -S 0.0.0.0:8137" | tr '\n' ' ')
if [ -n "$OLD" ]; then
  echo "⏹ stop server lama (pid: $OLD)"
  kill $OLD 2>/dev/null
  sleep 2
  kill -9 $OLD 2>/dev/null
fi

# ── 2. start server dengan stdout ke file ─────────────────────────────
cd "$ROOT/backend/public"
echo "▶ start backend :8137 (log → $LOGDIR/backend.log)"
PHP_CLI_SERVER_WORKERS=4 php8.5 -S 0.0.0.0:8137 \
  ../vendor/laravel/framework/src/Illuminate/Foundation/resources/server.php \
  > "$LOGDIR/backend.log" 2>&1 &
SRV=$!
echo "$SRV" > "$LOGDIR/backend.pid"
sleep 4

# ── 3. logcat ke file ─────────────────────────────────────────────────
rm -f "$LOGDIR/logcat.log"
nohup "$ADB" -s "$TARGET" logcat -v time > "$LOGDIR/logcat.log" 2>&1 &
echo "$!" > "$LOGDIR/logcat.pid"
sleep 2

# ── 4. verifikasi ─────────────────────────────────────────────────────
echo "  server pid: $SRV   logcat pid: $(cat "$LOGDIR/logcat.pid")"
curl -s -o /dev/null -w "  health check: HTTP %{http_code}\n" http://127.0.0.1:8137/api/health
echo "  log server : $LOGDIR/backend.log"
echo "  log logcat : $LOGDIR/logcat.log"
echo
echo "✅ instrumen siap. Untuk menghentikan:"
echo "   kill \$(cat $LOGDIR/backend.pid) \$(cat $LOGDIR/logcat.pid)"

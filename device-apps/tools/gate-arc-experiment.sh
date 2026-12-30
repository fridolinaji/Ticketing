#!/bin/bash
# ⭐⭐⭐ EKSPERIMEN BUSUR GERBANG "KAKI 3" (Gate P18Q, 30 Des 2026)
#
# Problem: palang TERBUKA ✅ (relay nyala) tapi gerbang cuma bergerak SEDIKIT
#          ⇒ orang tetap tak bisa lewat meski status open.
#
# Hipotesis:
#   H1 — relay ON cuma sesaat (app auto-close 3-5 detik) ⇒ gate berayun
#        sebentar lalu balik (spring-return).
#   H2 — palang gerbang terpasang di channel relay LAIN (1/2/3/4).
#   H3 — perintah yang tepat bukan *OUT<n>ON# tapi *TRIG<n># (momentary).
#
# Yang dilakukan: buka tiap channel dengan TAHAN relay beberapa detik,
# lalu tanya operator apakah gerbang berayun penuh / lewat.
#
# CARA PAKAI:
#   ADB=/mnt/c/bstools/platform-tools/adb.exe
#   $ADB connect 192.168.2.166:5555
#   sh gate-arc-experiment.sh          # default: channel 1, tahan 30 detik
#   HOLD=45 CH=2 sh gate-arc-experiment.sh
#
# ⚠️ Gerbang AKAN TERBUKA sungguhan. Pastikan area aman.
set -u

ADB="${ADB:-/mnt/c/bstools/platform-tools/adb.exe}"
SERIAL="${SERIAL:-192.168.2.166:5555}"
PORT="${PORT:-/dev/ttyS2}"
BAUD="${BAUD:-9600}"
HOLD="${HOLD:-30}"          # detik relay ditahan ON
CH="${CH:-1}"               # channel yang diuji
D="$ADB -s $SERIAL"

say() { echo; echo "════ $* ════"; }

say "0. koneksi & bersihkan port"
timeout 20 $ADB connect "$SERIAL" 2>&1 | tail -1 | sed 's/^/  /'
timeout 30 $D shell "am force-stop id.mdd.ticketing.gate" 2>&1 | sed 's/^/  /'
sleep 2

say "1. UJI TAHAN — tahan *OUT${CH}ON# selama ${HOLD} detik"
echo "  ⭐ DOKUMENTASI SEKARANG: how far the gate swings with a LONG hold."
echo "  ⭐ TIME: $(date '+%H:%M:%S')  → t+$((HOLD))s = $(date -d "+$HOLD seconds" '+%H:%M:%S' 2>/dev/null)"

timeout $((HOLD + 20)) $D shell "exec 3<>$PORT; stty -F $PORT $BAUD raw -echo 2>/dev/null; printf '*OUT${CH}ON#' >&3; sleep $HOLD; printf '*OUT${CH}OFF#' >&3; sleep 2; cat <&3" 2>&1 | sed 's/^/  respons: /'

say "2. selesai — $*CH=$CH, hold=${HOLD}s"
echo "  → tanya operator: apakah gerbang kini berayun PENUH (bisa dilalui)?"
echo "  → kalau masih sedikit: coba CH=2 / CH=3 / CH=4 (H2)"
echo "  → kalau channel 1 neuer sudah penuh: naikkan durasi buka di app"
echo "     (GateBarrierController AUTO_CLOSE_MS / durasi buka 3 detik)."

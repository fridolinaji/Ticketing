#!/bin/sh
# ⭐⭐⭐ SWEEP CHANNEL + TRIG — cari output mana yang menggerakkan gerbang kaki-3.
# Gate Decard P18Q (device 192.168.2.156), 30 Des 2026 00:0x
#
# Bhatasan ON selama ${HOLD} detik per channel.
# Semua respons dicetak lengkap dengan timestamp (detik sejak MULAI).
PORT=/dev/ttyS2
BAUD=9600
HOLD=${HOLD:-12}

exec 3<>$PORT
stty -F $PORT $BAUD raw -echo 2>/dev/null

T0=$(date +%s.%N)
ts() { echo "$T0" | awk -v n="$(date +%s.%N)" '{printf "%.2f", n-$1}'; }

say() { echo ""; echo "===== $* ====="; }

drain() {
  # baca byte yang tersedia (non-blocking-ish) selama $1 detik
  end=$(( $(date +%s) + $1 ))
  while [ $(date +%s) -lt $end ]; do
    if read -r -N1 -t 1 -u 3 c 2>/dev/null; then
      printf "t=%ss  byte=%s\n" "$(ts)" "$(printf '%s' "$c" | od -c | head -1 | awk '{$1="";print}')"
    fi
  done
}

for CH in 2 3 4; do
  say "CHANNEL $CH : ON tahan ${HOLD}s"
  printf "*OUT${CH}ON#" >&3
  echo "  [t=$(ts)s] dikirim *OUT${CH}ON#"
  drain $((HOLD - 2))
  printf "*OUT${CH}OFF#" >&3
  echo "  [t=$(ts)s] dikirim *OUT${CH}OFF#"
  drain 3
done

for CH in 1 2 3 4; do
  say "TRIGGER *TRIG${CH}# (momentary)"
  printf "*TRIG${CH}#" >&3
  echo "  [t=$(ts)s] dikirim *TRIG${CH}#"
  drain 5
done

say "SELESAI"
printf "*OUT1OFF#" >&3

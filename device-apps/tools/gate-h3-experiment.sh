#!/bin/sh
# ⭐⭐⭐ UJI HIPOTESIS "GERBANG KAKI-3" (Gate Decard P18Q, device .156)
#
# Fakta terukur:
#   * channel 1 = output yang menggerakkan gerbang  (channel 2/3/4 tidak ada input)
#   * tahan 30 detik pun gerbang "cuma bergerak sedikit" (observasi operator)
#   * TIDAK ada feedback posisi gerbang (input hanya loopback saat OFF)
#
# Hipotesis:
#   H-A  relay perlu di-REFRESH (pulse)  → ulangi *OUT1ON# tiap ~1 detik
#   H-B  gerbang butuh 2 sinyal         → *OUT1ON# (buka) + *OUT2ON# / *OUT3ON# (tahan/stop)
#   H-C  perintah kombinasi                 → *OUT1ON# + *TRIG1#
#
# Jalankan: sh /data/local/tmp/h3.sh
PORT=/dev/ttyS2
BAUD=9600

exec 3<>$PORT
stty -F $PORT $BAUD raw -echo 2>/dev/null

say() { echo ""; echo "===== $* ====="; }
off_all() {
  for c in 1 2 3 4; do printf "*OUT${c}OFF#" >&3; done
  sleep 1
}

say "H-A: PULSE REFRESH — *OUT1ON# diulang tiap 1 detik, total 25 detik"
i=0
while [ $i -lt 25 ]; do
  printf "*OUT1ON#" >&3
  sleep 1
  i=$((i+1))
done
printf "*OUT1ONOFF#" >&3 2>/dev/null
sleep 1
off_all
sleep 2
timeout 1 cat <&3
echo "  (H-A selesai)"

say "H-B: DUA SINYAL — *OUT1ON# + *OUT2ON# bersamaan, 15 detik"
printf "*OUT1ON#" >&3
printf "*OUT2ON#" >&3
sleep 15
off_all
sleep 2
timeout 1 cat <&3
echo "  (H-B selesai)"

say "H-C: OUT1 + TRIGGER — *OUT1ON# lalu *TRIG1#, 15 detik"
printf "*OUT1ON#" >&3
sleep 2
printf "*TRIG1#" >&3
sleep 13
off_all
sleep 2
timeout 1 cat <&3
echo "  (H-C selesai)"

say "SELESAI"

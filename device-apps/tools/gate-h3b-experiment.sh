#!/bin/sh
# ⭐⭐⭐ ULANG EKSPERIMEN GERBANG KAKI-3 (Gate Decard P18Q, device 192.168.2.156)
# 30 Des 2026 00:1x — jalankan ulang dengan jeda jelas antar-fase.
#
# Fakta terukur sebelumnya:
#   - channel 1 = output yang menggerakkan gerbang (2/3/4 tanpa input)
#   - tahan 30 detik hasilnya sama dengan 5 detik
#   - *in1onok# = loopback status (bukan sensor posisi)
#
# Fase:
#   H-A  pulse refresh   : *OUT1ON# diulang tiap 1 detik (25x)
#   H-B  dua sinyal      : *OUT1ON# + *OUT2ON# bersamaan (20 detik)
#   H-C  open + trigger  : *OUT1ON# lalu *TRIG1# (20 detik)
#   H-D  tiga sinyal     : *OUT1ON# + *OUT2ON# + *OUT3ON# (20 detik)
#
# Jalankan: sh /data/local/tmp/h3b.sh
PORT=/dev/ttyS2
BAUD=9600
GAP=8      # jeda antar-fase (detik) — operator siap-siap observe

exec 3<>$PORT
stty -F $PORT $BAUD raw -echo 2>/dev/null

banner() {
  echo ""
  echo "############################################################"
  echo "#  $1"
  echo "#  $2"
  echo "############################################################"
  echo "MULAI: $(date '+%H:%M:%S')   (hemat $3 detik, lalu jeda $GAP detik)"
}

off_all() {
  for c in 1 2 3 4; do printf "*OUT${c}OFF#" >&3; done
  sleep 1
}

# ── H-A ──────────────────────────────────────────────────────────────
banner "H-A : PULSE REFRESH" "kirim *OUT1ON# tiap 1 detik, 25x (relay di-refresh)" 25
i=0
while [ $i -lt 25 ]; do
  printf "*OUT1ON#" >&3
  sleep 1
  i=$((i+1))
done
sleep 2
off_all
sleep 2
echo "--- H-A selesai $(date '+%H:%M:%S') ---"
sleep $GAP

# ── H-B ──────────────────────────────────────────────────────────────
banner "H-B : DUA SINYAL" "kirim *OUT1ON# + *OUT2ON# BERSAMAAN, tahan 20 detik" 20
printf "*OUT1ON#" >&3
printf "*OUT2ON#" >&3
sleep 20
sleep 2
off_all
sleep 2
echo "--- H-B selesai $(date '+%H:%M:%S') ---"
sleep $GAP

# ── H-C ──────────────────────────────────────────────────────────────
banner "H-C : OPEN + TRIGGER" "kirim *OUT1ON# lalu *TRIG1#, tahan 20 detik" 20
printf "*OUT1ON#" >&3
sleep 2
printf "*TRIG1#" >&3
sleep 18
sleep 2
off_all
sleep 2
echo "--- H-C selesai $(date '+%H:%M:%S') ---"
sleep $GAP

# ── H-D ──────────────────────────────────────────────────────────────
banner "H-D : TIGA SINYAL" "kirim *OUT1ON# + *OUT2ON# + *OUT3ON# BERSAMAAN, tahan 20 detik" 20
printf "*OUT1ON#" >&3
printf "*OUT2ON#" >&3
printf "*OUT3ON#" >&3
sleep 20
sleep 2
off_all
sleep 2
echo "--- H-D selesai $(date '+%H:%M:%S') ---"

echo ""
echo "=== SEMUA FASE SELESAI $(date '+%H:%M:%S') ==="
echo "=== jawaban protocol: ==="
timeout 2 cat <&3

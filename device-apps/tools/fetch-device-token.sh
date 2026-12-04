#!/bin/bash
# ⭐ Ambil device token dari DataStore tablet LOKET (via ADB) — TANPA mencetak nilainya.
#
# ⚠️ Token hanya ditulis ke file mode 600 di scratch. Tidak pernah dicetak ke
#    stdout/log/vault. Berguna untuk uji endpoint device dari host.
set -uo pipefail

ADB="/mnt/c/bstools/platform-tools/adb.exe"
TARGET="192.168.1.27:5555"
PKG="id.mdd.ticketing.loket.debug"
OUT="/home/hype_amd/.hermes/profiles/ticketing/cache/scratch/dev_device_token.txt"

mkdir -p "$(dirname "$OUT")"

# 1) Tarik file DataStore ke /sdcard, lalu pull ke host.
"$ADB" -s "$TARGET" shell "run-as $PKG cat files/datastore/ticketing_device_config.preferences_pb" \
    > /tmp/_ds.pb 2>/dev/null

if [ ! -s /tmp/_ds.pb ]; then
  echo "⛔ DataStore tablet tidak terbaca (ADB: $TARGET). Cek koneksi ADB."
  exit 1
fi

# 2) Decode protobuf: cari string yang panjangnya >= 20 dan-hex (device token).
TOKEN=$(python3 - <<'PY'
import re
data = open('/tmp/_ds.pb','rb').read()
# token hex 40 char / base64; ambil kandidat string dari protobuf
cands = []
for m in re.finditer(rb'([\x20-\x7e]{20,120})', data):
    s = m.group(1).decode('ascii', 'ignore')
    cands.append(s)
best = None
for s in cands:
    if len(s) >= 32 and re.fullmatch(r'[A-Za-z0-9_\-]{32,120}', s):
        best = s
        break
print(best or '')
PY
)

if [ -z "$TOKEN" ]; then
  echo "⛔ device token tidak ditemukan di DataStore tablet"
  rm -f /tmp/_ds.pb
  exit 1
fi

# 3) Tulis ke file mode 600 (nilai TIDAK dicetak).
umask 077
printf '%s' "$TOKEN" > "$OUT"
chmod 600 "$OUT"
rm -f /tmp/_ds.pb

echo "✅ device token diambil dari tablet → $OUT (mode 600, panjang=${#TOKEN}, nilai tidak dicetak)"

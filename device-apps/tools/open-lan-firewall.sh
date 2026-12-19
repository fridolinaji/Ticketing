#!/usr/bin/env bash
# Buka firewall Windows agar tablet/perangkat di LAN bisamengakses backend dev
# (http://<IP-WINDOWS>:8010) tanpa adb reverse tunnel.
#
# PERLU ADMIN -> akan muncul popup UAC di Windows: klik Yes.
#
# Contoh:
#   bash device-apps/tools/open-lan-firewall.sh
#   bash device-apps/tools/open-lan-firewall.sh 8010
#
# Catatan: script ini membuat rule 'ticketing-dev-8010' (idempotent).
#_rule dibatasi RemoteAddress LocalSubnet -> hanya jaringan lokal.
set -euo pipefail

PORT="${1:-8010}"
RULE_NAME="ticketing-dev-$(echo "$PORT" | tr -d ' ')"
WIN_TEMP_DIR="/mnt/c/Users/HYPEAM~1/AppData/Local/Temp"
PS1_NAME="ticketing-fw-$PORT.ps1"
LOG_WIN="$WIN_TEMP_DIR/ticketing-fw-$PORT-log.txt"

if [ ! -d "$WIN_TEMP_DIR" ]; then
  echo "ERROR: tidak bisa akses Windows temp: $WIN_TEMP_DIR" >&2
  exit 1
fi

cat > /tmp/"$PS1_NAME" <<EOF
\$ErrorActionPreference = 'Continue'
\$LOG = "$LOG_WIN"
function L(\$m) {
  \$line = (Get-Date -Format 'HH:mm:ss') + ' ' + \$m
  try { Add-Content -Path \$LOG -Value \$line -Encoding utf8 -ErrorAction Stop } catch { }
  Write-Output \$line
}

L "== ticketing firewall: inbound TCP $PORT (rule $RULE_NAME) =="

Get-NetFirewallRule -DisplayName '$RULE_NAME' -ErrorAction SilentlyContinue |
  Remove-NetFirewallRule -ErrorAction SilentlyContinue

try {
  New-NetFirewallRule -DisplayName '$RULE_NAME' -Direction Inbound -Action Allow \`
    -Protocol TCP -LocalPort $PORT -Profile Any -RemoteAddress LocalSubnet -ErrorAction Stop | Out-Null
  L "OK rule dibuat: $RULE_NAME (inbound TCP $PORT, LocalSubnet)"
} catch {
  L ("FAIL: " + \$_.Exception.Message)
}

try {
  \$v = Get-NetFirewallRule -DisplayName '$RULE_NAME' -ErrorAction Stop
  L ("VERIFIKASI: " + (\$v | Select-Object DisplayName, Enabled, Direction, Action, Profile | Out-String).Trim().Replace("\`r\`n", " | "))
} catch { L "VERIFIKASI_FAIL: rule tidak ada" }

L "DONE_MARKER"
EOF

cp -f /tmp/"$PS1_NAME" "$WIN_TEMP_DIR/$PS1_NAME"
rm -f "$LOG_WIN"

echo "Menjalankan elevated (popup UAC akan muncul di Windows -> klik Yes)..."
PS_PATH="C:\\Users\\HYPEAM~1\\AppData\\Local\\Temp\\$PS1_NAME"
/mnt/c/Windows/System32/WindowsPowerShell/v1.0/powershell.exe -NoProfile -Command \
  "Start-Process -FilePath 'powershell.exe' -Verb RunAs -ArgumentList '-NoProfile','-ExecutionPolicy','Bypass','-File','$PS_PATH'" \
  >/dev/null 2>&1 || true

echo "Menunggu konfirmasi..."
for _ in $(seq 1 40); do
  sleep 3
  if grep -q DONE_MARKER "$LOG_WIN" 2>/dev/null; then break; fi
done

echo "=== LOG ==="
if [ -f "$LOG_WIN" ]; then
  tr -d '\000' < "$LOG_WIN"
else
  echo "(tidak ada log -> UAC mungkin dibatalkan)"
  exit 1
fi

grep -q "OK rule dibuat" "$LOG_WIN" || { echo "GAGAL: rule tidak berhasil dibuat"; exit 1; }

# Verifikasi dari sisi WSL: port harus listening
echo
echo "=== Verifikasi listener lokal ==="
ss -ltn | grep ":$PORT" || echo "PERINGATAN: tidak ada listener di port $PORT (server dev belum jalan?)"

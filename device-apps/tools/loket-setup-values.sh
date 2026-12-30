#!/usr/bin/env bash
# ⭐⭐⭐ Helper setup APK LOKET / GATE.
#
# Fungsi: MENAMPILKAN nilai yang perlu diketik operator di tablet.
#
# ⭐⭐⭐ PERUBAHAN PENTING (30 Des 2026) — helper ini DIREVISI total:
#
#   Versi LAMA men Printing:
#     - Device Token  <- dari `SEED_DEVICE_TOKEN` di backend/.env  (GLOBAL!)
#     - Shared Key    <- dari credential PERTAMA di DB
#     - SN            <- dari credential PERTAMA di DB
#     - Terminal      <- dari terminal PERTAMA di DB
#
#   Kombinasi itu TIDAK PERNAH kohesif: token global + shared key device
#   lain + SN device lain. Di server klien (30 Des) helper ini bataikan
#   tablet GATE lama: device loket baru/setup dikasih material gate lama
#   => key ceremony "sukses" tapi parity device-server GAGAL
#   ("kunci native tidak cocok dengan material server").
#
#   ⭐ VERSI BARU hanya mencetak SATU hal: PAIRING CODE untuk terminal
#   target. Device lalu claim sendiri => token + shared key device itu
#   DIBUAT SPESIFIK untuk device itu (rotasi shared key saat pairing).
#   Tidak ada secret global yang dicetak lagi.
#
# ⚠️ OUTPUT INI MENGANDUNG SECRET (kode pairing 6 digit).
#    Jangan di-share, jangan di-screenshot, jangan di-paste ke chat/dokumen.
#    Jalankan langsung di terminal, lalu tempel langsung ke tablet.
#
# Pakai:
#   bash device-apps/tools/loket-setup-values.sh --terminal LOK-09
#   bash device-apps/tools/loket-setup-values.sh --list
#   bash device-apps/tools/loket-setup-values.sh --terminal LOK-09 --no-secret
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
BACKEND="$ROOT/backend"
ENVFILE="$BACKEND/.env"
SHOW_SECRET=1
TERMINAL=""
MODE="setup"

# ⭐ parse argumen berpasangan
while [ $# -gt 0 ]; do
  case "$1" in
    --terminal) TERMINAL="${2:-}"; shift 2 ;;
    --list) MODE="list"; shift ;;
    --no-secret) SHOW_SECRET=0; shift ;;
    -h|--help) sed -n '2,32p' "${BASH_SOURCE[0]}"; exit 0 ;;
    *) shift ;;
  esac
done

log() { printf '\n=== %s ===\n' "$1"; }
fail() { printf '\n❌ %s\n' "$1" >&2; exit 1; }

[ -f "$ENVFILE" ] || fail "backend/.env tidak ditemukan: $ENVFILE"
cd "$BACKEND"

# ── MODE LIST: terminal Gate/Loket yang tersedia ─────────────────────────
if [ "$MODE" = "list" ]; then
  php artisan tinker --execute="
foreach (\App\Models\Terminal::query()->orderBy('id')->get() as \$t) {
    \$type = \App\Models\TerminalType::query()->find(\$t->terminal_type_id);
    \$isGL = \$type ? \App\Models\TerminalType::isGateOrLoket(\$type->name, \$type->code) : false;
    echo \$t->terminal_code . '  |  ' . \$t->name
       . '  |  type=' . (\$type ? \$type->code : '-')
       . '  |  id=' . \$t->id
       . (\$isGL ? '  <= [bisa pairing]' : '')
       . PHP_EOL;
}
" 2>/dev/null
  exit 0
fi

[ -n "$TERMINAL" ] || fail "wajib: --terminal <KODE_TERMINAL>  (lihat daftar: --list)"

# ── Terbitkan pairing code untuk terminal target ─────────────────────────
# ⭐ kode_gate diambil dari mapping gate_sectors (identik dengan admin UI)
#    ⇒ operator TIDAK bisa mengetik kode gate yang salah.
ISSUED="$(php artisan tinker --execute="
\$terminal = \App\Models\Terminal::query()->where('terminal_code', '${TERMINAL}')->first();
if (! \$terminal) { echo 'TIDAK_ADA'; exit; }

\$gates = \App\Models\ProductSector::query()
    ->join('gate_sectors', 'gate_sectors.product_sector_id', '=', 'product_sectors.id')
    ->where('product_sectors.merchant_id', \$terminal->merchant_id)
    ->where('gate_sectors.merchant_id', \$terminal->merchant_id)
    ->where('gate_sectors.terminal_id', \$terminal->id)
    ->distinct()
    ->pluck('product_sectors.kode_gate')
    ->map(fn (\$g) => (int) \$g)
    ->all();

if (count(\$gates) !== 1) { echo 'GATE_AMBIGU:' . count(\$gates); exit; }

\$issued = app(\App\Services\Device\DevicePairingService::class)->issue(
    (int) \$terminal->id,
    (int) \$terminal->merchant_id,
    (int) \$gates[0],
    null
);
echo 'OK=' . \$issued['code']
   . '|EXP=' . \$issued['expires_at']
   . '|TID=' . \$issued['terminal_code']
   . '|KG=' . \$issued['kode_gate']
   . '|MID=' . \$terminal->merchant_id
   . '|NAME=' . \$terminal->name;
" 2>&1)" || fail "gagal menerbitkan pairing code"

case "$ISSUED" in
  TIDAK_ADA) fail "terminal '$TERMINAL' tidak ada di DB" ;;
  GATE_AMBIGU:*) fail "terminal '$TERMINAL' memetakan ke lebih dari 1 wahana — perbaiki mapping dulu" ;;
  OK=*) : ;;
  *) fail "gagal menerbitkan pairing code untuk '$TERMINAL': $ISSUED" ;;
esac

CODE="$(printf '%s' "$ISSUED"   | tr '|' '\n' | sed -n 's/^OK=//p'   | head -1)"
EXP="$(printf '%s' "$ISSUED"    | tr '|' '\n' | sed -n 's/^EXP=//p'  | head -1)"
TID="$(printf '%s' "$ISSUED"    | tr '|' '\n' | sed -n 's/^TID=//p'  | head -1)"
KG="$(printf '%s' "$ISSUED"     | tr '|' '\n' | sed -n 's/^KG=//p'   | head -1)"
MID="$(printf '%s' "$ISSUED"    | tr '|' '\n' | sed -n 's/^MID=//p'  | head -1)"
TNAME="$(printf '%s' "$ISSUED"  | tr '|' '\n' | sed -n 's/^NAME=//p' | head -1)"

[ -n "$CODE" ] || fail "kode pairing kosong — cek output: $ISSUED"

# ── Base URL ─────────────────────────────────────────────────────────────
PORT=""
for cand in 8010 8000 8080; do
  command -v ss >/dev/null 2>&1 || break
  ss -ltn 2>/dev/null | awk -v p=":$cand" '$4 ~ p"$" {found=1} END {exit !found}' || continue
  code="$(curl -s -o /dev/null -w '%{http_code}' -X POST "http://127.0.0.1:${cand}/dolan/v1/gate/sync" \
    -H 'Content-Type: application/json' -d '{}' --max-time 5 2>/dev/null || echo 000)"
  if [ "$code" = "401" ]; then PORT="$cand"; break; fi
done
[ -n "$PORT" ] || PORT=8010

log "Nilai untuk layar pairing APK (Loket / Gate)"
cat <<EOF
Base URL server      : http://127.0.0.1:${PORT}/   <= ISI INI di tablet (lewat tunnel USB)
Merchant ID (mid)    : $MID
Kode Terminal (tid)  : $TID   ($TNAME)
Kode Wahana (gate)   : $KG
EOF

if [ "$SHOW_SECRET" = "1" ]; then
  cat <<EOF

Kode Pairing (6)     : $CODE
Berlaku s/d         : $EXP
EOF
  cat <<'EOF'

(URL LAN langsung — HANYA kalau server jalan di Windows / ada portproxy)
EOF
else
  printf '\nKode Pairing (6)     : [ disembunyikan — pakai tanpa --no-secret ]\n'
fi

cat <<'EOF'

⭐ Device TIDAK butuh Device Token / Shared Key anymore.
   APK akan claim sendiri => server membuat token + shared key KHUSUS
   device itu (shared key lama device lain di-rotate).

⚠️  Tempel langsung ke tablet. Jangan foto layar, jangan salin ke chat/dokumen.
EOF

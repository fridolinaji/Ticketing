#!/usr/bin/env bash
# =============================================================================
# generate-license-keypair.sh — Generate keypair penerbit lisensi (SISI VENDOR)
# =============================================================================
# ⭐ Runs on OUR machine, NOT on the client server.
# ⭐ The PRIVATE key never leaves this machine; only the PUBLIC key ships.
#
# Usage:
#   bash tools/license-vendor/generate-license-keypair.sh [key_id]
#
# Output (in $LICENSE_ISSUER_DIR, default /home/hype_amd/secrets/ticketing-license-issuer):
#   issuer-private.pem   mode 600  ← VENDOR ONLY, never commit, never ship
#   issuer-public.pem    mode 644  ← goes into the deploy package
#   trusted-keys.json    mode 644  ← goes into the deploy package (tls/license/)
#
# ⭐ Re-running with an existing key_id is SAFE: it refuses to overwrite.
#    Key rotation = use a NEW key_id (both keys can be trusted at once).
# =============================================================================
set -euo pipefail

RED=$'\033[0;31m'; GRN=$'\033[0;32m'; YLW=$'\033[0;33m'; CYN=$'\033[0;36m'; RST=$'\033[0m'
ok()   { echo "  ${GRN}✅${RST} $1"; }
info() { echo "  ${CYN}ℹ️ ${RST} $1"; }
die()  { echo "  ${RED}❌${RST} $1"; exit 1; }

ISSUER_DIR="${LICENSE_ISSUER_DIR:-/home/hype_amd/secrets/ticketing-license-issuer}"
KEY_ID="${1:-k$(date +%Y%m)}"
BITS="${LICENSE_KEY_BITS:-4096}"

echo "════════════════════════════════════════════════════════════"
echo "  Generate Keypair Penerbit Lisensi"
echo "  key_id : $KEY_ID"
echo "  dir    : $ISSUER_DIR"
echo "════════════════════════════════════════════════════════════"

command -v openssl >/dev/null 2>&1 || die "openssl tidak ada"

# ── 1. Buat direktori (mode 700 — hanya owner boleh akses) ──────────────────
mkdir -p "$ISSUER_DIR"
chmod 700 "$ISSUER_DIR"
ok "Direktori penerbit (mode 700): $ISSUER_DIR"

PRIV="$ISSUER_DIR/issuer-private-$KEY_ID.pem"
PUB="$ISSUER_DIR/issuer-public-$KEY_ID.pem"

# ── 2. Jangan timpa key yang sudah ada ──────────────────────────────────────
if [ -f "$PRIV" ]; then
  die "Private key untuk key_id '$KEY_ID' sudah ada ($PRIV).
  ⭐ Tidak ditimpa — mungkin kunci lama masih dipakai lisensi aktif.
  ⭐ Untuk rotasi, pakai key_id BARU (mis. k$(date +%Y%m)-r2)."
fi

# ── 3. Generate RSA keypair ─────────────────────────────────────────────────
info "Membuat RSA $BITS keypair (bisa beberapa detik)…"
openssl genpkey -algorithm RSA -pkeyopt "rsa_keygen_bits:$BITS" -out "$PRIV" 2>/dev/null
chmod 600 "$PRIV"
openssl pkey -in "$PRIV" -pubout -out "$PUB" 2>/dev/null
chmod 644 "$PUB"
ok "Private key : $PRIV (mode 600)"
ok "Public key  : $PUB (mode 644)"

# ── 4. Fingerprint untuk cross-check ───────────────────────────────────────
FP=$(openssl pkey -in "$PRIV" -pubout -outform DER 2>/dev/null | openssl dgst -sha256 | awk '{print $2}')
echo "$FP" > "$ISSUER_DIR/issuer-fingerprint-$KEY_ID.txt"
ok "Fingerprint SHA-256 (public key): $FP"

# ── 5. Trusted key store JSON (format yang dibaca TrustedKeyStore) ───────────
TRUSTED="$ISSUER_DIR/trusted-keys-$KEY_ID.json"
cat > "$TRUSTED" <<EOF
{
  "keys": [
    {
      "key_id": "$KEY_ID",
      "pem": "$(sed 's/$/\\n/' "$PUB" | tr -d '\n')",
      "valid_from": "$(date -Iseconds)",
      "valid_to": null
    }
  ]
}
EOF
chmod 644 "$TRUSTED"
ok "Trusted key store: $TRUSTED"

# ── 6. Verifikasi keypair benar-benar pas ──────────────────────────────────
if openssl pkey -in "$PRIV" -pubout 2>/dev/null | diff -q - "$PUB" >/dev/null; then
  ok "Verifikasi: private key cocok dengan public key"
else
  die "VERIFIKASI GAGAL — private/public tidak pasangan!"
fi

# ── 7. Uji tanda tangan nyata ───────────────────────────────────────────────
SIG=$(printf 'selamat pagi' | openssl dgst -sha256 -sign "$PRIV" 2>/dev/null | base64 -w0)
if printf 'selamat pagi' | openssl dgst -sha256 -verify "$PUB" -signature <(printf '%s' "$SIG" | base64 -d) 2>&1 | grep -q "Verified OK"; then
  ok "Uji tanda tangan: VERIFIED OK"
else
  die "Uji tanda tangan GAGAL"
fi

cat <<EOF

  ${GRN}════════════════════════════════════════════════════════════${RST}
  ${GRN}Keypair siap.${RST}  key_id = ${KEY_ID}

  ${CYN}LANGKAH BERIKUTNYA (SISI VENDOR):${RST}
    1. Salin public key ke paket deploy:
         cp $TRUSTED deploy/tls/license/trusted-keys.json
    2. Set key_id penerbit saat menerbitkan lisensi:
         export LICENSE_ISSUER_KEY_ID=$KEY_ID
         export LICENSE_ISSUER_PRIVATE_KEY_PATH=$PRIV
    3. Terbitkan lisensi:
         bash tools/license-vendor/issue-license.sh --merchant=1 --months=1

  ${YLW}⛔ JANGAN PERNAH:${RST}
    - commit $PRIV ke git
    - kirim $PRIV ke klien
    - simpan $PRIV di Obsidian / chat / email
  ${GRN}════════════════════════════════════════════════════════════${RST}
EOF

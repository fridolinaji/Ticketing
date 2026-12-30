#!/usr/bin/env bash
# apply-backend-patch.sh - Terapkan patch backend ke server klien (Windows+IIS)
# dari WSL. Menjalankan deploy/windows/10-patch-backend-gate.ps1 DI SERVER.
#
# Pola: verify -> backup -> change -> audit -> verify (rollback otomatis di server)
#
# Pakai:
#   bash deploy/linux/apply-backend-patch.sh <ssh-user> <host> <file-password>
#
# ⚠️ File password berisi secret. Parameter ke-3 dipakai lewat askpass helper
#    sementara yang DIHAPUS setelah selesai. Jangan simpan password di repo.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PS1_SCRIPT="$REPO_ROOT/deploy/windows/10-patch-backend-gate.ps1"

SSH_USER="${1:-}"
SSH_HOST="${2:-}"
PASS_FILE="${3:-}"

[ -n "$SSH_USER" ] || { echo "❌ Pemakaian: apply-backend-patch.sh <ssh-user> <host> <file-password>" >&2; exit 1; }
[ -n "$SSH_HOST" ] || { echo "❌ host kosong" >&2; exit 1; }
[ -f "$PASS_FILE" ] || { echo "❌ file password tidak ada: $PASS_FILE" >&2; exit 1; }

WORK="$(mktemp -d)"
cleanup() {
  rm -rf "$WORK"
  [ -n "${ASKPASS_FILE:-}" ] && rm -f "$ASKPASS_FILE"
}
trap cleanup EXIT

# ── 1. Build patch zip (hanya 5 file yang ditimpa) ───────────────────────
echo "=== 1. Siapkan paket patch ==="
PATCH_DIR="$WORK/patch"
mkdir -p "$PATCH_DIR"
FILES=(
  "backend/app/Http/Controllers/Api/Gate/GateController.php"
  "backend/app/Http/Middleware/AuthenticateDevice.php"
  "backend/app/Models/DeviceCredential.php"
  "backend/app/Services/Device/DevicePairingService.php"
  "backend/app/Services/Gate/DeviceKeyService.php"
)
for f in "${FILES[@]}"; do
  [ -f "$REPO_ROOT/$f" ] || { echo "❌ file tidak ada: $f" >&2; exit 1; }
  dest="$PATCH_DIR/${f#backend/}"
  mkdir -p "$(dirname "$dest")"
  cp "$REPO_ROOT/$f" "$dest"
done
echo "  $(printf '%s\n' "${FILES[@]}" | wc -l) file masuk patch zip"

ZIP="$WORK/backend-patch.zip"
( cd "$PATCH_DIR" && zip -qr "$ZIP" . ) || { echo "❌ zip gagal" >&2; exit 1; }
echo "  zip: $(du -h "$ZIP" | cut -f1)"

# ── 2. Askpass helper (hapus otomatis saat keluar) ───────────────────────
ASKPASS_FILE="$WORK/askpass.sh"
cat > "$ASKPASS_FILE" <<'EOF'
#!/usr/bin/env bash
head -n 1 "$PASSFILE_ENV"
EOF
chmod 700 "$ASKPASS_FILE"
export PASSFILE_ENV="$PASS_FILE"
export SSH_ASKPASS="$ASKPASS_FILE"
export SSH_ASKPASS_REQUIRE=force
export DISPLAY="${DISPLAY:-:0}"

SSH_OPTS=(-o StrictHostKeyChecking=accept-new -o PreferredAuthentications=password -o PubkeyAuthentication=no)

# ── 3. Connectivity check ────────────────────────────────────────────────
echo ""
echo "=== 2. Cek konektivitas $SSH_USER@$SSH_HOST ==="
if ! ssh "${SSH_OPTS[@]}" "$SSH_USER@$SSH_HOST" "echo OK" >/dev/null 2>&1; then
  echo "❌ tidak bisa SSH ke $SSH_USER@$SSH_HOST" >&2
  exit 1
fi
echo "  SSH OK"

# ── 4. Upload ────────────────────────────────────────────────────────────
echo ""
echo "=== 3. Upload patch + skrip ==="
REMOTE_TMP="C:/Windows/Temp/ticketing-patch-$(date +%Y%m%d-%H%M%S)"
ssh "${SSH_OPTS[@]}" "$SSH_USER@$SSH_HOST" "powershell -NoProfile -Command \"New-Item -ItemType Directory -Force -Path '$REMOTE_TMP' | Out-Null\"" >/dev/null
scp "${SSH_OPTS[@]}" "$ZIP" "$SSH_USER@$SSH_HOST:$REMOTE_TMP/backend-patch.zip" >/dev/null
scp "${SSH_OPTS[@]}" "$PS1_SCRIPT" "$SSH_USER@$SSH_HOST:$REMOTE_TMP/10-patch-backend-gate.ps1" >/dev/null
echo "  upload OK -> $REMOTE_TMP"

# ── 5. Jalankan patch di server ──────────────────────────────────────────
echo ""
echo "=== 4. Jalankan patch di server ==="
set +e
ssh "${SSH_OPTS[@]}" "$SSH_USER@$SSH_HOST" \
  "powershell -NoProfile -ExecutionPolicy Bypass -File '$REMOTE_TMP/10-patch-backend-gate.ps1' -PatchZip '$REMOTE_TMP/backend-patch.zip'"
RC=$?
set -e

# ── 6. Bersihkan upload ──────────────────────────────────────────────────
ssh "${SSH_OPTS[@]}" "$SSH_USER@$SSH_HOST" "powershell -NoProfile -Command \"Remove-Item -Recurse -Force '$REMOTE_TMP' -ErrorAction SilentlyContinue\"" >/dev/null 2>&1 || true

echo ""
if [ "$RC" -eq 0 ]; then
  echo "✅ DEPLOY SUKSES (exit 0)"
elif [ "$RC" -eq 2 ]; then
  echo "⛔ DEPLOY GAGAL → ROLLBACK OTOMATIS dijalankan di server (exit 2)"
else
  echo "⚠️  DEPLOY exit=$RC (periksa output di atas)"
fi
exit $RC

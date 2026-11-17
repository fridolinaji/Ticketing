#!/usr/bin/env bash
# ⭐ Verifikasi parity PHP <-> JAVA untuk inti kripto `library/v1/*`.
#
# Menjalankan oracle Java (JCE javax.crypto) dan implementasi PHP
# (OpenSSL) pada vektor yang sama, lalu membandingkan:
#   · DK (kunci turunan)
#   · ciphertext (hex)
#   · Base64
#
# Keluar dengan kode 0 kalau identik.
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAVA_BIN="${JAVA_HOME:-/home/hype_amd/jdk-17.0.13+11}/bin"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

mkdir -p "$DIR/tools/classes"
"$JAVA_BIN/javac" -d "$DIR/tools/classes" "$DIR/tools/CryptoOracle.java"

fail=0
while IFS='|' read -r mk mc wk pt || [ -n "${mk:-}" ]; do
  # ⭐ Lewati baris kosong & komentar
  [ -z "${mk:-}" ] && continue
  case "$mk" in '#'*) continue ;; esac
  [ -z "${mc:-}" ] || [ -z "${wk:-}" ] || [ -z "${pt:-}" ] && { echo "SKIP (vektor tidak lengkap): $mk"; continue; }
  j="$("$JAVA_BIN/java" -cp "$DIR/tools/classes" CryptoOracle "$mk" "$mc" "$wk" "$pt" | tr -d '\n')"
  p="$(php "$DIR/tools/oracle.php" "$mk" "$mc" "$wk" "$pt" | tr -d '\n')"

  # bandingkan dk | ciphertext | base64_plain (field base64_default di-trim)
  jk="$(echo "$j" | cut -d'|' -f1)"; jc="$(echo "$j" | cut -d'|' -f2)"; jb="$(echo "$j" | cut -d'|' -f4)"
  pk="$(echo "$p" | cut -d'|' -f1)"; pc="$(echo "$p" | cut -d'|' -f2)"; pb="$(echo "$p" | cut -d'|' -f4)"

  if [ "$jk" = "$pk" ] && [ "$jc" = "$pc" ] && [ "$jb" = "$pb" ]; then
    echo "OK  dk=${jk:0:16}... ct=${jc:0:16}..."
  else
    echo "FAIL"
    echo "  java: dk=$jk ct=$jc b64=$jb"
    echo "  php : dk=$pk ct=$pc b64=$pb"
    fail=1
  fi
done < "$DIR/tests/Fixtures/parity_vectors.txt"

exit "$fail"

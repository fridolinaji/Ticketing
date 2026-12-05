#!/bin/bash
# ⭐⭐⭐ Auto-run probe SELF-PROVISIONING (Sesi C Tahap 2F, 5 Des 2026)
#
# TUJUAN
# ------
# Menjawab "apakah kita bisa create sendiri?" dengan hasil nyata di tablet:
#   sesi-1 ambil kunci kartu (blok 4, read-only)
#     -> forge payload sendiri (MDD_WK = kunci kartu)
#     -> sesi-2 pakai payload buatan kita
#     -> ukur: mddTicketingValidateKeyJNI jadi true atau tidak
#
# CARA PAKAI
# ----------
#   1. Letakkan kartu di reader DECARD (tablet sudah tersambung via ADB).
#   2. Jalankan:  ./run-self-provision-probe.sh
#   3. Skrip menunggu kartu terdeteksi, lalu memicu probe otomatis.
#
# ⚠️ 100% READ-ONLY terhadap kartu (nol write blok 12/13/14/trailer).
# ⚠️ Tidak ada fabrikasi key: MDD_WK dibaca dari kartu itu sendiri.
#
# CATATAN ADB
# -----------
# ⚠️ Hanya pakai adb.exe Windows. ADB Linux v36 & ADB Windows v41 berebut
#    port 5037 => kalau keduanya hidup, session Putus.

ADB='/mnt/c/bstools/platform-tools/adb.exe'
ACTION='id.mdd.ticketing.cardreadervendor.SELF_PROVISION_PROBE'
MAX_WAIT="${1:-180}"
INTERVAL=6

echo "=== 1. cek koneksi tablet ==="
# ⚠️ adb.exe Windows emits CRLF -> strip \r sebelum grep.
if ! timeout 30 "$ADB" devices | tr -d '\r' | grep -q 'device'; then
  echo "  ERROR: tablet tidak tersambung. Jalankan device-apps/tools/reconnect-adb-tcp.sh dulu." >&2
  exit 1
fi
timeout 30 "$ADB" devices | tr -d '\r' | tail -3 | sed 's/^/  /'

echo ""
echo "=== 2. bersihkan log lama ==="
"$ADB" logcat -c 2>/dev/null

echo ""
echo "=== 3. tunggu kartu di reader (maks ${MAX_WAIT}s) ==="
echo "  -> letakkan kartu ECOPARK di reader DECARD sekarang"
WAITED=0
CARD_FOUND=0
while [ "$WAITED" -lt "$MAX_WAIT" ]; do
  # Status 0000 = UID terbaca. 1003 = belum ada kartu.
  "$ADB" logcat -d -v brief 2>/dev/null | tr -d '\r' | grep -q 'readCard: uid=' && { CARD_FOUND=1; break; }
  # Pancing card reader supaya app mem-poll
  "$ADB" shell am broadcast -a id.mdd.ticketing.cardreadervendor.PROBE >/dev/null 2>&1
  sleep "$INTERVAL"
  WAITED=$((WAITED + INTERVAL))
  printf "  ... %ss/%ss\n" "$WAITED" "$MAX_WAIT"
done

if [ "$CARD_FOUND" -eq 0 ]; then
  echo "  (belum ada kartu — memicu probe tetap, hasilnya akan menyebut status reader)"
fi

echo ""
echo "=== 4. trigger probe self-provisioning ==="
"$ADB" shell am broadcast -a "$ACTION" 2>&1 | tail -2

echo ""
echo "=== 5. kumpulkan hasil (60s) ==="
sleep 60
"$ADB" logcat -d -v brief 2>/dev/null | tr -d '\r' \
  | grep -iE 'VendorSelfProvision|VendorCardSession|MddNativeEngine|FATAL|SIGABRT' \
  | tail -60

echo ""
echo "=== 6. ringkasan ==="
"$ADB" logcat -d -v brief 2>/dev/null | tr -d '\r' \
  | grep -iE 'VendorSelfProvision' \
  | grep -iE 'VALIDASI LOLOS|validasi tetap ditolak|kunci kartu|payload forged|sesi-2|sesi-1' \
  | sed 's/^/  /'

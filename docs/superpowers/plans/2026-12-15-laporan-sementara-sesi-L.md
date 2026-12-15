# Laporan Status Sementara — Sesi L (15 Des 2026)

> Status: **SEMPURNA** — target utama **TERCAPAI**, alur kartu stock **TERBLOKIR** oleh bukti faktual.
> Semua angka di bawah = hasil eksekusi nyata (bukan estimasi).

---

## 1. Ringkasan Eksekutif

| Target | Status | Bukti |
|:--|:--|:--|
| Kartu venue `54082C39` aktif + dipakai di LOKET | ✅ **SELESAI** | persona native `0x9000`, registrasi DB `cards.id=12`, top-up ×2 sukses, saldo fisik == server `100000 == 100000` |
| Classifier stock vs venue | ✅ **DIPERBAIKI** | `keyValidated` dibuang, ganti fingerprint kunci kerja native. 17 kasus tes baru |
| Alur **stock** (provisioning → persona → register → top-up) | ⛔ **TERBLOKIR** | Auth Key B gagal untuk **semua** material yang ada. Penyebab terisolasi (lihat §4) |
| Mode STOK batch di tablet | ⏸ **TERTUNDA** | Bergantung pada breakthrough provisioning stock |

**Kesimpulan satu kalimat:** kartu **venue** sudah 100% jalan end-to-end di LOKET; kartu **stock** tidak bisa ditulis karena kunci sektornya **tidak ada di lokal** — ini terbukti, bukan dugaan.

---

## 2. Yang SUDAH SELESAI (terbukti)

### 2.1 Target `54082C39` — siklus penuh di LOKET
```
Persona native (POST_PERSONO_PROBE)  → mddTicketingSetPerso OK
  reg_db   = 1797235178000000
  type     = 0003
  expiry   = 2027-12-14 14:59:38
Registrasi via UI LOKET               → cards.id=12, status=active, saldo awal 0
Top-up #1 (Rp50.000)                 → intent approved → 200 OK → confirmed
  saldo fisik B12 = 50000  == server balance_cached = 50000   (selisih 0)
  MAC 223DA635 valid (CRC-32 LE), ATC 11 → 12
Top-up #2                            → saldo fisik = server = 100000
Diff 64 blok                          → hanya B06 & B08 berubah saat persona; B12/B13 + 16 trailer utuh
```
Artefak: `vendor/mdd/dumps/post-persona-54082C39.txt`, `post-topup-54082C39.txt`, `post-topup2-54082C39.txt`.

### 2.2 Perbaikan classifier (bug produksi)
**Bug:** `mddTicketingValidateKeyJNI -> false` dipakai sebagai penanda "stock".
**Bukti falsehood:** kartu **venue** `CB77F59F` yang top-up **berhasil** juga melaporkan `keyValidated = false`.
**Perbaikan:** diskriminator final = fingerprint kunci kerja native (16 byte):
| kartu | fingerprint | makna |
|:--|:--|:--|
| stock `CBD9049F` | `374708` | kunci kerja 16-nol → BELUM provisioned |
| venue `54082C39` | `7FD365` | sudah punya kunci kerja |
| master `CB77F59F` | `CD5ADB` | master/reference |

Berkas: `device-apps/shared/.../CardProvisioningDetector.kt` (233 baris), tes `CardProvisioningDetectorTest.kt` (201 baris, 17 kasus). `inventory_cards.py` juga tidak lagi bergantung pada `key_validated`.

### 2.3 Quality gate
```
shared             178 tes  0 fail  0 err  0 skip
loket               57 tes  0 fail  0 err  0 skip
card-reader-vendor 116 tes  0 fail  0 err  0 skip
TOTAL              351 tes  0 fail  0 err  0 skip
```

---

## 3. Blocker: provisioning kartu stock — BUKTI LENGKAP

### 3.1 Gejala
```
Kartu stock CBD9049F (trailer S1 = 000000000000 70FF 0800 ...)
  auth Key A (FF×6)  → OK  di 16/16 sektor
  write B04 dengan Key A → ditolak (FFFF / sw=6300)
  read-back              → IDENTIK (kartu utuh, tidak rusak)
```
Dump 64 blok **stock** vs **venue** menunjukkan trailer **identik**:
```
stock S1 B07 = 00000000000070FF0800000000000000
venue S1 B07 = 00000000000070FF0800000000000000
```
Access byte `0x70` (C1C2C3=011) ⇒ **write hanya boleh dengan Key B**. Key A `FF×6` memang **cuma bisa baca** — perilaku kartu, bukan bug.

### 3.2 Probe penentu (live, tablet, 15 Des)
`StockKeyProbe` — 16 sektor, tiap kandidat didahului **power-cycle** (reset counter auth MIFARE):
```
S00..S15  KeyA(FF)                 auth = OK
S00..S15  KeyB(FF)                 auth = gagal
S00..S15  KeyB(turunan venue)       auth = gagal
```
⇒ Key B kartu stock **bukan** `FF×6` dan **bukan** turunan triple venue.

### 3.3 Dua koreksi penting atas sweep PC lama
1. **Sweep "0 hit" tidak valid.** MIFARE Classic mengunci counter auth sektor setelah 3× gagal; sweep Sesi I melakukan 15.360 percobaan tanpa power-cycle ⇒ semua hasil setelah 3 pertama otomatis gagal. Kesimpulan "tidak ada kunci yang cocok" **tidak bisa diambil** dari data itu.
2. **Material sweep = placeholder.** `wk_workkey.txt` = `ABCDEF0123456789ABCDEF0123456789`; `mck.bin` = `"GUEST"` + 11×`00`. Keduanya bukan kunci asli.

### 3.4 `WORK.KEY` vendor — sudah di-decrypt, ternyata juga placeholder
Format `en_work_key.nonce.digest` = AES-256-GCM, kunci = `SHA3_512(WK_KEY_SERVICE)[:32]`
(`WK_KEY_SERVICE` = hex ASCII `thwMys3k6w9z$C&f`, hardcoded di `_SecurityLib.py`).
```
decrypt OK → 16 byte → hex = ABCDEF0123456789ABCDEF0123456789   ← PLACEHOLDER
```
SOURCE (`_SecurityLib.py`):
- `WK_KEY` = working key (dari `WORK.KEY`)
- `MK_KEY` = `master_key` dari **server MDD** (`load_key()` → `get_mk_mc_key_service()`)
- `MC_KEY` = `mac_key` dari **server MDD**
- `RNDM_KEY` = `random_key` dari server MDD

### 3.5 Akar blocker (terisolasi)
`generate_sam_key(sector, uid)` butuh `MK_KEY + MC_KEY + WK_KEY`.
- `WK_KEY` (venue) ✅ ada → `venue.triple` (MDD_MK/MDD_MC/MDD_WK)
- `WK_KEY` (master) ❌ **tidak ada** — file vendor berisi placeholder
- `MK_KEY`/`MC_KEY` **master** ❌ tidak ada — hanya ada di server MDD

**Kesimpulan:** materi untuk derive Key B kartu stock **tidak pernah ada di repo ini**. Yang ada hanya materi **venue** (yang sudah dipakai untuk kartu venue). Kartu stock **dit personalization dengan material master MDD** yang tidak kita miliki.

Kartu stock yang kita punya setiap satu punya **Key A = `FF×6`** (factory) ⇒ kartu stock **belum pernah di-PERSO sama sekali**, konsisten dengan `B04 = 16-nol` dan `B06/B08` factory marker.

---

## 4. Opsi Depan (belum dieksekusi — menunggu keputusan)

| Opsi | Deskripsi | Risiko | Butuh |
|:--|:--|:--|:--|
| **A. Minta vendor** | Minta `master_key`/`mac_key`/`working key` asli (batch/kartu stock) | Kontrak vendor sudah berakhir | Koordinasi klien |
| **B. Master card** | Kartu master `CB77F59F` (read-only) + tool "Duplicate WORKING CARD" vendor | Butuh file/izin; `WORK.KEY` vendor placeholder | File master asli |
| **C. Server MDD** | `get_mk_mc_key_service()` dari server MDD | Crypto service `127.0.0.1:18902` mati (`000`) | Service hidup + kredensial |
| **D. Accept vendor-card only** | Venue card jalan; stock tetap butuh vendor | Skala inventory | Keputusan bisnis |

**Rekomendasi: A (minta vendor) paralel dengan C**, sambil menjaga opsi B. Tanpa salah satu dari tiga, provisioning stock **tidak mungkin** dari sisi software — ini bukan batas skill, tapi batas material kunci.

---

## 5. Status aset & repo

**Commit terakhir:** `aacabe2` — plan alur terpadu stock & venue.
**Belum di-commit (working tree):**
```
 M device-apps/loket/src/main/AndroidManifest.xml
 M device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt
 M docs/superpowers/plans/2026-12-14-aktivasi-kartu-stock-vendor-tool.md
?? device-apps/shared/.../CardProvisioningDetector.kt        (fix classifier)
?? device-apps/shared/.../CardProvisioningDetectorTest.kt   (17 kasus)
?? device-apps/card-reader-vendor/.../StockKeyProbe.kt       (probe penentu)
?? device-apps/card-reader-vendor/.../StockProvisionProbe.kt
?? device-apps/card-reader-vendor/.../DerivedKeyBProbe.kt
?? device-apps/loket/.../domain/CardExpiryFormatter.kt
?? device-apps/loket/.../domain/CardExpiryFormatterTest.kt
?? device-apps/tools/inventory_cards.py
?? device-apps/tools/run_stock_key_probe.sh
```
**Keamanan:** `vendor/` tetap gitignored; `WORK.KEY`, `venue.triple`, payload mentah, service/device key, kredensial, approval code = `[REDACTED]` di seluruh dokumen.

---

## 6. Env & akses (siap lanjut)

```
Tablet      T2mini, Android 7.1.1 (API 25), serial TN03201E40006, WLAN 192.168.1.22
ADB         Windows ADB v41; 192.168.1.22:5555 hidup  → Micro-USB HARUS dicabut saat reader dipakai
Reader      DECARD VID 9595 PID 40961 (USB-A tablet)
Backend     PHP 8.5 di 0.0.0.0:8137 ; LOKET → http://192.168.1.24:8137/
Build       Gradle 8.13 (/home/hype_amd/gradle-8.13) + JDK 17 (/home/hype_amd/jdk17), --offline
Device key  device_key_version=1 provisioned, fingerprint 6c1b10d76a6d MATCH
Crypto svc  127.0.0.1:18902 = 000 (mati)
```

---

## 7. Langkah berikutnya yang paling bernilai

1. **Cek ke klien:** apakah ada file master key / working key asli dari vendor, atau akses ke server MDD. → membuka Opsi A/B/C.
2. Sementara itu: **rampungkan mode STOK batch** di tablet untuk kartunya yang memang punya kunci (venue/provisioned), supaya pipeline vendor→PC→tablet bisa jalan begitu kunci tersedia.
3. Verifikasi `CardExpiryFormatter` + `LoketViewModel` masih hijau di tablet setelah perubahan terakhir (tes sudah hijau 351/351, tinggal smoke test di device).

---

*Dokumen ini adalah sumber kebenaran sementara. Semua klaim "terbukti" di atas bersumber dari eksekusi nyata pada 15 Des 2026; klaim yang belum diuji ditandai eksplisit.*

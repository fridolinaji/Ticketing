# Plan — Alur Terpadu Kartu Stock & Kartu Venue di LOKET (15 Des 2026)

> **For Hermes:** gunakan skill `subagent-driven-development` (1 subagent per task, 2 tahap review).
> Plan ini butuh **approval eksplisit Aji** sebelum Task 0 dieksekusi.
> **Tidak ada penulisan kartu, tidak ada perubahan DB, tidak ada deploy sebelum Phase 0 hijau.**

**Goal:** Satu alur produksi di LOKET yang **mendeteksi sendiri** apakah kartu yang di-tap sudah ter-provisioning atau belum, lalu **menyelesaikan sendiri** langkah yang kurang — sehingga kartu stock dan kartu venue sama-sama bisa langsung dipakai tanpa operator memilih "tipe kartu" dan tanpa langkah tambahan di kasir.

**Architecture:** Satu pipeline LOKET berbasis **state kartu yang dibaca dari fisiknya** (read-back), bukan dari `card_type` di database. Persona tetap ditulis **dari tablet** (native `mddTicketingSetPerso`, sudah terbukti `0x9000`). Satu-satunya langkah yang mungkin butuh PC adalah **provisioning kunci kerja** — dan itu bersifat **sekali seumur kartu** (saat stok kartu baru masuk), bukan per transaksi. Bila Phase 0 membuktikan provisioning bisa dari tablet, PC tidak dibutuhkan sama sekali.

**Tech Stack:** Kotlin (Android 7.1 / API 25) · DECARD NDK `BasicOper` · native vendor `libmdd-lib.so` · backend PHP 8.5 (Laravel) + PostgreSQL · ADB over TCP `192.168.1.22:5555` · Gradle 8.13.

---

## 💡 Konsep

### ⭐ Jawaban langsung atas pertanyaan Aji

> *"kalau kita pakai opsi 1 itu nambah langkah lagi besok ketika sistem kita production, harus persona dulu di PC kemudian aktivasi di tablet, itu dua kali kerja?"*

**Tidak — dan premis pertanyaannya perlu dikoreksi sedikit.** Yang harus di-PC (bila memang perlu) **bukan persona**. Persona itu **sudah terbukti bisa ditulis dari tablet**:

- PROVEN (14 Des, kartu `54082C39`): `mddTicketingSetPerso` → `err=0x9000` **dari tablet**, read-back `reg_db=1797235178000000`, tipe `0003`, expiry `2027-12-14`. Dump 64 blok: hanya B06+B08 berubah.
- PROVEN (14 Des, kartu `54082C39`): registrasi backend via `LibraryCardService::postPerso` + top-up native ×2 → **saldo fisik == saldo server == 100000**.

Yang **tidak** bisa dilakukan dari tablet (kecuali lewat provisioning kunci kerja) adalah **menulis kunci kerja venue** ke kartu yang belum punya. Dan itu **bukan langkah produksi per transaksi**, melainkan **proses stok**: sekali per kartu fisik, saat kartu baru datang — dijalankan **batch di tablet** (mode STOK), bukan di device terpisah.

### ⭐ Temuan yang mengubah desain (baru, 15 Des)

**Tipe kartu yang sebenarnya ada di dunia bukan "stock" dan "venue", tapi satu tipe saja + satu proses stok:**

| Bukti | Isi | Arti |
|:--|:--|:--|
| Dump venue `pre-54082C39.txt` | B04 = `47554553543137363431313039373800` = ASCII `"GUEST1764110978\0"` | Kartu **venue = kartu stock yang sudah diprovisioning** |
| Dump stock `newcard-CBD9049F-0943.txt` | B04 = `00000000000000000000000000000000` | Kartu **belum ada** provisioning |
| `master_card_key.bin` | `4755455354` + 11 nol = ASCII `"GUEST"` + padding | Pola yang sama → blok 4 = **label/identitas kartu**, bukan kunci venue (konfirmasi final di Task 0.10) |
| `mddTicketingActivate` (native, read-only) | venue → fingerprint `7FD365`; stock → `374708` (= SHA-256 16 byte nol) | Native melaporkan **slot kunci kerja** kartu; venue sudah terisi, stock masih nol |
| Scan 64 blok venue | **Tidak ada** blok berisi material WK venue (`5D171E45…`) | Slot kunci kerja **tidak ada di blok MIFARE yang bisa dibaca** |

**Konsekuensi untuk produksi (bagian terpenting dari plan ini):**

1. **Tidak ada dua alur.** Ada **satu alur** dengan **3 state** yang dideteksi otomatis. Kartu stock dan kartu venue **tidak dibedakan di kasir** — operator tidak pernah memilih tipe.
2. **Setelah diprovisioning, kartu stockvenue menjadi indistinguishable** — fingerprint kunci kerjanya sama persis dengan kartu venue. Tidak ada metadata "stock" yang perlu dibawa selamanya.
3. **Provisioning = proses stok, bukan langkah kasir.** Kasir tetap **1 tap**. Modul PC (bila masih dipakai) dijalankan saat **stok kartu baru masuk**, sekali untuk seluruh batch — bukan per pelanggan.
4. **Tidak ada secret baru.** Kunci kerja venue yang dibutuhkan untuk memprovisioning **sudah ada** di payload raw server yang terpasang di tablet (`files/vendor_dr.hex` → field `MDD_WK`, fingerprint `7FD365`). Planset ini **tidak menambah secret apa pun** ke repo/APK.

### 🔀 State kartu (deteksi read-only, sebelum writes apa pun)

| Native `mddTicketingActivate` fingerprint | Persona read-back | State | Langkah otomatis |
|:--|:--|:--|:--|
| `7FD365` (== MDD_WK payload) | `reg_db≠0`, expiry masih valid, MAC/CRC OK | **SIAP** | Skip provisioning & skip persona → registrasi → top-up |
| `7FD365` | persona kosong / kedaluwarsa / MAC rusak | **PERSONA ULANG** | Re-persona native → registrasi → top-up |
| `374708` (atau ≠ `7FD365`) | persona kosong | **STOCK** | Ditolak di kasir dengan instruksi → **mode STOK** (batch di tablet): tulis working key → re-detect → persona → registrasi → top-up |
| error / tidak terbaca | — | **GAGAL** | Fail-closed, pesan jelas, **tidak ada** write, **tidak ada** row DB |

> Penting: **`card_type` di database TIDAK boleh jadi pembeda stock/venue.** PROVEN: `54082C39` berawal venue tetapi `cards.card_type=3`; kartu stock `CBD9049F` `card_type` native `0001`. Klasifikasi harus dari bukti fisik (fingerprint + read-back persona).

---

## 🌊 Skala & Batch — jawaban atas concern throughput Aji

> *"kartu yang belum diprovisioning itu ada kemungkinan nanti cukup banyak, jadi nantinya akan tetap memakan waktu ketika provisioning dan aktivasi kartu dilakukan di device yang terpisah."*

**Jawaban:** jangan perlakukan provisioning sebagai **langkah kasir per pelanggan**. Perlakukan sebagai **proses stok sekali seumur hidup kartu**. Empat hal yang memaksa ini:

1. **Provisioning = 1× seumur hidup.** Setelah kartu diprovisioning, ia **tidak bisa dibedakan** dari kartu venue → persona, registrasi, top-up, laporan semuanya **jalur identik**. Jadi biaya " provisioning" dibayar **sekali per kartu**, bukan per pelanggan.
2. **Bukti vendor: provisioning itu murah & offline.** `Duplicate WORKING CARD` = tulis **1 blok** (blok 4, 16 byte `wk_key`) dengan **Key A pabrik `FF×6`**, lalu `VALIDATE_WK` baca balik. **Nol HTTP, nol server, nol persona.** Jadi "1 kartu = 1 write + 1 verify", bukan rangkaian panjang.
3. **Biaya sesungguhnya ada di memindahkan kartu + handling, bukan di write.** Mengganti device = antre, pegang, baca ulang UID, cek status. Menyatu device menghapus handlefisik itu.
4. **Persona sudah native & proven dari tablet.** Jadi tidak perlu ada "hari pertama di PC" sama sekali.

### 🎯 Model target: SATU device, DUA mode

| Mode | Kapan | Aksi | Device | Server |
|:--|:--|:--|:--|:--|
| **STOK** (batch) | saat kartu stock **datang** dari vendor | tap kartu → tulis working key → verify baca balik → tandai "siap" | **Tablet** (target) | ❌ offline |
| **KASIR** (produksi) | pelanggan datang | tap → deteksi → *(bila belum siap: arahkan ke meja stok)* → persona native → registrasi → top-up | **Tablet** | ✅ |

**Kunci: provisioning tidak pernah terjadi di depan pelanggan.** Kartu yang belum diprovisioning **ditolak dengan instruksi jelas** ("bawa ke meja stok"), bukan ditulis di depan mata kasir — tulis working key bersifat permanen dan tidak boleh terjadi di kasir.

### 📊 Throughput (per kartu baru)

| Skenario | Handle per kartu |PC/tablet | Perkiraan |
|:--|:--|:--|:--|
| **Sekarang** (2 device: PC provision → tablet aktivasi) | 2× (PC + tablet), dipindah 2× | 2 device | ~2 device-handling + transfer |
| **Target (1 device, mode STOK)** | 1× di tablet, batch, tanpa server | 1 device | ~1×, **dapat paralel 2 reader** |
| **Target (1 device, mode KASIR saja)** | 1× tap | 1 device | ✅ |

### 🧩 Opsi terbaik secara volume (flag ke Aji, bukan keputusan teknis)

**Kartu jadi dari vendor dalam keadaan sudah venue-ready** (sudah membawa working key venue) ⇒ **nol provisioning sama sekali** di sisi kita; semua kartu stock diperlakukan sebagai kartu venue. Ini keputusan **komersial/vendor**, bukan kode — tapi kalau volumenya besar, ini yang paling murah dan paling sedikit ruang untuk salah.

### ⚠️ Yang harus dibuktikan Phase 0 (revisi)

1. **Apakah write blok 4 dengan Key A `FF×6` berhasil pada kartu stock yang benar-benar *fresh*.** Bukti lama `6300` (semua blok) berasal dari kartu canary/stock yang **sudah PERSO** (`078F0F00` di B03) → access bits-nya bisa jadi mengunci write. Kartu fresh dari vendor belum diuji. **Satu percobaan vendor-tool pada 1 kartu fresh = penentu.**
2. **Di mana working key sebenarnya hidup di kartu.** Dump 64 blok = sektor 0–15 saja. B04 kartu venue = ASCII `"GUEST1764110978\0"`, dan `master_card_key.bin` = `"GUEST"`+nol → **blok 4 tampaknya label, bukan key**. Native `mddTicketingActivate` pada kartu venue mengembalikan `MDD_WK` dari payload, pada kartu stock mengembalikan 16 nol ⇒ key kemungkinan hidup di **slot internal kartu / trailer**, bukan di blok yang bisa dibaca. **Dump read-only kartu master `CB77F59F` (blok 4/5/6) wajib** untuk memastikan — tanpa ini, kode provisioning berisiko ditulis di slot yang salah.
3. **Konsekuensi:** kalau ternyata working key ada di trailer (re-keying), provisioning bukan "tulis 1 blok" tapi "tulis turunan Key B ke 16 trailer" — lebih berat, tapi **tetap batch & offline**, dan harus backup 64 blok + verify per kartu.

---

## 🎯 Sebelum vs Sesudah

| Aspek | Sebelum ❌ | Sesudah ✅ |
|:--|:--|:--|
|Pilihan tipe kartu di UI | kasir/developer harus tahu "ini stock atau venue" | **Tidak ada** — state dideteksi dari kartu |
| Persona | dikira harus di-PC | **Dari tablet** (native `SetPerso`, sudah `0x9000`) |
| Kartu stock | gagal `0x5001` → tidak bisa dipakai | Diprovisioning → langsung usable, **1 tap** di kasir |
| Kartu venue | persona lama bisa kedaluwarsa | Re-persona native otomatis, lalu registrasi |
| Jumlah alur produksi | 2 (stock vs venue) | **1** pipeline, 3 state |
| Langkah di kasir | 1, tapi sering gagal tanpa diagnosa | 1, dan **gagal = pesan jelas** + tanpa efek samping |
| Kunci baru di repo | — | **Tidak ada** (semua dari payload raw yang sudah terpasang) |
| PC saat produksi | bukan REQUIRED (tidak ada langganan/izin) | **Tidak wajib** — hanya fallback proses stok |

---

## 🗃️ Database

**Inti: tidak ada perubahan skema yang wajib.** Pipeline ini bekerja dengan schema `cards` yang sekarang.

| Kolom | Perubahan | Alasan |
|:--|:--|:--|
| `cards.card_type` | **TIDAK berubah** | Tetap = tipe persona native (`3`). Tidak dipakai sebagai pembeda stock/venue. |
| `cards.reg_db` | **TIDAK berubah** | Tetap diisi dari read-back native (`mddTicketingGetRegDbJNI`). |
| `cards.card_expirity` | **TIDAK berubah** | Tetap opsional; bila terisi, `TopupService::assertUsable()` aktif. |
| `cards.card_origin` | **OPSIONAL** — nullable `VARCHAR(16)`, nilai `'venue' \| 'stock' \| 'unknown'` | Audit/rekonsiliasi batch provisioning. Diisi dari **bukti fisik di device**, bukan input user. **Bisa dibuang** tanpa merusak flow. |

Contoh `ALTER` (kalau Task 1.4 disetujui):

```sql
ALTER TABLE cards ADD COLUMN card_origin VARCHAR(16) NULL;
-- diisi device saat registrasi; default NULL = tidak diketahui
-- TIDAK ada CHECK constraint → tidak mengunci nilai, aman untuk retry
```

**Larangan:** tanpa column `card_origin`, **jangan** memaksakan `card_type` untukNeeds atau mengubah artinya.

---

## 🖥️ Tampilan

LOKET — layar registrasi (saat ini sudah ada tombol "Daftarkan kartu ini"; yang berubah hanya **pesan state**, bukan layout):

```
┌──────────────────────────────────────────────┐
│  LOKET — KASIR                               │
│  Kunci perangkat: OK      Server: OK          │
├──────────────────────────────────────────────┤
│  Nomor Kartu (tap reader atau ketik)         │
│  ┌────────────────────────────────────────┐   │
│  │ CBD9049F                               │   │
│  └────────────────────────────────────────┘   │
│  Reader: siap — tap kartu                    │
│                                              │
│  ┌────────────────────────────────────────┐   │
│  │  Daftar kartu ini                     │   │
│  └────────────────────────────────────────┘   │
└──────────────────────────────────────────────┘
```

Pesan state (menggantikan pesan error generic):

```
STATE SIAP          →  "Kartu venue — persona valid. Siap didaftarkan."
STATE PERSONA ULANG →  "Persona kartu kedaluwarsa — sedang diperbarui…"
STATE STOCK         →  "Kartu baru (belum diprovisioning) — sedang disiapkan…"
                          (hanya muncul kalau Phase 0 hijau)
STATE GAGAL         →  "Kartu tidak dapat diproses. Nilai: <alasan>.
                          Tidak ada perubahan pada kartu atau database."
```

Konfirmasi eksplisit **hanya** untuk provisioning (tidak untuk persona/registrasi biasa):

```
┌──────────────────────────────────────────────┐
│  ⚠ PROVISIONING KARTU                        │
│                                              │
│  UID   : CBD9049F                            │
│  Nama  : [................]                   │
│                                              │
│  Penulisan kunci kerja bersifat permanen     │
│  dan tidak dapat dibatalkan.                 │
│                                              │
│         [  Batal  ]   [  Lanjutkan  ]        │
└──────────────────────────────────────────────┘
```

> UI **tidak pernah** menampilkan pilihan "stock" / "venue".

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:-----|:----------|
| 1 | `device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/CardProvisioningState.kt` | **BARU** — enum state + detector murni (tanpa native) |
| 2 | `device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/CardProvisioningDetector.kt` | **BARU** — fungsi murni: fingerprint + persona → state + alasan |
| 3 | `device-apps/shared/src/test/java/id/mdd/ticketing/shared/card/CardProvisioningDetectorTest.kt` | **BARU** — TDD: 4 state × kasus batas |
| 4 | `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/MddKeyProvisioner.kt` | **BARU** — provisioning kunci kerja (raw APDU / `dc_pro_commandhex`), gated `MddProvisioningConfig.enabled` |
| 5 | `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/VendorCardSession.kt` | **MODIFIKASI** — expose fingerprint kunci kerja kartu + helper provisioning; **tidak** mengubah jalur top-up yang sudah terbukti |
| 6 | `device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/NativeCardActivator.kt` | **MODIFIKASI** — terima state & jalankan persona hanya bila state = PERSONA ULANG |
| 7 | `device-apps/loket/src/main/java/id/mdd/ticketing/loket/domain/LoketCardCoordinator.kt` | **MODIFIKASI** — `registerCard()`: detect → (provision bila perlu) → persona → register, fail-closed |
| 8 | `device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt` | **MODIFIKASI** — pesan state per tabel state; dialog konfirmasi provisioning |
| 9 | `device-apps/loket/src/main/java/id/mdd/ticketing/loket/data/LoketRepository.kt` | **MODIFIKASI** — kirim `card_origin` hasil deteksi fisik |
| 10 | `device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/PrepaidDtos.kt` | **MODIFIKASI** — field opsional `cardOrigin` di `RegisterCardRequest` |
| 11 | `backend/app/Services/Card/CardRegistrationService.php` | **MODIFIKASI** — persist `card_origin` (bila kolom ada); `assertNotDuplicate` tetap |
| 12 | `backend/database/migrations/2026_12_15_000001_add_card_origin_to_cards.php` | **BARU (OPSIONAL)** — `ALTER TABLE cards ADD COLUMN card_origin VARCHAR(16) NULL` |
| 13 | `backend/tests/Feature/Prepaid/CardRegistrationOriginTest.php` | **BARU** — register dengan `card_origin` tersimpan & tetap unik per `card_uid` |
| 14 | `device-apps/tools/run-stock-provision-verify.sh` | **BARU** — skrip verifikasi end-to-end (dump → provisioning → persona → top-up → banding saldo) |
| 15 | `device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/StockProvisioningViewModel.kt` | **BARU** — mode STOK (batch provisioning, offline) |
| 16 | `device-apps/loket/src/test/java/id/mdd/ticketing/loket/ui/StockProvisioningViewModelTest.kt` | **BARU** — TDD mode STOK |
| 17 | `docs/superpowers/plans/2026-12-15-alur-kartu-stock-dan-venue-terpadu.md` | **BARU** — plan ini |
| 18 | `/mnt/d/Obsidian-Hermes/Projects/Ticketing Wahana/Index.md` + `Discussion-Log.md` | **MODIFIKASI** — entri keputusan + status Phase 0 |

> File #4, #12, #13 **boleh dibuang** bila Phase 0 memberi verdict: provisioning dari tablet GAGAL dan kita memutuskan memakai fallback proses stok di PC. Plan tetap utuh — hanya Task 1.4 + Task 2 provisioning yang di-skip.

---

## 📋 Urutan Eksekusi

> Setiap phase ditutup dengan **verdict** + **keputusan lanjut**. Phase berhenti begitu pertanyaannya terjawab.
> Semua write di Phase 0–2 memakai **kartu sacrificial** (`CBD9049F` atau kartu baru sejenis). **DILARANG** menyentuh `54082C39`, `CB77F59F`, atau GATE deduct.

### 🟥 Phase 0 — FEASIBILITY GATE (field work, kartu sacrificial)

**Tujuan phase:** menjawab 1 pertanyaan — *bisaakah kunci kerja venue ditulis ke kartu stock dari tablet?* Tanpa ini, Task 1–2 hanya jadi tebakan.

**Bukti bawaan (PROVEN, tidak perlu diulang):**
- Auth `Key A` factory `FF×6` **LOLOS di 16/16 sektor** kartu stock (`vendor/mdd/sesi-I-artifacts/matrix_out.txt` baris 12–27).
- Write setelah auth `Key A` → **`sw=6300` di SEMUA blok** (`matrix_out.txt` baris 33–81).
- Turunan `Key B` dari material venue → **0 hit** di 16 sektor (`matrix_out.txt` baris 29–30).
- Trailer (`00000000000070FF0800000000000000`) **identik** di 16 sektor **dan** identik antara kartu stock ↔ venue ⇒ **access bits bukan penyebab**.
- `dc_write_hex` (DECARD NDK) → **`FFFF` di semua kartu**, termasuk venue yang top-up native-nya sukses ⇒ jalur itu salah untuk kartu MDD.
- **Baru (15 Des):** `vendor_dr.hex` (payload raw server) berisi `MDD_WK` dengan fingerprint `7FD365` — **sama persis** dengan fingerprint yang dilaporkan native untuk kartu venue. Ini kandidat material provisioning.

**Prasyarat fisik (Aji):** kartu sacrificial `CBD9049F` (atau kartu stock baru) ada di reader DECARD; reader tersambung USB-A tablet; Micro-USB dicabut.

| Task | Aksi | Perintah | Pass condition |
|:-:|:--|:--|:--|
| 0.1 | Baseline dump 64 blok (read-only) | `python3 device-apps/tools/capture_card_dump.py vendor/mdd/dumps/stock-CBD9049F-pre.txt` | 64 baris `Sxx Bxx` terbaca; simpan sebagai baseline |
| 0.2 | Ambil material kunci dari payload **raw** di tablet (bukan forged!) | `adb -s 192.168.1.22:5555 shell run-as id.mdd.ticketing.loket.debug cat files/vendor_dr.hex` → dekripsi field `MDD_MK`,`MDD_MC`,`MDD_WK` (plaintext sudah ada di repo via `VendorPayloadForge`) | Fingerprint `MDD_WK` == `7FD365` (cocok venue) |
| 0.3 | Turunkan `Key B` **per sektor** dari material **MDD raw** (MK+MC+WK, seed=sektor, LE, XOR 4 byte pertama UID, +`FFFF`) lalu uji auth | probe `MddNativeActivationPort` / skrip PC `vendor/mdd/sesi-I-artifacts/d8_keyb_scan.py` (**dengan material MDD raw, bukan venue.triple**) | **≥1 sektor** auth `9000` |
| 0.4 | Kalau 0.3 **HIT** → uji tulis **no-op** (tulis byte identik) di kartu sacrificial dengan `Key B` turunan itu, lalu bandingkan read-back | probe write ter-guard (hanya sacrificial) | `sw=9000` **dan** read-back identik |
| 0.5 | Kalau 0.4 LOLOS → tulis `MDD_WK` ke **blok tujuan** (blok kandidat: 4 / 5 / 6 / slot internal native), lalu **re-detect** | `mddTicketingActivate` ulang | Fingerprint jadi **`7FD365`** (= venue) |
| 0.6 | Kalau 0.5 LOLOS → `mddTicketingSetPerso` di kartu sacrificial → read-back persona | probe persona (read-back) | `err=0x9000`, `reg_db≠0`, tipe `0003` |
| 0.7 | Kalau 0.3 **MISS** → coba raw APDU `dc_pro_commandhex` mereplikasi urutan vendor: `FF 82 00 00 06 FF×6` → `FF 86 00 00 05 01 00 <blk> 60 00` → `FF D6 00 <blk> 10 <16B>` (tipe `60` **dan** `61`) | probe raw APDU | `sw=9000` di auth+write, **atau** verdict "tidak ada jalur tulis dari tablet" |
| 0.8 | **Fallback** — dump read-only `CB77F59F` (blok 4/5/6) + jalankan tool vendor PC `ActivationMCardApp.exe` → `Load MASTER CARD` → `Duplicate WORKING CARD` pada 1 kartu sacrificial, lalu **dump ulang di tablet** | tool vendor (offline, `C:\Users\Public\MDD\`) + `capture_card_dump.py` | Fingerprint kartu sacrificial jadi `7FD365` setelah diprovisioning PC |
| 0.9 | Tulis **verdict** + bukti ke `vendor/mdd/ACT-READING.md` dan Obsidian | — | Verdict eksplisit tercatat |
| 0.10 | **Dump read-only kartu master `CB77F59F`** (blok 4/5/6 + 16 trailer) untuk memastikan **di mana working key hidup** (blok data vs slot internal vs trailer) | `capture_card_dump.py` (reader di tablet) | Peta slot working key tertulis (menentukan bentuk kode provisioning) |
| 0.11 | **Uji tulis pada kartu STOCK yang benar-benar FRESH** (bukan canary `078F0F00`): vendor-tool `Duplicate WORKING CARD` → 1 kartu fresh, tanpa persona | tool vendor offline | `sw=9000` + `VALIDATE_WK` lolos ⇒ **provisioning = 1 blok** (murah, batch-able) |

**Verdict Phase 0 (satu dari tiga):**

| Verdict | Arti | Impact plan |
|:--|:--|:--|
| **A — Self-provisioning dari tablet LOLOS** (Task 0.3–0.6 hijau) | Tablet bisa menprovisioning kartu stock sendiri | Task 1.4 + 2a **DIBANGUN**; kasir 1 tap; **PC tidak dipakai di produksi sama sekali** |
| **B — Hanya lewat PC** (Task 0.8 hijau, 0.3 miss) | Provisioning butuh PC | Task 1.4 **DI-SKIP**; stok kartu diprovisioning **batch di PC** saat masuk; alur kasir tetap 1 tap karena kartu jadi State SIAP |
| **C — Tidak ada jalur** (0.3 & 0.8 miss) | Kartu stock tidak bisa dipakai di produksi | Kontak vendor/MDD **wajib**; alternatif: produksi memakai **kartu venue** saja (pre-provisioned) — dan plan Task 1–2 fokus ke hardening State PERSONA ULANG |
| **D — 1 blok & fresh OK** (Task 0.11 hijau) | Provisioning murah = tulis 1 blok + verify | **Mode STOK** di tablet: batch, offline, tanpa server → **PC tidak dipakai di produksi sama sekali** |

> **Tidak ada kode produksi yang ditulis sebelum verdict A atau B diketahui.**

---

### 🟨 Phase 1 — Kode: deteksi state + alur terpadu (repo-provable)

> Mulai **hanya kalau** verdict = A (atau B untuk bagian deteksi saja — deteksi tetap berguna di kedua kasus).

#### Task 1.1 — Enum + detector murni (TDD)

- **Create:** `device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/CardProvisioningState.kt`
- **Create:** `device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/CardProvisioningDetector.kt`
- **Test:** `device-apps/shared/src/test/java/id/mdd/ticketing/shared/card/CardProvisioningDetectorTest.kt`

```kotlin
enum class CardProvisioningState { SIAP, PERSONA_ULANG, STOCK, GAGAL }

object CardProvisioningDetector {
    const val FINGERPRINT_WK_VENUE = "7FD365"   // fingerprint MDD_WK venue
    fun detect(
        keyFingerprint: String?,   // null = activate gagal
        persona: PersonaProfile?,  // null = persona tidak terbaca
        nowEpochSec: Long,
    ): Pair<CardProvisioningState, String>  // state + alasan (untuk log/UI)
}
```

Aturan (harus sama persis dengan tabel state di atas):
- `keyFingerprint == null` → `GAGAL` ("kunci kartu tidak terbaca")
- `keyFingerprint != FINGERPRINT_WK_VENUE` → `STOCK`
- fingerprint cocok **dan** `persona == null` → `PERSONA_ULANG`
- fingerprint cocok **dan** persona `regDb.isBlank()` → `PERSONA_ULANG`
- fingerprint cocok **dan** expiry persona < `nowEpochSec` → `PERSONA_ULANG`
- fingerprint cocok **dan** persona valid → `SIAP`

**Step 1 — tulis test gagal** (4 state + 3 kasus batas: fingerprint null, fingerprint asing, expiry tepat di `now`).
**Step 2 — jalankan:** `cd device-apps && /home/hype_amd/gradle-8.13/bin/gradle :shared:test --tests '*CardProvisioningDetectorTest*'` → **FAILED**.
**Step 3 — implementasi minimal.**
**Step 4 — jalankan lagi** → **PASSED**.
**Step 5 — commit:** `git commit -m "feat(card): detector state provisioning (stock vs venue) + test"`.

#### Task 1.2 — Expose fingerprint kunci kerja kartu dari native

- **Modify:** `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/VendorCardSession.kt`
- Tambahkan fungsi yang mengembalikan **fingerprint 6 hex** kunci kerja kartu dari `mddTicketingActivate` (read-only). **Jangan** mencetak kunci mentah; **jangan** menambah logging nilai.
- Test: fingerprint venue == `7FD365`, fingerprint stock == `374708` (fixture, bukan kartu nyata).

#### Task 1.3 — Integrasi coordinator (fail-closed)

- **Modify:** `device-apps/loket/src/main/java/id/mdd/ticketing/loket/domain/LoketCardCoordinator.kt`
- `registerCard()` jadi: `detect` → `STOCK` ⇒ provisioning (kalau verdict A & flag on) → `detect` ulang → `PERSONA_ULANG` ⇒ persona → `SIAP` ⇒ registrasi.
- **Setiap kegagalan** ⇒ `LoketFlow.onError` (bukan crash, bukan exception melintasi JNI).
- Test LOKET: 4 state → 4 ekspektasi (registrasi dipanggil / tidak / pesan error).

#### Task 1.4 — Backend provenance (OPSIONAL)

- **Modify:** `backend/app/Services/Card/CardRegistrationService.php`, `PrepaidDtos.kt`, `LoketRepository.kt`
- **Create (opsional):** `backend/database/migrations/2026_12_15_000001_add_card_origin_to_cards.php`
- Isi `card_origin` **dari device** (hasil deteksi fisik), **bukan** dari input user; nilai di-whitelist `'venue'|'stock'|'unknown'`.
- `assertNotDuplicate` (per `merchant_id` + `card_uid`) **tetap** ⇒ kartu sama tidak bisa didaftarkan dua kali (hard rule anti-reuse).

#### Task 1.5 — Pesan UI per state

- **Modify:** `device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt`
- Pesan sesuai mockup di atas; **tanpa** pilihan tipe kartu.
- Dialog konfirmasi provisioning (hanya state STOCK & flag on).

#### Task 1.6 — Mode STOK (batch provisioning di tablet)

- **Create:** `device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/StockProvisioningViewModel.kt` (+ activity/fragment)
- Layar khusus operator stok: `tap kartu → tulis working key → VALIDATE (baca balik & bandingkan) → tandai "siap" → kartu berikutnya`. **Tanpa server, tanpa persona, tanpa registrasi.**
- **Anti-hilir:** setelah 1 kartu selesai, LOKET **tidak** melakukan persona — hanya status "siap". Persona tetap langkah KASIR saat pelanggan datang.
- Guard: **tidak boleh** dibuka saat mode KASIR aktif; dan menolak kartu yang fingerprint-nya sudah `7FD365` (sudah venue) dengan pesan "kartu ini sudah venue — tidak perlu diprovisioning".
- Test: 3 status (sukses / verify gagal / kartu sudah venue).

**Verdict Phase 1:** `cd device-apps && /home/hype_amd/gradle-8.13/bin/gradle test` **hijau** (baseline: LOKET 114/114, total 658/658) **dan** `cd backend && php artisan test` **hijau** (baseline: 616 passed / 2422 assertions + 6 / 26).

---

### 🟩 Phase 2 — Bukti end-to-end di kartu sacrificial (field work)

> **Tidak boleh** memakai `54082C39` (saldo 100000, cards.id=12) atau `CB77F59F` (cards.id=11, saldo 75000).

| Task | Aksi | Pass condition |
|:-:|:--|:--|
| 2.1 | Dump 64 blok kartu sacrificial **sebelum** | 64 blok tersimpan |
| 2.2 | Jalankan alur LOKET penuh: **Daftarkan kartu ini** | State `STOCK` terdeteksi → provisioning → persona → registrasi sukses |
| 2.3 | Verifikasi DB | Row baru ada, `reg_db` & `card_type` terisi dari read-back, `card_origin='stock'`, `status=active` |
| 2.4 | Top-up 1× Rp50.000 via LOKET | `confirm 200 OK`; **saldo fisik == saldo server** (selisih 0) |
| 2.5 | Scan 2× kartu yang sama | Ditolak (`assertNotDuplicate` / `cards` UNIQUE) — **tidak ada** top-up ganda |
| 2.6 | **Cleanup** | Row kartu sacrificial **dihapus** dari DB; tidak ada data test tersisa di tabel produksi |
| 2.7 | Uji kartu venue **kedaluwarsa** (state PERSONA ULANG) pada kartu **uji terpisah** | Re-persona sukses → registrasi → top-up tetap konsisten |

---

### 🟦 Phase 3 — Dokumentasi, SOP, Obsidian (repo-provable)

| Task | Aksi |
|:-:|:--|
| 3.1 | `README.md` — status operasional: alur terpadu, 3 state, arti provisioning |
| 3.2 | Obsidian `Index.md` — entri sesi baru (Phase 0 verdict + status pipeline) |
| 3.3 | Obsidian `Discussion-Log.md` — keputusan: 1 alur, deteksi fisik, bukan `card_type` |
| 3.4 | **SOP produksi (opsional, kalau verdict B):** "Proses Stok Kartu" — provision batch di PC saat stok masuk, 1 instruksi |
| 3.5 | `vendor/mdd/ACT-READING.md` — update: temuan 15 Des (B04 = identitas, slot kunci kerja internal, `MDD_WK` raw == fingerprint venue) |

---

## 🔒 Aturan yang tidak boleh dilanggar

| # | Aturan |
|:-:|:--|
| 1 | **Provisioning = tulis permanen.** Wajib: dump sebelum write, konfirmasi UI, audit log (UID + timestamp + hasil), target UID tercetak di log, dan **hanya** kartu sacrificial/uji. |
| 2 | **Jangan sentuh** `54082C39`, `CB77F59F`, dan GATE deduct saat Phase 0–2. |
| 3 | **Tidak ada secret baru** di repo/APK. Material kunci hanya dari payload raw server yang sudah terpasang; jangan pernah dicetak ke log/pesan. |
| 4 | **Tidak ada dummy data di DB produksi** — kartu uji dibersihkan di Task 2.6. |
| 5 | **Waktu WIB end-to-end** (epoch expiry absolut, `Asia/Jakarta`). |
| 6 | **Uang = integer minor unit** (tidak ada float untuk saldo/pendapatan). |
| 7 | **Provisioning gagal = fail-closed**: tidak ada write lanjutan, tidak ada request backend, tidak ada row DB. |
| 8 | **Persona dari read-back fisik**, bukan dari nilai yang dikarang app. |
| 9 | Deploy produksi butuh: backup DB (`device-apps/tools/backup_db.sh`) + verifikasi file backup tidak kosong + audit + verifikasi ulang. |

---

## ⚠️ Yang belum terbukti (dibaca sebelum eksekusi)

| # | Klaim | Status |
|:-:|:--|:--|
| 1 | `MDD_WK` raw di `files/vendor_dr.hex` == kunci kerja venue yang dilaporkan native (`7FD365`) | **INFERRED** — Task 0.2 memverifikasi |
| 2 | `Key B` turunan dari material MDD **raw** (bukan `venue.triple`) bisa auth kartu stock | **UNCONFIRMED** — Task 0.3; sweep sebelumnya memakai material venue → 0 hit |
| 3 | Write no-op dengan `Key B` turunan tidak merusak kartu | **UNCONFIRMED** — Task 0.4 |
| 4 | Slot kunci kerja native bisa ditulis via blok MIFARE biasa | **UNCONFIRMED** — Task 0.5/0.7 |
| 5 | `DCARD` `dc_pro_commandhex` aman dipakai di produksi | **UNCONFIRMED** — baru ada di stub, belum ada call site produksi |
| 6 | `venue.triple` (120 B, non-hex) berisi triple venue yang berbeda dari payload raw | **INFERRED** — formatnya belum dipetakan |
| 7 | Write `6300` pada kartu stock gara-gara access bits, **bukan** karena kartu sudah PERSO (`078F0F00`) | **UNCONFIRMED** — Task 0.11 mengujinya pada kartu fresh |
| 8 | Working key hidup di blok 4 (bukan slot internal/trailer) | **UNCONFIRMED** — Task 0.10 memetakan slot key di kartu master |

---

## ❓ Keputusan yang dibutuhkan dari Aji

1. **Verdict A atau B cukup?** Kalau Phase 0 memberi **B** (PC batch),-stock kartu harus diprovisioning di PC **saat stok masuk** — apakah Aji setuju bahwa ini bukan "dua kali kerja" (karena bukan per transaksi)?
2. **Kolom `card_origin` perlu?** (audit/rekonsiliasi batch) — kalau tidak, Task 1.4 di-skip dan plan tetap utuh.
3. **Kartu stock baru masih akan datang dari vendor?** Kalau ternyata produksi hanya memakai kartu venue pre-provisioning, Phase 0 bisa ditunda dan fokus ke hardening State PERSONA ULANG.

---

*Disusun 15 Des 2026 · evidence: dump 64 blok (venue & stock), `matrix_out.txt`, `ACT-READING.md`, log ADB `SetPerso 0x5001`, `BasicOper.java` (API raw), skema `cards` + `CardRegistrationService.php` · **belum ada implementasi; menunggu approval Aji.*

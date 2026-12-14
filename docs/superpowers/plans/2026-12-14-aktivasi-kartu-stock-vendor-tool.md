# Plan — Aktivasi Kartu Stock & Langsung Dipakai di App LOKET (14 Des 2026)

> **For Hermes:** gunakan skill `subagent-driven-development` (1 subagent per task, 2 tahap review).
> Plan ini butuh **approval eksplisit Aji** sebelum Task 0 dieksekusi.

**Goal:** Satu kartu stock (`2BD2FA9E`) — atau kartu pengganti — **terpersona, teraktivasi di LOKET, dan langsung bisa TOP-UP**, dibuktikan dengan **saldo fisik == saldo server**.

**Architecture:** Kita **memakai tool vendor MDD yang utuh** (`ActivationMCardApp.exe` + `PersoMCardApp.exe` + `WORK.KEY`) untuk bagian yang mustahil dari app (persona + inject master key), lalu **memakai jalur app yang sudah terbukti** untuk bagian yang sudah jadi (aktivasi native + top-up native). Tidak ada penulisan kode produksi baru di jalur tulis kartu — hanya probing & verifikasi.

**Tech Stack:** Python 3.8 (decompile PyInstaller) · pyscard 2.3.2 (PCSC di Windows) · ADB over TCP (`192.168.1.22:5555`) · vendor `.so` native di APK LOKET.

---

## 💡 Konsep

Bukti 10 Des: **kartu venue `CB77F59F` sudah bisa diaktivasi + top-up dari UI LOKET** (fisik == server == 75.000). Yang **belum** bisa: mempersona **kartu stock `2BD2FA9E`** — tiap write ditolak `FFFF` (MDD menyembunyikan Key A di trailer, byte 0..5 = `00`×6).

Temuan baru hari ini (14 Des): **tool vendor MDD masih ada utuh di disk** di `C:\Users\Public\MDD\` — `ActivationMCardApp.exe` (89 MB, PyInstaller/PySide2), `PersoMCardApp.exe` (88 MB), `WORK.KEY` (98 B = `MK.MC.WK`), plus QML UI yang **membongkar alur vendor**:

| Tombol vendor | Fungsi native | Kegunaan untuk target |
|:--|:--|:--|
| `Load MASTER CARD` | `loadMaster()` | Ambil master key venue dari kartu venue `CB77F59F` |
| `Duplicate WORKING CARD` | `duplicateWorking()` | Tulis master key venue ke kartu stock ⇒ stock bisa di-auth pakai Key B turunan |
| `INJECT KEY → Master Card` / `→ Working Card` | `injectMaster()` / `injectWorking()` | Jalur resmi "INJECT KEY" yang disebut laporan 10 Des |
| `Aktifasi` / `Fix CRC` / `Read Card` / `Reset Card` | `activationCard()` / `fixCRC()` / … | Aktivasi & perbaikan CRC |
| `Grab Card` / `Post Perso` | `grabCard()` / `postPersoCard()` | PERSO untuk kartu **virgin** |

⚠️ **Yang BELUM pernah dibaca siapa pun: source `ActivationMCardApp.exe`.** Laporan 9–10 Des menyebut tool ini sebagai jalur resmi, tapi kita belum tahu **persis** byte apa yang ditulisnya, kunci apa yang dibutuhkannya, dan apakah butuh server MDD. itulah Task 0.3 — satu-satunya pembacaan source yang mengubah masa depan plan.

---

## 🎯 Sebelum vs Sesudah

| Aspek | Sebelum ❌ | Sesudah ✅ |
|:--|:--|:--|
| Kartu stock `2BD2FA9E` | Semua write `FFFF`; tidak bisa dipersona | Dipersona oleh tool vendor (master key ter-inject) |
| Aktivasi | Tidak ada cara | `SetPerso` + `SetCardType(3)` — **sudah terbukti** di kartu venue |
| Top-up | — | Native top-up via UI LOKET, **fisik == server** |
| Sumber tool vendor | Source decompile hilang (scratch ter-prune) | Dipulihkan ke `vendor/mdd/` (persist, gitignored) |
| Bukti | Tidak ada dump kartu | Dump 64 blok sebelum/sesudah + diff per blok + screenshot UI |

---

## 🗃️ Database

**Tidak ada migrasi DB.** Data yang berubah:

| Tabel | Perubahan | Catatan |
|:--|:--|:--|
| `cards` | INSERT 1 baris untuk kartu stock (`card_uid=2BD2FA9E`, `status=active`, `reg_db` terisi) | Via `POST /api/v1/card/register` (LOKET) — sudah ada |
| `cards` | `balance_cached` terisi setelah top-up | Flow native top-up yang sudah terbukti |

⛔ **Dilarang**_sample data_ di DB produksi. Nol baris dummy.

---

## 🖥️ Tampilan

Tidak ada perubahan UI. Alur yang dipakai **sudah ada** di LOKET:

```
┌─ LOKET — KASIR ───────────────────────────────┐
│ Kunci perangkat: OK                          │
│ Reader: siap — tap kartu                      │
│ Nomor Kartu (tap reader atau ketik)  [2BD2FA9E]│
│ Saldo: 0                                     │
│ [ Top Up ]  [ Potong ]  [ Refund ]            │
└───────────────────────────────────────────────┘
   → tap kartu → "Daftarkan kartu ini"
   → Top Up Rp50.000 → saldo fisik == server
```

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:--|:--|
| 1 | `vendor/mdd/` (baru, **gitignored**) | Paket vendor yang dipulihkan: exe, `WORK.KEY`, `main.env`, source decompile, dump kartu |
| 2 | `vendor/mdd/src/ActivationMCardApp/` (baru) | Source decompile `ActivationMCardApp` — sumber kebenaran alur vendor |
| 3 | `vendor/mdd/src/PersoMCardApp/` (baru) | Source decompile ulang `PersoMCardApp` (yang lama hilang) |
| 4 | `vendor/mdd/tools/dump_card.py` (baru) | Dump 64 blok via pyscard + diff per blok (sebelum/sesudah) |
| 5 | `.gitignore` | Tambah `/vendor/mdd/**` + `*.bin`/`*.key` guard (jangan pernah commit material kunci) |
| 6 | `docs/superpowers/plans/2026-12-14-aktivasi-kartu-stock-vendor-tool.md` | Plan ini (canonical repo) |
| 7 | `D:\Obsidian-Hermes\Projects\Ticketing Wahana\Plan-Aktivasi-Kartu-dan-Pakai-di-LOKET-2026-12-14.md` | **Source of truth** (Obsidian) |
| 8 | `D:\Obsidian-Hermes\Projects\Ticketing Wahana\Index.md` | Entri sesi 14 Des (setelah hasil) |

⛔ **Tidak ada** file produksi (`backend/`, `device-apps/`) yang diubah di plan ini, kecuali Task 5 (fallback Opsi B) yang **wajib** approval terpisah.

---

## 📋 Urutan Eksekusi

### 🟢 FASE 0 — Recovery (tanpa hardware, ~60 mnt) — RISIKO RENDAH

#### Task 0.1 — Pulihkan paket vendor dari Drive ke `vendor/mdd/`
**Files:** `vendor/mdd/` (baru)
1. Download paket `070722-PersoTKL (Pakai ini)` + `Tools master card & wk` dari Drive (`1SeBUKXhnaFOtpZ8uEFvcWF0clIG72sez`).
2. Copy `ActivationMCardApp/` + `PersoMCardApp/` dari `C:\Users\Public\MDD\` (exe + `WORK.KEY` + UI) → `vendor/mdd/`.
3. `chmod 600` semua `*.KEY` / `*.env`.
4. `.gitignore`: tambah `/vendor/mdd/**`.
**Verify:** `ls -la vendor/mdd/*/ | grep -E "exe|WORK.KEY"` → 2 exe + 2 WORK.KEY (98 B).
**Commit:** `chore(vendor): pulihkan paket tool vendor MDD (gitignored)`

#### Task 0.2 — Restore `main.env` + cek requirement per tool
**Files:** `vendor/mdd/*/main.env`
1. Dari paket Drive, ambil `main.env` tiap tool (berisi `MDD_SERVER`, `CARD_READER`).
2. Isi `CARD_READER=D8` (DECARD — nama reader PC: `DC.Ltd Smart Card Reader 0`).
3. Catat `MDD_SERVER` asli (`192.168.17.187:30011` — mati) → dipakai Task 1.
**Verify:** `grep -v PASSWORD vendor/mdd/*/main.env` (jangan print kredensial).

#### Task 0.3 ⭐ — Decompile `ActivationMCardApp.exe` & baca alur "Duplicate WORKING CARD"
**Files:** `vendor/mdd/src/ActivationMCardApp/*.py` (baru), `vendor/mdd/ACT-READING.md`
**STATUS: ✅ SELESAI (14 Des)** — hasil lengkap di `vendor/mdd/ACT-READING.md`.

**Yang dikerjakan (deviasi dari rencana awal, hasil lebih baik):**
1. `pip install pyinstxtractor-ng` (tak perlu tulis extractor sendiri) → `vendor/mdd/py38env` (Py3.8) & `vendor/mdd/py310env` (Py3.10).
2. ⭐ `ActivationMCardApp.exe` = **Python 3.10** ⇒ `uncompyle6` TIDAK bisa (max 3.8).
   Solusi: **build `pycdc` (Decompyle++)** dari source (`zrax/pycdc`) memakai
   `cmake` dari Android SDK (`/home/hype_amd/android-sdk/cmake/3.22.1/bin/cmake`) ⇒ `vendor/mdd/tools/pycdc`.
3. `pyinstxtractor-ng` → 1632 file, **264 modul PYZ** ter-ekstrak.
4. `pycdc` decompile modul: `_D8UIDReader` (396 baris), `_OmniReader` (239), `_SecurityLib` (472), `_CConfig` (44), `_CardReader` (15).
   `_UISignalSlot` **segfault** di pycdc ⇒ dipetakan via `vendor/mdd/tools/extract_signals.py`
   (ekstrak string/const/nama fungsi tanpa decompiler penuh — cukup untuk pembuktian alur).
5. `PersoMCardApp.exe` (Py3.8, 411 modul) juga di-decompile → `vendor/mdd/src/PersoMCardApp/`.
   Body `write_working_card`/`write_master_card` tidak di-decompile pycdc ⇒ diambil dari
   **disassembly `pycdas`** → urutan & blok TERBUKTI dari bytecode.

**⭐ 5 JAWABAN WAJIB (lihat `vendor/mdd/ACT-READING.md` untuk detail):**

| # | Pertanyaan | Jawaban |
|:-:|:--|:--|
| 1 | `loadMaster()` | `read_card()` → `bytes.fromhex` **blok 4, 5, 6** → `wk_key_derived`, `master_key_derived`, `mac_key_derived` |
| 2 | `duplicateWorking()` / `injectWorking()` | `write_working_card(wk_key)` → **write blok 4** (`KEY_A` + `DEFAULT_KEY_A`) → **VALIDATE** baca balik blok 4 |
| 3 | `activationCard()` | `activate_card()` + tulis CSV `activation_<ts>.csv` — **bukan** `mddTicketingActivate` native |
| 4 | `fixCRC()` | `get_crc32_as_str_hex` = `binascii.crc32(data).to_bytes(4,'little')` (⛔ **little-endian**) |
| 5 | ⭐ Perlu server MDD? | **TIDAK** untuk `Load MASTER CARD` → `Duplicate WORKING CARD` → `Fix CRC` → `Read Card` → **100% OFFLINE** |

**Temuan tambahan (penting):**
- ⭐ **`main.env` TIDAK PERNAH ADA** — konfigurasi dibaca dari **environment variable** (`MDD_SERVER`, `CARD_READER`, `LOCK_CARD`, `DEBUG_MODE`, `HOST_PORT`, `SERVER_BINDING`). Tidak perlu recovery file.
- ⭐ **Gap "urutan konkatenasi 3 kunci" TERPECAH** — `generate_sam_key()`:
  `key = bytes.fromhex(MK_KEY + MC_KEY + WK_KEY)` (48 B) → `crc32(key, seed=sector).to_bytes(4,'little')` → XOR 4 byte pertama dengan 4 byte pertama UID → + `FFFF`.
- ⭐ `WK_KEY_SERVICE` **hardcoded** di binary ⇒ `WORK.KEY` bisa didekripsi **offline** ⇒ MK/MC/WK tanpa server.
- ⭐ **Jalur `perso_card` MATI** untuk kartu stock & canary: vendor cek `B03[12:20]=='078F0F00'` → *"Kartu sudah pernah di Perso"*.
  `2BD2FA9E` **dan** `0B55F49F` sama-sama punya marker itu ⇒ **harus `Duplicate WORKING CARD`**.
- ⭐ **Opsi B (`vendor-compat`) TIDAK dibutuhkan** untuk target hari ini — cukup jadi fallback `Post Perso`/`Aktifasi`.

**Verify:** ✅ `vendor/mdd/ACT-READING.md` (10 section, tiap klaim disertai potongan source/disassembly).
**Commit:** `chore(vendor): decompile ActivationMCardApp + catat alur INJECT/DUPLICATE`

#### Task 0.4 — Decompile `PersoMCardApp` + script dump kartu
**Files:** `vendor/mdd/src/PersoMCardApp/*.py`, `vendor/mdd/tools/dump_card.py` (baru)
**STATUS: ✅ SELESAI (14 Des)**

1. ✅ Decompile `PersoMCardApp.exe` (**Python 3.8**, 411 modul) → `vendor/mdd/src/PersoMCardApp/`
   (`_D8UIDReader` 293 baris, `_SecurityLib` 390, `_CConfig` 30, `_CardReader` 15, `_OmniReader` 139, `_UISignalSlot` 245).
2. ✅ `vendor/mdd/tools/dump_card.py` — 1 script, 3 mode:
   - `--out FILE` : dump 64 blok (READ-ONLY, APDU identik vendor: `FF 86 00 00 05 01 00`+blk+`60`+`00`, `FF B0`+blk+`10`)
   - `--diff A B` : diff per blok (menandai UID berbeda)
   - `--classify F`: klasifikasi kartu (trailer/Key A/marker PERSO/area kunci/persona/verdict)
3. ✅ **Regresi terverifikasi** terhadap dump Sesi I (`canary-0B55F49F-sesi-I.txt`):
   klasifikasi mendeteksi marker `078F0F00` ⇒ verdict *"SUDAH PERSO — jalur `perso_card` DITOLAK"*, B04/B05 nol, B06 persona flag `0x01` + CRC valid `7A17AC58`, signature ASCII `MDD TICKETING`.
4. ⚠️ **Bug yang sudah diperbaiki**: (a) `UnicodeEncodeError` cp1252 di Windows Python ⇒ `sys.stdout.reconfigure(encoding='utf-8')` + semua karakter unicode di output diganti ASCII; (b) `p()` tak terima `end=`; (c) `sys.path`/path argumen ke Windows Python harus **path Windows** (`wslpath -w`), bukan path WSL.

**Verify:** ✅ `python dump_card.py --classify <dump>` jalan & verdict benar.
**Commit:** `chore(vendor): script dump+klasifikasi kartu, decompile PersoMCardApp`

#### Task 0.5 — ⭐ Petakan kartu kandidat (pilih target PERSO)
**Files:** `vendor/mdd/dumps/` (baru), `vendor/mdd/CARD-MAP.md` (baru)

**UID kartu yang TERKONFIRMASI ada di catatan Obsidian (3 kartu):**

| UID | Sumber | Status yang diketahui |
|:--|:--|:--|
| `CB77F59F` | kartu venue TKL | ⛔ **JANGAN tulis** — sudah aktif, saldo 75.000, `LOCK_CARD=1`. Hanya boleh **read** (sumber master key) |
| `2BD2FA9E` | kartu stock (Sesi G, 11 Des) | 🔴 PERSO BELUM — blok 4/5/6 NOL, marker trailer `078F0F00`, semua write `FFFF` |
| `54082C39` | kartu uji F8.2b (26 Nov) | ❓ **Belum pernah di-dump 64 blok** — status PERSO tidak diketahui. ⭐ Kandidat virgin |

1. ⛔ **BLOCKER: reader DECARD masih di TABLET** — `pyscard` PC = `READERS: []`.
   Aji harus **colok reader ke PC** (Fase 1). Setelah itu dump jalan.
   ⭐ Tools sudah siap & teruji: `python vendor/mdd/tools/dump_card.py --out ...` (READ-ONLY).
1b. Dump kartu **stock `2BD2FA9E`**, **`54082C39`**, dan **kartu baru dari klien** bila ada (Aji: taruh kartu di reader PC, satu per satu).
2. Catat per kartu: **trailer blok 3 & 7** (byte 0..5 = Key A? byte 6..9 = access bits + GPB), **blok 4/5/6** (master key + persona + CRC), **counter value block**.
3. **Klasifikasikan** tiap kartu: `VIRGIN` (trailer Key A = `FF`×6, akses tulis normal) vs `SUDAH-PERSO` (marker `078F0F00` / `70FF0800` di trailer) vs `SEKOLAH-KUNCI` (Key A = `00`×6).
4. **Putuskan target**:
   - Kalau ada kartu **VIRGIN** ⇒ jalur PERSO vendor (tool `PersoMCardApp` / `postPersoCard`) → **paling bersih**.
   - Kalau semua kartu `SUDAH-PERSO` ⇒ jalur **"Duplicate WORKING CARD"** (master card venue `CB77F59F` → kartu stock) ⇒ butuh Task 0.3 sebagai peta.
5. Tulis verdict + alasannya di `vendor/mdd/CARD-MAP.md`.
**Verify:** `CARD-MAP.md` menyebut **1 kartu target** + 1 kalimat bukti (byte mana yang jadi dasar).

#### Task 0.6 — Gerbang keputusan Fase 1
**STATUS: ✅ SELESAI (14 Des) — KEPUTUSAN: P1a (OFFLINE)**

| Opsi | Status | Alasan |
|:--|:--|:--|
| **P1a — tool OFFLINE** | ⭐ **DIPILIH** | `write_working_card` & `load_master` **nol panggilan HTTP** (verified: `names` tanpa `requests`/`post`). Alur `Load MASTER CARD` → `Duplicate WORKING CARD` → `Fix CRC` → `Read Card` jalan tanpa MDD server |
| P1b — butuh server | ❌ tidak | Opsi B (`vendor-compat`) **tidak dibutuhkan** untuk target hari ini. Tetap jadi fallback kalau `Post Perso`/`Aktifasi` diminta |
| P1c — target kartu virgin | ⏳ pending | Tergantung hasil dump Task 0.5. Tapi ⛔ **`perso_card` MATI** untuk `2BD2FA9E` & `0B55F49F` (marker `078F0F00`) ⇒ hanya `Duplicate WORKING CARD` yang viable |

**⭐ Konsekuensi untuk Fase 1:** jalankan tool vendor **tanpa** `MDD_SERVER` (atau dengan `MDD_SERVER` kosong).
Env var yang perlu: `CARD_READER=D8`, `LOCK_CARD=1`, `DEBUG_MODE=0`, `HOST_PORT=8000`.
`WORK.KEY` **wajib** ada di folder kerja tool (mode 600).

---

### 🟡 FASE 1 — Persiapan eksekusi writer (butuh Aji)

#### Task 1.1 — Pindahkan reader DECARD ke PC
**Butuh Aji:** unplug reader dari tablet → colok ke PC USB.
**Kenapa:** tool vendor = Windows + PCSC; `pyscard` di PC saat ini `READERS: []`.
**Verify:** `python -c "from smartcard.System import readers; print(readers())"` → 1 reader `DC.Ltd Smart Card Reader 0`.
⚠️ **Aturan Emas D2 Mini:** kabel ADB Micro-USB **dicabut** dari PC agar port USB-A host tablet tetap menyalakan reader DECARD (state `mtp,adb` = gadget ⇒ reader mati power `open result = -4`). Akses tablet tetap via **TCP `192.168.1.22:5555`**.

#### Task 1.2 — Backup byte kartu target (WAJIB)
```bash
python vendor/mdd/tools/dump_card.py --out vendor/mdd/dumps/pre-<UID>.txt
```
**Verify:** 64/64 blok terbaca; simpan juga di Obsidian (tanpa secret).

#### Task 1.3 — Smoke test tool vendor (GUI, tanpa kartu dulu)
Jalankan `ActivationMCardApp.exe` → pastikan GUI naik → **tidak** klik tombol tulis dulu.
**Verify:** screenshot GUI; catat versi/label.

---

### 🔵 FASE 2 — Persona/inject kartu target (field work)

#### Task 2.1 — Jalankan alur vendor sesuai verdict Fase 0
- **Verdict "virgin"** → `PersoMCardApp` (atau `ActivationMCardApp` → `Post Perso`): isi `Marketing Name` + `Group Name` ⇒ `Post Perso`.
- **Verdict "stock"** → `ActivationMCardApp`: `Load MASTER CARD` (taruh `CB77F59F`) → `Duplicate WORKING CARD` (taruh `2BD2FA9E`).
- **Jangan** sentuh kartu venue `CB77F59F` selain sebagai "master card" (⚠️ `LOCK_CARD=1` ⇒ tidak bisa dipersona ulang).

#### Task 2.2 — Verifikasi per-byte
```bash
python vendor/mdd/tools/dump_card.py --out vendor/mdd/dumps/post-<UID>.txt
python vendor/mdd/tools/dump_card.py --diff pre-<UID>.txt post-<UID>.txt
```
**Acceptance:** blok yang berubah **persis** yang tertulis di `ACT-READING.md` (Task 0.3) — bukan "随便" berubah. CRC persona valid (BE). Trailer sesuai YANG ADA di vendor (tidak menebak).

#### Task 2.3 — Gerbang keras
- Gagal ⇒ **STOP**, tulis `vendor/mdd/FAILED-<tanggal>.md` berisi: kode error persis, dump sebelum/sesudah, dan **1 hipotesis**. Jangan lanjut ke Fase 3 dengan kartu setengah jadi.
- Berhasil ⇒ lanjut.

---

### 🟢 FASE 3 — Aktivasi + pakai di LOKET (jalur terbukti)

#### Task 3.1 — Reader kembali ke tablet
Aji: unplug reader dari PC → colok ke port USB-A tablet (port dekat tombol power, sesuai manual SUNMI).
**Verify (via TCP):** `adb -s 192.168.1.22:5555 shell "logcat -d | grep -E 'UsbAttach|Added device' | tail -3"` → `Added device UsbDevice[... vid=9595 pid=40961 ... DC.Ltd]`.

#### Task 3.2 — Reverse tunnel server (kalau belum ada)
```bash
adb -s 192.168.1.22:5555 reverse tcp:8137 tcp:8137
adb -s 192.168.1.22:5555 reverse --list     # harus ada tcp:8137
```
**Verify:** dari tablet `curl 127.0.0.1:8137` → 200.

#### Task 3.3 — Aktivasi di UI LOKET (1 klik)
1. Buka LOKET (`id.mdd.ticketing.loket.debug`, versi 0.1.0 — sudah terpasang).
2. Tap kartu target ⇒ UI baca UID + tipe.
3. Klik **"Daftarkan kartu ini"** ⇒ `LoketCardCoordinator.registerCard()` → `detect` → `activate` (native `mddTicketingActivate`) → `POST /api/v1/card/register`.
**Acceptance:** baris DB `cards` untuk UID target, `status=active`, `reg_db` terisi; banner **"Kunci perangkat: OK"**.

#### Task 3.4 — ⭐ Top-up via UI (bukti "langsung dipakai")
1. Tap **Top Up** Rp50.000 ⇒ tulis fisik dulu (native), baru kredit server.
2. Bukti 3 lapis:
   - **Fisik**: dump blok 12/13/14 sebelum & sesudah (counter naik, saldo naik).
   - **Server**: `cards.balance_cached` naik; `card_sessions`/ledger mencatat 1 top-up.
   - **UI**: screenshot LOKET menunjukkan saldo.
**Acceptance:** `saldo_fisik == saldo_server` (selisih 0).

---

### 🔵 FASE 4 — Bukti, laporan, commit
1. `vendor/mdd/REPORT-14Des.md` — ringkas: kartu target, dump sebelum/sesudah, diff, log UI, DB.
2. Obsidian: `Laporan-Status-2026-12-14-Sesi-J-Kartu-Aktivasi.md` + entri `Index.md`.
3. Commit repo (tanpa `vendor/`, tanpa secret).

---

### 🔴 FASE 5 — FALLBACK (hanya kalau Fase 2 mentok — perlu approval terpisah)

| Prioritas | Fallback | Kenapa |
|:-:|:--|:--|
| FB-1 | ⭐ Vendor APK `com.mdd.dolan_tablet` di tablet (pull APK dari tablet) → alur PERSO/aktivasi **milik vendor**, dengan host validation diarahkan ke server kita | Kontrak `/card-validation` server kita **100% cocok** (bukti Sesi F); reader sudah di tablet ⇒ tanpa pindah hardware |
| FB-2 | Opsi B: surface `vendor-compat` di crypto-service (`key-ceremony` + alias `card-validation`) | Design Doc Opsi B sudah ada; kontrak kripto vendor terpretasi penuh (AES-256-GCM, `WK_KEY_SERVICE`) |
| FB-3 | Vendor APK + `adb reverse`/hosts agar base URL vendor → server kita | Kalau base URL bisa Dioverride tanpa root |

⛔ **Gate/Deduct tetap SUSPENDED** ( instruksi Aji 11 Des) — tidak disentuh di plan ini.

---

## 🧪 Definition of Done

- [ ] Kartu target **terpersona** (vendor) — dump 64 blok beda hanya di blok yang SHOULD berubah
- [ ] **Aktivasi** di LOKET sukses ⇒ `cards` punya baris `status=active`, `reg_db` terisi
- [ ] **Top-up** Rp50.000 via UI LOKET ⇒ `saldo_fisik == saldo_server` (selisih 0), screenshot ada
- [ ] Semua dump tersimpan di `vendor/mdd/dumps/` + Obsidian
- [ ] `vendor/mdd/ACT-READING.md` + `CARD-MAP.md` terisi (reusbility untuk kartu berikutnya)
- [ ] Laporan Obsidian + entri `Index.md` ditulis
- [ ] Working tree bersih, **tidak ada** secret di git, **tidak ada** baris dummy di DB produksi
- [ ] Klaim jujur: tiap butir di atas harus punya bukti; yang belum terbukti ditulis "belum terverifikasi"

## 🛡️ Batas Keras (tidak boleh dilanggar)

1. **Backup byte SEBELUM** setiap write ke kartu (Task 1.2).
2. **Write hanya ke kartu target** — kartu venue `CB77F59F` = master card **read-only**.
3. `LOCK_CARD=1` ⇒ kartu yang sudah dipersona **tidak bisa dipersona ulang**.
4. **Jangan** `mddTicketingSetKey` di produksi (bisa JNI abort).
5. **Jangan** forge `MDD_WK`/payload di jalur tulis (⇒ `0x5001`).
6. Secret (`WORK.KEY`, `main.env`, payload hex) **tidak** masuk git, **tidak** dicetak di log/dokumen.
7. MIFARE counter ⇒ **power cycle** tiap ronde uji (3× auth gagal ⇒ kunci terkunci).
8. GATE/deduct **tidak** disentuh.

## 📌 Keputusan yang dibutuhkan dari Aji

1. **Kartu mana** yang jadi target PERSO — `2BD2FA9E` (stock, teruji terblokir) / `54082C39` (belum pernah di-dump) / **kartu baru dari klien** — dan **apakah ada kartu virgin** di tangan Aji.
2. **Izin** memindahkan reader DECARD ke PC (Fase 1) lalu balik ke tablet (Fase 3).
3. **Izin** menjalankan tool vendor MDD (proprietary) di PC.
4. Kalau Fase 0.6 ⇒ **P1b (Opsi B)**: approval terpisah untuk surface `vendor-compat` di crypto-service.

## 📎 Rujukan

- `Laporan-Status-2026-12-11-Sesi-I-Source-Vendor-Terbuka-dan-Kartu-Dibaca-di-PC.md` (recipe decompile, kontrak PERSO 12 write)
- `Laporan-Status-2026-12-11-Sesi-G-Dump-Kartu-Stock-dan-Peta-Blockir-PERSO.md` (dump kartu stock, peta blokir)
- `Laporan-Status-2026-12-09-Sesi-C-Tahap-8-Topup-Native-Produksi.md` (jalur top-up native yang terbukti + "INJECT KEY → Master Card")
- `Panduan-Connect-Hardware.md` §0c–§0e (ADB over TCP, Aturan Emas D2 Mini)
- `Design-Doc-Opsi-B-Vendor-Compat-Surface.md` (kontrak `key-ceremony`/`card-validation` untuk fallback FB-2)

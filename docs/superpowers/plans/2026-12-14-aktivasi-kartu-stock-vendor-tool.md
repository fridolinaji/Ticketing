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

**STATUS: ✅ SELESAI (14 Des) — TARGET FINAL: `54082C39`** (dump fisik + AUTH + WRITE probe)

**UID kartu yang TERKONFIRMASI ada di catatan Obsidian (3 kartu):**

| UID | Sumber | Status **setelah dump 14 Des** |
|:--|:--|:--|
| `CB77F59F` | kartu venue TKL | ⛔ **JANGAN tulis** — sudah aktif, saldo 75.000, `LOCK_CARD=1`. Hanya boleh **read** (sumber master key) |
| `2BD2FA9E` | kartu stock (Sesi G, 11 Des) | 🔴 PERSO BELUM — blok 4/5/6 NOL, marker trailer `078F0F00`, semua write `FFFF` |
| `54082C39` | kartu uji F8.2b (26 Nov) | ✅ **TARGET FINAL** — 64/64 blok terbaca, **SUDAH terpersona untuk venue kita**, **EXPIRED 26 Nov 2026**, Key B venue auth 16/16, write 9000 |

**HASIL (semua terverifikasi dengan output alat, 14 Des):**

| Uji | Alat | Hasil |
|:--|:--|:--|
| Dump 64 blok | `dump_card.py` (pyscard) | ✅ **64/64 valid, 0 invalid** → `vendor/mdd/dumps/pre-54082C39.txt` |
| Klasifikasi | analisis blok | **SUDAH-PERSO untuk venue kita** — B01 `MDD TICKETING`, B04 ASCII `GUEST1764110978`, B06 `regDb=1764110978000000` |
| AUTH Key B venue | `auth_probe.py` (LOAD KEY + AUTH) | ✅ **16/16 sektor LOLOS** (canary `0B55F49F` = 0/16) |
| WRITE | `write_probe.py` (no-op, byte identik) | ✅ **SW=9000 + readback IDENTIK** di B04/B05/B06/B08; dump sesudah **64/64 identik** |

**⛔ KOREKSI PLAN (temuan faktual menggantikan asumsi awal):**
1. ~~Kandidat virgin~~ → **`54082C39` BUKAN virgin**: sudah terpersona, `regDb` = sesi **25 Nov 2025**, expiry **26 Nov 2026** (sudah lewat).
2. ~~Jalur "Duplicate WORKING CARD"~~ → **TIDAK PERLU**. Kartu target sudah punya hierarki kunci venue (Key B auth 16/16) + MAC value block format venue (LE). Yang dibutuhkan = **re-persona** (expiry baru + `regDb` baru) — persis seperti yang sukses di `CB77F59F` (9 Des).
3. ~~CRC persona B06 = crc32 BE~~ → ⛔ **TERBUKTI SALAH** (lihat Task 0.7). B06 venue = **MAC keyed**, bukan CRC-32 polos. Hanya kartu canary yang CRC polos.
4. **Target `54082C39` = kartu kohort yang sama dengan `CB77F59F`** (issued Nov 2025, expiry Nov 2026) ⇒ jalur native yang sudah terbukti **berlaku** untuknya.

**Verify:** `vendor/mdd/CARD-MAP.md` menyebut 1 kartu target + bukti byte (lihat file tersebut).

#### Task 0.6 — Gerbang keputusan Fase 1
**STATUS: ✅ SELESAI (14 Des) — KEPUTUSAN: P1a (OFFLINE)**

| Opsi | Status | Alasan |
|:--|:--|:--|
| **P1a — tool OFFLINE** | ⭐ **DIPILIH** | `write_working_card` & `load_master` **nol panggilan HTTP** (verified: `names` tanpa `requests`/`post`). Alur `Load MASTER CARD` → `Duplicate WORKING CARD` → `Fix CRC` → `Read Card` jalan tanpa MDD server |
| P1b — butuh server | ❌ tidak | Opsi B (`vendor-compat`) **tidak dibutuhkan** untuk target hari ini. Tetap jadi fallback kalau `Post Perso`/`Aktifasi` diminta |
| P1c — target kartu virgin | ❌ **BATAL** | Dump 14 Des membuktikan `54082C39` **sudah terpersona** (bukan virgin) ⇒ jalur PERSO vendor **tidak dipakai** |

**⭐ Konsekuensi untuk Fase 1 (REVISI 14 Des):** jalur **tool vendor offline** (`Duplicate WORKING CARD`) **TIDAK dipakai** —
kartu target sudah membawa hierarki kunci venue, jadi yang kurang cuma **re-persona** (expiry + `regDb` baru).
Re-persona harus lewat **native vendor** (`mddTicketingSetPerso`) ⇒ **harus di tablet** (pustaka native ARM hanya ada di tablet).
Konsekuensi: reader **tidak perlu**vpindah ke PC untuk write; cukup PC untuk dump/verifikasi byte.

**Env var tool vendor (TAK perlu dijalankan)**: `CARD_READER=D8`, `LOCK_CARD=1`, `DEBUG_MODE=0`, `HOST_PORT=8000`.

#### Task 0.7 — ⭐ Koreksi skema CRC/MAC blok persona (14 Des)
**Files:** `vendor/mdd/ACT-READING.md` (catatan), `vendor/mdd/CARD-MAP.md`

**Temuan (bukti komputasi, 3 sampel):**

| Blok | Canari `0B55F49F` | Target `54082C39` | Venue `CB77F59F` |
|:--|:--|:--|:--|
| B06 (persona) | ✅ `crc32(B06[0:12], seed=0)` **BE** | ❌ **tidak cocok** CRC-32 polos (seed 0..65535, 4 cakupan data) | ❌ sama |
| B08/B09 (expiry) | ✅ `crc32(B[0:12], seed=0)` **LE** | ✅ **LE-MATCH** | ✅ **LE-MATCH** |
| B12/B13 (value block) | ✅ **LE-MATCH** | ✅ **LE-MATCH** (venue format) | ✅ **LE-MATCH** |

⇒ **B06 = MAC keyed venue** (butuh `MDD_MC`/kunci master) — **tidak bisa direplikasi di PC** tanpa material venue.
⇒ **Konsekuensi:** write persona **wajib native** (tablet). PC hanya untuk **dump + diff + verifikasi**.
⛔ Klaim lama "CRC B06 = crc32 BE" diARKAN **SALAH** dan dikoreksi di sini.

---

### 🟡 FASE 1 — Pemetaan kartu target di PC (SELESAI 14 Des)

#### Task 1.1 — Pindahkan reader DECARD ke PC — **✅ SELESAI**
Aji: unplug reader dari tablet → colok ke PC USB.
**Verify:** `pyscard` → 1 reader `DC.Ltd Smart Card Reader 0`.
⚠️ **Aturan Emas D2 Mini:** kabel ADB Micro-USB **dicabut** dari PC agar port USB-A host tablet tetap menyalakan reader DECARD. Akses tablet tetap via **TCP `192.168.1.22:5555`**.

#### Task 1.2 — Backup byte kartu target (WAJIB) — **✅ SELESAI**
```bash
python vendor/mdd/tools/dump_card.py --out vendor/mdd/dumps/pre-54082C39.txt
```
**Verify:** ✅ **64/64 blok valid, 0 invalid**. Disimpan gitignored + Obsidian (tanpa secret).

#### Task 1.3 — Uji AUTH + WRITE di PC — **✅ SELESAI**
```bash
python vendor/mdd/tools/auth_probe.py  --uid 54082C39   # LOAD KEY + AUTH, read-only
python vendor/mdd/tools/write_probe.py --uid 54082C39   # no-op write, byte identik
```
**Verify:** AUTH **16/16 sektor** (canary 0/16); WRITE **9000 + readback IDENTIK**; dump sesudah **64/64 identik** ⇒ kartu utuh, tidak ada efek samping.

#### Task 1.4 — Smoke test tool vendor — **⏭️ DILEWATI (tidak perlu)**
Verdict Task 0.6 P1c sudah BATAL ⇒ tool vendor offline tidak dijalankan. Bukti: kartu target sudah punya hierarki kunci venue.

---

### 🔵 FASE 2 — Re-persona kartu target (field work, di TABLET)

> **⭐ Jalur ini PERSIS sama dengan yang sukses untuk `CB77F59F` pada 9 Des 2026**
> (`VendorPostPersoProbe` → native `mddTicketingSetPerso` → `mddTicketingSetCardType(3)`).
> Perbedaan: `CB77F59F` butuh re-persona karena **expiry**; `54082C39` butuh sama (**expiry 26 Nov 2026 sudah lewat**).

#### Task 2.1 — Reader kembali ke tablet (**butuh Aji**)
Aji: unplug reader dari PC → colok ke port USB-A tablet (port dekat tombol power, sesuai manual SUNMI).
**Verify (via TCP):** `adb -s 192.168.1.22:5555 shell "logcat -d | grep -E 'UsbAttach|Added device' | tail -3"` → `Added device UsbDevice[... vid=9595 pid=40961 ... DC.Ltd]`.

#### Task 2.2 — Prasyarat tablet (SUDAH SIAP, verifikasi ulang saat eksekusi)
| Prasyarat | Status 14 Des | Cara verifikasi ulang |
|:--|:--|:--|
| ADB over TCP | ✅ `192.168.1.22:5555` `device` | `adb devices -l` |
| Backend hidup | ✅ PHP 8.5 di `0.0.0.0:8137` | `ss -ltnp \| grep 8137` |
| **base_url LOKET** | ✅ **DIPERBAIKI**: `192.168.1.43` → **`192.168.1.24`** (IP lama mati ⇒ HTTP 000) | `run-as ... cat files/datastore/ticketing_device_config.preferences_pb` |
| Tablet → backend | ✅ HTTP **405** (route ada, butuh POST) | `adb shell 'curl -o /dev/null -w "%{http_code}" http://192.168.1.24:8137/api/v1/card/register'` |
| Parity kunci device | ✅ **MATCH** (`sha256_12=6c1b10d76a6d` device == server) | `DeviceKeyService::keyFor()` vs `shared_key_hex` tablet |
| Payload venue | ✅ `files/vendor_dr.hex` (945 B) + `master_card_key.bin` (16 B) | `run-as ... ls files/` |
| Probe re-persona | ✅ `POST_PERSONO_PROBE` terdaftar di APK 0.1.0 | `dumpsys package ... \| grep POST_PERSONO` |

> ℹ️ **`adb reverse` TIDAK diperlukan** — base_url LOKET memakai IP LAN PC (`192.168.1.24`), bukan `127.0.0.1`.

#### Task 2.3 — ⭐ Re-persona native (WRITE ke kartu target)
```bash
# stop LOKET dulu (engine native mengunci reader)
adb -s 192.168.1.22:5555 shell am force-stop id.mdd.ticketing.loket.debug
# capture log
adb -s 192.168.1.22:5555 logcat -s VendorPostPerso:V VendorSession:V MddNativeEngine:V
# jalankan probe (delta default 31536000 dtk = 365 hari)
adb -s 192.168.1.22:5555 shell am broadcast \
  -a id.mdd.ticketing.cardreadervendor.POST_PERSONO_PROBE \
  -n id.mdd.ticketing.loket.debug/id.mdd.ticketing.cardreadervendor.VendorPostPersoProbe\$ProbeReceiver
```
**Acceptance (WAJIB semua):**
1. Log `probe: mddTicketingSetPerso OK` (tanpa `GAGAL err=0x....`).
2. Log `probe: SESUDAH persona: expiry=<epoch>` ⇒ epoch ≈ `cSessionId + 31536000` (**≥ 2027-12**).
3. Log `probe: SESUDAH persona: regDb=<16 digit>` ⇒ **beda** dari `1764110978000000` (issued baru).
4. `mddTicketingSetCardType(3)` ok=true.
5. **Read-back**: log `probe: SESUDAH persona: ... tipe=3`.

#### Task 2.4 — Verifikasi per-byte (dump sesudah + diff)
**Penting:** dump PC hanya bisa kalau reader di PC. Dua opsi:
- **Opsi A (disarankan):** dump dari tablet via probe `CARD_FULL_DUMP` (hex per blok) ⇒ bandingkan dengan baseline PC.
- **Opsi B:** pindah reader balik ke PC ⇒ `dump_card.py --out vendor/mdd/dumps/post-54082C39.txt` ⇒ diff per blok.
```bash
python vendor/mdd/tools/dump_card.py --diff vendor/mdd/dumps/pre-54082C39.txt vendor/mdd/dumps/post-54082C39.txt
```
**Acceptance:** blok berubah **hanya** yang SHOULD berubah:
| Blok | Perubahan yang diharapkan |
|:--|:--|
| B04 | nama persona (tetap `GUEST…` atau versi native) |
| B06 | `regDb` **baru** + typefield + **MAC keyed** baru (⛔ BUKAN CRC polos — lihat Task 0.7) |
| B08/B09 | expiry **baru** (≥ 2027-12), CRC-32 **LE** valid |
| B12/B13 | counter naik (ATC), MAC **LE** valid |
| Trailer | **TIDAK** berubah |

#### Task 2.5 — Gerbang keras
- Gagal ⇒ **STOP**, tulis `vendor/mdd/FAILED-2026-12-14.md`: kode error persis, dump sebelum/sesudah, 1 hipotesis. Jangan lanjut dengan kartu setengah jadi.
- Berhasil ⇒ lanjut Fase 3.

---

### 🟢 FASE 3 — Aktivasi + pakai di LOKET (jalur terbukti)

#### Task 3.1 — Registrasi kartu ke backend (LOKET 1 klik)
1. Buka LOKET (`id.mdd.ticketing.loket.debug`, 0.1.0, terpasang).
2. Tap kartu target ⇒ UI baca UID.
3. Klik **"Daftarkan kartu ini"** ⇒ `LoketCardCoordinator.registerCard()` → `detect` → `activate` → `POST /api/v1/card/register`.
   ⚠️ **Penting:** `NativeCardActivator` **melewati** write karena MAC value block target valid & ATC≠0 ⇒ **re-persona WAJIB sudah done di Task 2.3** ( kalau tidak, expiry masih lama dan top-up ditolak native `0x100f`).
**Acceptance:** baris DB `cards` untuk UID `54082C39`, `status=active`; `reg_db` terisi; banner **"Kunci perangkat: OK"**.
**Verifikasi DB:**
```bash
cd backend && php artisan tinker --execute='
$c = new class extends Illuminate\Database\Eloquent\Model { protected $table="cards"; };
foreach ($c::where("card_uid","54082C39")->get() as $r) {
  echo "id=$r->id uid=$r->card_uid reg_db=$r->reg_db type=$r->card_type exp=$r->card_expirity bal=$r->balance_cached status=$r->status\n";
}'
```

#### Task 3.2 — ⭐ Top-up via UI (bukti "langsung dipakai")
1. Tap **Top Up** ⇒ tulis fisik dulu (native), baru kredit server.
2. Bukti 3 lapis:
   - **Fisik**: dump blok 12/13 sebelum & sesudah (counter naik, saldo naik, MAC LE valid).
   - **Server**: `cards.balance_cached` naik; `card_transactions` + `card_histories` mencatat 1 top-up.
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

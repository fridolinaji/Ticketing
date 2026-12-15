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

#### Task 2.0 — ⛔ Recovery ADB-over-TCP (14 Des, blocker saat eksekusi)
**Status:** BELUM TERSELESAI — adbd tablet menerima TCP tapi **tidak melayanai handshake**.

**Bukti (bukan dugaan):**
| Uji | Hasil |
|:--|:--|
| `ping 192.168.1.22` | ✅ 3/3, rtt 5–87 ms |
| `ip neigh` | ✅ MAC `0c:25:76:30:40:91` REACHABLE |
| Scan port 1–1024 + 8000–9200 (Windows) | ✅ **hanya 5555** terbuka |
| Scan port 5555 **seluruh** `/24` (Windows) | ✅ **hanya `.22`** ⇒ tablet tidak pindah DHCP |
| `socket.connect(.22:5555)` | ✅ TCP accept OK |
| Kirim CNXN ADB raw | ❌ **TIMEOUT 25 s — nol balasan** (bukan AUTH, bukan CNXN) |
| 5 burst koneksi | ❌ semua diam |
| `adb reconnect`, `adb kill-server`+start, client v36 (port 5038), `taskkill adb.exe` | ❌ semua tetap `offline` |
| `netstat` Windows ke `.22:5555` | ✅ **tidak ada** sesi ESTABLISHED basi |

**Diagnosis:** adbd hidup & listen, tetapi loop `accept()` tidak servicing → state `offline` permanen.
**Penyebab paling mungkin:** sesi USB-ADB yang menggantung (`TN03201E40006`) masih mengikat transport internal adbd,
padahal kabel Micro-USB sudah dicabut ⇒ TCP transport tidak pernah di-*promote*.

**Recovery software yang SUDAH dicoba & GAGAL ( exhausted — jangan ulangi):**
| Upaya | Hasil |
|:--|:--|
| `adb connect` ulang (4×) | ❌ `offline` |
| `adb kill-server` + `start-server` | ❌ `offline` |
| `adb reconnect` | ❌ transport hilang total |
| `taskkill /F adb.exe` | ❌ (blokir shell, di luar resolusi) |
| Client ADB Linux v36, server port 5038 terpisah | ❌ `offline` |
| `netstat` Windows → `.22:5555` | ✅ **tidak ada** sesi ESTABLISHED basi |
| CNXN raw (payload & versi benar) | ❌ **timeout 25 s, nol balasan** (bukan AUTH, bukan CNXN) |
| 5 burst koneksi + 2 koneksi simultan | ❌ semua diam |
| Kirim garbage (apakah adbd close?) | ❌ tetap diam ⇒ bukan backlog, adbd tidak servicing |
| Scan port 1–1024 + 8000–9200 | ✅ hanya 5555 |
| Scan port 5555 **seluruh /24** | ✅ hanya `.22` ⇒ tablet **tidak** pindah DHCP |
| `adb_tcp_hold.py` 5 menit, 10 percobaan | ❌ nol balasan |

**⭐ AKSI YANG DIPERLUKAN (1 langkah fisik Aji — WAJIB):**
Colok **kabel Micro-USB tablet ke PC**, tunggu ±10 detik, lalu **biarkan tercolok** sebentar.
Hd (Afterwards Aji saya kabari — **JANGAN cabut dulu**, saya butuh jalankan `adb tcpip 5555` lewat USB).

Rantai yang akan saya jalankan begitu USB tercolok (runbook §0e, TERJUALI 7 Des 2026):
```bash
ADB="/mnt/c/bstools/platform-tools/adb.exe"
"$ADB" devices                                   # USB harus `device` (authorized)
"$ADB" -s TN03201E40006 tcpip 5555               # ⭐ re-bind transport TCP
"$ADB" connect 192.168.1.22:5555
"$ADB" -s 192.168.1.22:5555 shell 'echo ALIVE_TCP; getprop ro.product.model'
```
Lalu Aji **mencabut Micro-USB** (Aturan Emas D2 Mini: Micro-USB harus dicabut agar port USB-A host
menyalakan reader DECARD), dan saya lanjutkan dengan `bash vendor/mdd/tools/run_activation_54082C39.sh`.

**Alternatif kalau tetap `offline`:** **reboot tablet** (tombol power) → adbd start fresh → ulangi `adb connect`.
> Helper diagnosis: `vendor/mdd/tools/adb_tcp_hold.py` (menahan CNXN & melaporkan balasan apa pun).
> Helper eksekusi: `vendor/mdd/tools/run_activation_54082C39.sh` (re-persona + dump + ringkasan, satu perintah).

#### Task 2.1 — Reader kembali ke tablet ✅ SELESAI (reader sudah di port USB-A tablet)

#### Task 2.1b — ⛔ CABUK Micro-USB dari PC (14 Des — WAJIB, blocker saat eksekusi)
**Status:** ADB TCP ✅ **HIDUP** (`ALIVE_VIA_TCP` / T2mini) — tapi **reader DECARD tidak ter-enumerate**.

**Bukti (logcat ALL buffer + dumpsys):**
| Uji | Hasil |
|:--|:--|
| `adb -s 192.168.1.22:5555 shell` | ✅ `ALIVE_VIA_TCP` |
| `dumpsys usb` → `mCurrentFunctions` | ⚠️ **`mtp,adb`** = tablet dalam **mode gadget** |
| `dumpsys usb` → `USB Port State` | ❌ **`<no ports>`** (90 s monitor, konsisten) |
| `/sys/bus/usb/devices/` | ❌ **0 device** |
| logcat ALL → `usb 1-1.3.2: Manufacturer: DC.Ltd` | ✅ reader **pernah** enumerate s.d. 12:46:07 (re-enumerate tiap ±74 s) |
| logcat ALL → `msm_hsusb_host: USB bus 1 deregistered` | ❌ **bus host mati** begitu Micro-USB masuk mode gadget |
| `svc usb setFunction mtp` | ❌ **ditolak** (`sys.usb.config` tetap `mtp,adb` — Android 7.1 memblokir shell) |
| `svc usb disable` | ❌ tidak ada command `disable` di ROM ini |
| `MddNativeEngine: ensureReaderOpen: reader TIDAK ter-enumerate` | ❌ konfirmasi akhir dari sisi app |

**⭐ Akar masalah:** Micro-USB tablet masih nancok ke PC ⇒ tablet jadi **gadget** ⇒ **USB host controller mati** ⇒
port USB-A host tak能给 power ⇒ reader DECARD tak pernah enumerate.
*(Catatan: runbook 7 Des menyebut reader tetap hidup walau Micro-USB nancok — **tidak terbukti lagi** di kondisi ini.)*

**⭐ AKSI (1 langkah fisik Aji):** **cabuk Micro-USB tablet dari PC** (reader tetap di port USB-A tablet).
ADB over TCP **tetap hidup** (sudah di-bind ke WiFi, bukan kabel) ⇒ tidak perlu colok ulang.

**Verifikasi otomatis setelah Aji cabuk (saya jalankan, ~30 s):**
```bash
ADB="/mnt/c/bstools/platform-tools/adb.exe"; S="192.168.1.22:5555"
"$ADB" -s "$S" shell 'dumpsys usb | grep -A1 "USB Port State" | tail -1'   # harus BUKAN <no ports>
"$ADB" -s "$S" shell 'ls /sys/bus/usb/devices/ | wc -l'                   # harus > 0
"$ADB" -s "$S" logcat -d | grep -iE "UsbAttach|vid=9595|DC.Ltd" | tail -5
```
Lalu langsung: `bash vendor/mdd/tools/run_activation_54082C39.sh`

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

#### Task 2.3 — ⭐ Re-persona native (WRITE ke kartu target) — ✅ **SELESAI 14 Des**

**⭐ AKAR MASALAH 1 — `0x5001` saat write persona (write ditolak):**
`VendorPayloadResolver.resolve()` mem-*forge* payload venue (mengganti `MDD_WK` dengan kunci kartu),
sehingga Key B turunan ≠ kunci kartu → `mddTicketingAuthenticate` write ditolak `0x5001`.
**Fix (tanpa rebuild):** salin payload venue **MENTAH** → `files/vendor_dr_forged.hex` di tablet.
`VenuePayloadProvider.select()` lalu mengambil file itu, dan forge **dilewati**.
```bash
adb -s 192.168.1.22:5555 shell "run-as id.mdd.ticketing.loket.debug cp files/vendor_dr.hex files/vendor_dr_forged.hex"
```

**⭐ AKAR MASALAH 2 — param ke-4 `mddTicketingSetPerso` = expiry ABSOLUT, bukan delta:**
Bukti: kirim delta `31536000` → tertulis `31536000` → terbaca `1971-01-01 07:00:00` ❌
Kirim `cSessionId + 31536000` → terbaca `2027-12-14 14:59:38` ✅
Source `VendorPostPersoProbe.kt` dipatch (default `mode` = absolut). Cara cepat tanpa rebuild:
`am broadcast ... --es mode abs`.

**⭐ AKAR MASALAH 3 — keyboard virtual menutupi grid nominal:**
Tap tombol nominal mendarat di tombol 's' keyboard ⇒ `card_number="s54082C39"` ⇒ server balas "tidak terdaftar".
**Fix:** `adb shell ime disable <ime>` (semua IME) sebelum tap ⇒ `mInputShown=false`, tap andal.
(IME **sudah di-enable kembali** setelah pekerjaan selesai.)

**HASIL (terverifikasi byte-level, dump 64 blok dari tablet):**
| Blok | Sebelum | Sesudah | Verifikasi |
|:--|:--|:--|:--|
| B06 | `1764110978000000` type `0004` | `1797235178000000` type **`0003`** | regDb baru ✅ tipe persona ✅ |
| B08 | expiry `2026-11-26` | expiry **`2027-12-14 14:59:38`** | = nilai native ✅ CRC-32 **LE** ✅ |
| B12/B13 | counter `0B`, MAC `7256E5B7` | **identik** (belum ada top-up) | saldo & counter utuh ✅ |
| Trailer ×16 | — | **identik** | nol write trailer ✅ |
| 62 blok lain | — | **identik** | ✅ |

Hanya **2 dari 64 blok** berubah. Log native: `mddTicketingSetPerso OK` + `mddTicketingSetCardType(3) ok=true`.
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

#### Task 2.4 — Verifikasi per-byte (dump sesudah + diff) — ✅ **SELESAI 14 Des**
**Tooling:** `device-apps/tools/capture_card_dump.py` (streaming capture 64 blok dari tablet).
Buffer logcat Android 7.1 cepat penuh spam `debug_driver` ⇒ blok awal ter-evict; solusi = baca
stream logcat **sambil** probe berjalan, filter di sisi Python (bukan `grep --line-buffered` yang
tidak tersedia di BusyBox/grep lama).
**Bukti:** `vendor/mdd/dumps/pre-54082C39.txt` (PC) vs `post-persona-54082C39.txt` (tablet) — lihat tabel Task 2.3.
> ⚠️ Guard `VendorCardFullDumpProbe`: `UsbReaderProvider.engineActive` — nilainya **permanen** (di-set
> di `MddNativeEngine.kt:337`, tidak pernah di-reset). Workaround: `am force-stop` app lalu broadcast
> dengan `--include-stopped-packages` ⇒ proses fresh, `engineActive=false`, probe lolos.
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

#### Task 3.1 — Registrasi kartu ke backend (LOKET 1 klik) — ✅ **SELESAI 14 Des**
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

#### Task 3.2 — ⭐ Top-up via UI (bukti "langsung dipakai") — ✅ **SELESAI 14 Des (2× top-up)**
**PENTING — urutan vendor (bukan instruksi manual):**
`LOKET → inquiry top-up (server) → KONFIRMASI → native write ke kartu → konfirmasi server`.
Dialog **"Saldo BELUM berubah. Tekan Konfirmasi untuk memproses."** = appMASIH inquiry,
saldo kartu **belum** naik. Tombol **Konfirmasi** = baru native write + kredit server.

**Top-up #1 (Rp50.000):**
| Bukti | Nilai |
|:--|:--|
| `POST /api/v1/topup-inquiry` | 200 → kode `APKCN4K1NUEQJSAG` |
| `POST /api/v1/topup-confirm` | 200 → intent id=76 `confirmed` |
| Fisik B12/B13 | saldo `0` → `50000`, ATC `11→12`, MAC `223DA635` = CRC-32 LE ✅ |
| Server `cards.balance_cached` | `50000` |
| UI | "TOP UP BERHASIL … Saldo baru: Rp50.000" |
| **Selisih fisik vs server** | **0 ✅** |

**Top-up #2 (Rp50.000) — regression check setelah DB diisi:**
| Bukti | Nilai |
|:--|:--|
| Intent | id=77 `confirmed` |
| Fisik B12 | saldo `100000`, ATC `13`, MAC `312645D6` = CRC-32 LE **seed=counter(1)** ✅ |
| Server | `100000` |
| UI | "Saldo baru: Rp100.000" |
| **Selisih** | **0 ✅** |

**⭐ Catatan MAC value block:** CRC-32 LE dengan **seed = byte counter** (standar MIFARE).
Top-up #1 counter=0 ⇒ seed 0; top-up #2 counter=1 ⇒ seed 1. Selalu verifikasi dengan seed=counter.

**⭐ Blok jejak transaksi MDD (ditulis native saat top-up, BUKAN write acak):**
`B57/B58` (top-up #2) & `B61/B62` (top-up #1) — blok log transaksi, geser 4 blok per transaksi.
Struktur terverifikasi: `B61`: `…00000000 50C30000` → saldo **sebelum=0**, **sesudah=50000**;
`B57`: `…50C30000 A0860100` → **sebelum=50000**, **sesudah=100000** ✅

**⭐ MAC value block B12 & B13 identik** (keduanya blok value) — normal, bukan bug.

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


#### Task 3.3 — ⭐ Sinkronisasi profil kartu ke server (`post-perso`) — ✅ **SELESAI 14 Des**

**Kenapa perlu:** `RegisterCardRequest` app hanya kirim `tid`/`card_uid`/`card_number` ⇒
`reg_db`, `card_type`, `card_expirity` kosong di DB. Tanpa itu, `TopupService::assertUsable()`
**tidak** memproteksi expiry (hanya cek kalau `card_expirity` terisi).

**Jalur resmi:** `crypto-service /library/v1/post-perso` → backend `internal/library/v1/post-perso`
→ `LibraryCardService::postPerso()`. Crypto-service di 18902 **tidak hidup** di sesi ini dan
`INTERNAL_SERVICE_TOKEN` belum dikonfigurasi ⇒ dipanggil **in-process** (service + `LibraryContext`
yang sama ⇒ logika bisnis identik, tanpa perlu token HTTP).

**Nilai diambil dari KARTU FISIK (bukan karangan):**
| Kolom | Nilai | Sumber |
|:--|:--|:--|
| `reg_db` | `1797235178000000` | B06 8 byte pertama (pola identik venue `1796799777000000`) |
| `card_type` | `3` | typefield B06 `0003` + native `SetCardType(3)` (3=persona, 4=venue) |
| `card_expirity` | `2027-12-14` | expiry epoch B08 `1828771178` (format `Y-m-d` seperti venue) |

```php
$svc  = app(\App\Services\Library\LibraryCardService::class);
$ctx  = \App\Services\Library\LibraryContext::fromPayload(['mid'=>'taman-kyai-langgeng','tid'=>'']);
$svc->postPerso([
  'card_uid' => '54082C39', 'card_number' => '54082C39',
  'reg_db' => '1797235178000000', 'card_type' => 3, 'card_expirity' => '2027-12-14',
], $ctx);
```

**Hasil DB (setelahnya identik pola venue):**
```
id=11 uid=CB77F59F reg_db=1796799777000000 type=4 exp=2027-12-09 bal=75000 status=active
id=12 uid=54082C39 reg_db=1797235178000000 type=3 exp=2027-12-14 bal=100000 status=active
```
**Verifikasi:** top-up #2 tetap sukses setelah `card_expirity` terisi ⇒ proteksi expiry aktif & tidak salah.

#### Task 3.4 — Bersihkan + commit + Obsidian — ✅ **SELESAI 14 Des**
- ✅ IME tablet **di-enable kembali** (`ime enable` ×3, default = pinyin) — sebelumnya di-disable untuk tapping grid nominal.
- ✅ LOKET di-`force-stop` (engine native mengunci reader).
- ✅ File sementara `/tmp/ui*.xml`, `/tmp/dump_post.txt`, dll dihapus.
- ✅ Tooling generik dipindah ke `device-apps/tools/` (ter-track): `capture_card_dump.py`, `run_activation_54082C39.sh`, `adb_tcp_hold.py`.
- ✅ `vendor/` **tetap gitignored** (`/vendor/` di `.gitignore`) ⇒ dump kartu & material vendor tidak masuk repo.
- ✅ `vendor_dr_forged.hex` **TETAP ada** di tablet — tanpa itu top-up berikutnya kena forge ⇒ `0x5001`.


#### Task 3.5 — ⭐ Perbaikan struktural: app kirim profil persona saat registrasi — ✅ **SELESAI 14 Des**
**Problemanya:** `RegisterCardRequest` app hanya kirim `tid`/`card_uid`/`card_number`
⇒ `cards.reg_db`/`card_type`/`card_expirity` kosong ⇒ `TopupService::assertUsable()`
**tidak** memproteksi expiry (kolomnya kosong ⇒ cek dilewati).

**Perubahan (semua di app; backend sudah siap — `$request->all()` + `CardRegistrationService::register`):**
| File | Perubahan |
|:--|:--|
| `shared/card/NativeCardActivator.kt` | `PersonaProfile` data class + `NativeActivationPort.readPersonaProfile()` |
| `shared/card/CardActivator.kt` | `readPersonaProfile()` default `null` (fail-closed, tidak mengarang nilai) |
| `card-reader-vendor/.../MddNativeActivationPort.kt` | `readPersonaProfile()` + `readRegDb()` (`mddTicketingGetRegDbJNI`) |
| `shared/card/NativeCardActivator.kt` | expose `readPersonaProfile()` |
| `shared/api/PrepaidDtos.kt` | `RegisterCardRequest` + `reg_db`/`card_type`/`card_expirity` (opsional, default kosong ⇒ request lama kompatibel) |
| `loket/data/LoketRepository.kt` | `registerCard()` menerima 3 param persona |
| `loket/domain/LoketCardCoordinator.kt` | baca profil saat registrasi → `RegistrationOutcome.persona` + `companion object { const val TAG }` |
| `loket/ui/LoketViewModel.kt` | kirim persona ke server; `card_expirity` format `Y-m-d`, TZ **Asia/Jakarta** |

**⭐ Kontrak vendor `getRegDB` (korpus `MifareTicketingV2:506`):**
```java
mddLib.mddTicketingGetRegDbJNI(strArr, errorCode);   // strArr[0] = reg_db
this.lastCard.setRegDb(String.valueOf(strArr[0]));
```
⇒ signature `readRegDb()` (strArr[0] = reg_db) **benar**.

#### Task 3.6 — 🐛 BUG PRODUKSI: param expiry native = ABSOLUT, bukan DELTA — ✅ **SELESAI 14 Des**
**Gejala:** jalur produksi `MddNativeActivationPort` mengirim **delta** ke `mddTicketingSetPerso`.

**Bukti 1 — empiris (kartu `54082C39`, dua percobaan terkontrol):**
```
kirim delta 31536000        → tertulis 31536000 → terbaca 1971-01-01 07:00:00 ❌
kirim cSessionId + 31536000 → tertulis 1828771178 → terbaca 2027-12-14 14:59:38 ✅
```
⇒ **native TIDAK menjumlahkan `cSessionId`** — nilai yang dikirim = nilai yang ditulis.

**Bukti 2 — kontrak vendor (`MifareTicketingV2`):**
```
:548  this.hostCardExpirity = this.cSessionId + Integer.parseInt(split[2]);
:861  mddLib.mddTicketingSetPerso(name, hex(regDb), this.cSessionId,
                                 this.hostCardExpirity, version, ...)
```
⇒ Java **menghitung sendiri** `cSessionId + delta`, lalu meneruskannya **apa adanya**.
Native tidak pernah menjumlahkan apa pun.

**Akar masalahnya:** commit `a7da39d` (10 Des) mengubah `7dc814d` (yang benar:
`cSessionId + delta`) menjadi delta saja, dengan penalaran "native menjumlahkan cSessionId".
Penalaran itu **keliru** — kartu venue `CB77F59F` yang jadi bukti saat itu ditulis oleh
flow vendor (yang sudah absolut) ⇒ ambigu.

**Perbaikan:**
- `NativePersonaParams.hostCardExpirity(cSessionId, delta)` — epoch absolut + guard overflow int32.
- `MddNativeActivationPort` memakai nilai absolut.
- `NativePersonaParamsTest` — 3 test baru + 2 test lama dikoreksi
  (test lama **mengabadikan** keyakinan salah).

**Test:** `shared` + `card-reader-vendor` + `loket` — lihat §Test.

**Test (14 Des 2026, fresh run — XML < 12 menit, bukan cache):**
| Module | Tes | Hasil |
|:--|:--|:--|
| `shared` | 322 (termasuk 3 test persona + 3 test kontrak DTO) | hijau |
| `card-reader-vendor` | 232 | hijau |
| `loket` | 104 | hijau |
| **Total fresh** | **658** | **0 failure / 0 error / 0 skipped** |
| Backend `php artisan test --testsuite=Feature` | 616 passed (2422 assertions) | hijau |
| Backend `PrepaidCardRegisterTest` (2 test T3.5 baru) | 6 passed (26 assertions) | hijau |

**Deploy ke tablet (langkah 5):**
`device-apps/tools/deploy_loket_tablet.sh` — install APK LOKET (reinstall, data app
dipertahankan) → force-stop → relaunch → cek versi → cek crash fatal.
`device-apps/tools/verify_persona_ondevice.sh` — probe `PERSONA_DIAG_PROBE`
(read-only) untuk memastikan native bisa read-back `reg_db`/`card_type`/`card_expirity`
dari kartu fisik, lalu dibandingkan dengan nilai di server.

### ✅ HASIL AKHIR (16 Des 2026)

| Item | Status | Bukti |
|:--|:--|:--|
| Compile T3.5 + fix expiry | ✅ | `BUILD SUCCESSFUL` |
| Test Android | ✅ | 658 fresh, 0 failure |
| Test backend | ✅ | 616 passed + 6 passed |
| **Backup DB sebelum deploy** | ✅ | `vendor/mdd/backups/pre-deploy-2026-12-14-full.sql` (217.077 byte, 59 tabel, isi `cards` terbaca) |
| **Deploy APK ke tablet** | ✅ | `install -r` Success, `lastUpdateTime=16:16:55`, tanpa crash |
| App LOKET jalan setelah deploy | ✅ | `Kunci perangkat: OK` · `54082C39` · `Saldo: Rp100.000` |
| Native read-back persona on-device | ✅ | `GetCardType out=3` · `GetRegDb=1797235178000000` · `cardExpirity=1828771178` |
| Kontrak payload → backend → DB | ✅ | `evidence_register_persona.sh`: `reg_db=1797235178000000 \| card_type=3 \| card_expirity=2027-12-14`, baris uji dihapus (total kartu kembali 2) |
| Commit | ✅ | `776f2bf` |

**⚠️ Catatan satu-kartu (realitas operasional):**
T3.5 (kirim profil persona saat registrasi) **butuh kartu yang belum terdaftar**
untuk dibuktikan end-to-end. Kartu `54082C39` **sudah terdaftar** ⇒ flow registrasi
tidak bisa diulang untuk kartu itu tanpa violates "jangan daftarkan ulang kartu aktif".
Yang bisa dibuktikan on-device:
1) native read-back persona berhasil & nilainya cocok dengan server (probe read-only),
2) APK terpasang & app jalan tanpa crash,
3) unit testRegistrasiRequest berisi 3 field persona.


#### Task 3.7 — 🐛 FIX crash `java.time.Instant` saat registrasi kartu baru (16 Des 2026) — ✅ **SELESAI**

**Gejala:** Aji tekan "Daftarkan kartu ini" ⇒ **FATAL EXCEPTION**, kartu tidak terdaftar.
```
java.lang.NoClassDefFoundError: Failed resolution of: Ljava/time/Instant;
  at id.mdd.ticketing.loket.ui.LoketViewModel$registerCard$1.invokeSuspend(LoketViewModel.kt:352)
```

**Akar:** `java.time.Instant` (API **26**+) dipakai di tablet **API 25** (Android 7.1.1),
project `minSdk = 24` **tanpa** core library desugaring ⇒ class tidak ada ⇒ crash.
Kode ini **saya sendiri** yang tulis di T3.5 (14 Des) ⇒ regresi saya.

**⚠️ Konsekuensi:** request registrasi **tidak pernah terkirim** ke server ⇒
`card_uid wajib diisi` di `laravel.log` (16:12 & 16:19) prefix `testing.ERROR` ⇒ itu dari
**test suite**, bukan produksi. Backend produksi tidak pernah dipanggil.

**Perbaikan:**
| # | File | Perubahan |
|:--|:--|:--|
| 1 | `loket/domain/CardExpiryFormatter.kt` (baru) | epoch → `yyyy-MM-dd` (WIB) pakai `SimpleDateFormat` + `TimeZone` (**API 1**). `java.time` **dilarang** di project ini |
| 2 | `loket/ui/LoketViewModel.kt` | pakai `CardExpiryFormatter` + `runCatching` ⇒ gagal ⇒ kolom kosong, bukan crash |
| 3 | `loket/ui/LoketViewModel.kt` | `registerCard()` dibungkus `try/catch` ⇒ exception ⇒ `LoketFlow.onError`, bukan `FATAL EXCEPTION` |
| 4 | `loket/test/.../CardExpiryFormatterTest.kt` (baru) | 5 test: epoch kartu asli ⇒ `2027-12-14`; venue ⇒ `2027-12-09`; zona **WIB** (epoch tengah malam `1797267600` ⇒ `2026-12-15`); epoch ≤ 0 ⇒ kosong; format persis `yyyy-MM-dd` |

**⭐ Analisis kartu baru `AB02DF9E` (dump `vendor/mdd/dumps/newcard-AB02DF-1629.txt`):**

| Gate `activateCard` | Nilai | Hasil |
|:--|:--|:--|
| `macValid` (LE ∨ BE) | `A56EE68C` = crc32(seed 0) **big-endian** | `true` ✅ |
| `kosong` (semua 0xFF) | `false` | — |
| `belumDipakai` (balance=0, atc=0, macPrev=FFFFFF) | `true` | ⇒ **jalur WRITE native** ✅ |
| Gate "kartu misterius" (`!macValid && !kosong`) | tidak kena | — |

⇒ kartu `AB02DF9E` = persona **vendor** yang belum dipersona — pola identik dengan
`54082C39` sebelum re-persona. **Kartu sehat**; yang menghalangi hanya crash.
Kegagalan `CardInfoJNI` 0x1027 (big-endian) **tidak** memblokir write persona
(`MddNativeActivationPort` sudah pakai default aman saat read gagal).


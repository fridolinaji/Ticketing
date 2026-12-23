# Panduan Setup Terminal & Wahana (Admin Panel)

## Untuk Admin Sistem — Tanpa perlu paham IT

**Alamat panel:** `https://192.168.2.8/` · **Waktu:** sekitar 10 menit untuk Terminal & Wahana pertama

---

> ### 🎯 Ringkasan: Yang Perlu Anda Siapkan
>
> | Angka | Yang Dibuat | Gunanya | Halaman |
> |:--|:--|:--|:--|
> | 1 | **Wahana** |wahana yang bisa dimainkan (mis. "Kereta Tombak") | Langkah 1 |
> | 2 | **Terminal / Gerbang** | alat di lokasi (mis. "Gerbang Wahana Utama") | Langkah 2 |
> | 3 | **Hubungan keduanya** | "gerbang ini untuk wahana itu" | Langkah 3 |
> | 4 | **Kode Pairing** | kode sekali pakai supaya tablet boleh masuk | Langkah 4 |
>
> ⚠️ **Langkah 3 WAJIB.** Tanpa hubungan Terminal ↔ Wahana, tablet akan ditolak server
> saat setup ("Kode Terminal belum siap dipakai").

---

## 📚 Dulu, Pahami Dulu 3 Istilah Ini

| Istilah | Bahasa Sederhana | Contoh |
|:--|:--|:--|
| **Wahana** | Wahana yang bisa dimainkan | "Kereta Tombak", "Baling-Baling" |
| **Terminal / Gerbang** | alat fisik di lokasi yang dipakai untuk scan tiket | "Gerbang Wahana Utama", "Loket Kasir 1" |
| **Kode Gate** | nomor untuk wahana ini (dibuat otomatis) | `2` |
| **Kode Terminal** | nomor untuk alat ini (dibuat otomatis) | `GTE-01`, `LOK-01` |
| **Kode Pairing** | kode sekali pakai untuk tablet | `7K2M9XQP` |

> 💡 **Kode Gate & Kode Terminal TIDAK perlu Anda pilih** — sistem yang mengisinya otomatis.
> Anda cukup memberi **nama**.

---

## 🔐 LANGKAH 0 — Masuk ke Panel (1 menit)

1. Buka **Chrome** di komputer.
2. Ketik di kolom alamat: **`https://192.168.2.8/`** lalu Enter.
3. Chrome akan memberi peringatan sertifikat — itu **normal** (sertifikat internal, bukan dari internet).
   Klik **Advanced → Proceed anyway**.
4. Login dengan akun admin yang Anda punya.

> ⚠️ **Kalau halaman tidak terbuka sama sekali:** minta tim jaringan cek dulu.
> Jangan ganti alamat ke `http://` atau tambah `:8080` — itu Pasti gagal.

---

## ⭐ CARA UTAMA — Wizard Setup (4 Langkah, Disarankan)

Setelah login, buka langsung:

### `https://192.168.2.8/admin/setup`

> Anda juga bisa masuk lewat tombol **"⭐ Wizard Setup"** di halaman **Wahana** atau **Terminal & Gate**.

Wizard menampilkan 4 langkah di **satu halaman**. Kerjakan dari atas ke bawah.

---

### 📘 LANGKAH 1 — Tambah Wahana

> *"Wahana = satu produk + satu sektor (kode gate & kuota)."*

| Kotak | Isi | Tips |
|:--|:--|:--|
| **Nama Wahana** | mis. `Kereta Tombak` | Nama yang **dikenali pengunjung**, mis. "Kereta Tombak" |
| **Jenis** | pilih dari daftar | Wahana = wahana biasa; **Bundle/Paket** = paket beberapa wahana sekaligus; **Tiket/Voucher** = tiket umum; **Event/Deposit** = acara atau deposit |
| **Harga (Rp)** | mis. `35000` | Angka bulat, **tanpa titik atau koma** |
| **Durasi (menit)** | mis. `5` | Berapa menit satu kali main |
| **Kuota per Sesi** | mis. `50` | Berapa orang boleh main wahana ini **dalam 1 sesi** |
| **Nama Sektor** | mis. `Sktor Utama` | Nama area/kelompok wahana |

Tekan **Tambah Wahana**.

> ✅ **Kode Gate dibuat otomatis.** Anda tak perlu dan tak boleh memilih nomornya.
> Setelah ditambah, wahana ini langsung muncul di daftar (kolom **Kode Gate** terisi).

> 💡 **Kuota vs Redeem:** field "Kuota per Sesi" dipakai saat **redeem di gerbang** (potong kuota kartu).
> Kalau wahana ini **tak punya batas** per sesi, **kosongkan** saja nilainya.
> Field "Kuota per Redeem" di halaman Wahana punya arti sama: **1 = sekali main per redeem**.

---

### 📗 LANGKAH 2 — Tambah Terminal / Gerbang

| Kotak | Isi | Tips |
|:--|:--|:--|
| **Nama Terminal** | mis. `Gerbang Wahana Utama` | Nama alat, bukan nama orang |
| **Tipe** | pilih dari daftar yang tersedia | ⭐ **Loket** = alat kasir (PILIH INI untuk kasir) · **Gate** = tempat scan tiket di wahana · **Kiosk** = alat self-service · **POS** = mesin kasir · **EDC** = alat edisi · **Locker** = lemari · **Dashboard** = layar info |

Tekan **Tambah Terminal**.

> ✅ **Kode Terminal dibuat otomatis**, jadi seperti `GTE-01` (untuk Gate), `KSK-01` (untuk Kiosk).
> Terminal langsung muncul di tabel: **Kode | Nama | Tipe | Status**.

> 💡 **Pilih tipe dengan benar.** Tipe menentukan 3 hal:
> 1. **Awalan kode otomatis** — Loket ⇒ `LOK-xx`, Gate ⇒ `GTE-xx`, Kiosk ⇒ `KSK-xx`, POS ⇒ `POS-xx`, EDC ⇒ `EDC-xx`, Locker ⇒ `LCK-xx`.
> 2. **Tombol "Kode pairing"** — hanya muncul untuk tipe **Gate** dan **Loket**.
> 3. **Batas 1 wahana per terminal** — berlaku untuk Gate dan Loket (lihat Langkah 3).

> ✅ **Pakai tipe "Loket" untuk alat kasir** (sudah tersedia sejak 23 Des 2026).
>
> ⚠️ **Jangan pilih POS untuk kasir.** Tipe POS **tidak bisa** mendapat kode pairing ⇒ tablet kasir
> tak akan bisa setup sama sekali. Tipe yang boleh dapat kode pairing cuma **Gate** dan **Loket**.
> Tipe yang tersedia di server: **Loket, Gate, POS, Kiosk, EDC, Locker, Dashboard**.

---

### 📙 LANGKAH 3 — Hubungkan Gerbang ke Wahana ⭐ WAJIB

> *"Tanpa pemetaan ini, device tidak bisa claim (ditolak server)."*

| Kotak | Isi |
|:--|:--|
| **Terminal** | pilih terminal yang barusan dibuat (mis. `Gerbang Wahana Utama`) |
| **Wahana** | pilih wahana yang barusan dibuat (mis. `Kereta Tombak`) |
| **Kuota** | batas orang per sesi di terminal ini |

Tekan **Hubungkan**.

Selesai — tabel di bawahnya kini terisi: **Terminal | Kode Gate | Wahana**.

> ⚠️ **PENTING — Gateway (tipe Gate) hanya boleh terhubung ke SATU wahana.**
> Kalau satu Gate dipetakan ke 2 wahana, tablet **akan ditolak** saat setup
> ("Kode Terminal belum siap dipakai") karena server tak bisa memastikan gerbang itu untuk wahana mana.
>
> - Terminal **tipe Gate atau Loket** ⇒ **1 wahana saja**. Ingin ganti? Hapus pemetaan lama dulu.
> - Terminal **tipe lain** (Kiosk/POS/EDC) ⇒ boleh lebih dari satu wahana — tapi tipe itu tidak bisa
>   mendapat kode pairing, jadi jangan dipakai untuk tablet.
>
> Pilih **Terminal** lalu **Wahana** yang mau dihubungkan, isi **Kuota**, tekan **Hubungkan**.
> Kalau Anda menekan dua kali dengan data yang sama, sistem memperbarui — bukan error.

---

### 📕 LANGKAH 4 — Terbitkan Kode Pairing Device

> *"Kode berlaku **24 jam** dan **sekali pakai**."*

1. Buka **halaman Terminal & Gate**: `https://192.168.2.8/admin/terminal`
2. Cari baris terminal yang mau dipakai, tekan tombol **"Kode pairing device"**.
3. Muncul kotak berisi **8 huruf/angka**, mis. `7K2M9XQP`, plus keterangan
   "Berlaku sampai jam XX:XX WIB".
4. **Catat atau langsung teruskan** ke operator yang memegang tablet.

> ⚠️ **Kode ini TIDAK bisa dilihat lagi** setelah halaman ditutup — server hanya menyimpan
> hash-nya (artinya hanya sidik digital (hash), bukan kodenya). Kalau hilang, **buat kode baru**.

---

## 🧪 CARA MANUAL — Kalau Tak Mau Pakai Wizard

Kedua halaman ini tetap berfungsi seperti biasa. Pilih salah satu:

| Halaman | Untuk | Isi form |
|:--|:--|:--|
| `/admin/wahana` — **Daftar Wahana** | Tambah/edit wahana | Kode Wahana, Nama Wahana, Harga (Rp), **Kode Gate**, Nama Sektor, Kuota per Redeem, Durasi (menit), Sewa/Deposit (Rp) |
| `/admin/terminal` — **Daftar Terminal** | Tambah/edit terminal & hubungkan ke wahana | Kode Terminal, Nama, Tipe, MID/TID, Wahana Dijual, **Wahana Dipakai** (pilih), Status |

> ⚠️ Di halaman manual, **Kode Gate** Anda isi sendiri.
> Pakai **Wizard** kalau tak yakin — di sana kodenya dibuat otomatis dan mustahil salah.

---

## ✅ Checklist Sebelum Tablet Dipasang

| # | Cek | Kalau belum |
|:--|:--|:--|
| 1 | Wahana sudah ada di daftar **Wahana**, Kode Gate terisi | Kembali ke Langkah 1 |
| 2 | Terminal sudah ada di **Terminal & Gate**, Kode Terminal terisi | Kembali ke Langkah 2 |
| 3 | Terminal sudah **terhubung** ke Wahana (ada di tabel Wahana Dipakai) | Kembali ke Langkah 3 |
| 4 | Kode Pairing sudah terbit (8 huruf/angka) & dicatat | Kembali ke Langkah 4 |
| 5 | Tablet sudah terpasang APK & sudah diisi 3 kotak | Lihat `Panduan-Instalasi-APK-Sederhana.md` |

> 📋 **Yang dibawa ke operator tablet:** **Kode Terminal** + **Kode Pairing**.
> Kode Gate **tidak** perlu — aplikasinya tidak menanyakannya.

---

## 🆘 Ada Masalah?

| Yang terjadi di layar | Artinya | Yang harus Anda lakukan |
|:--|:--|:--|
| **"Halaman tidak bisa dibuka"** / 403 | Akun Anda **tidak punya izin** untuk halaman itu | Minta admin sistem memberi izin: `master.terminal` (Terminal & Gate), `master.sector` (Wahana), atau salah satu dari ketiganya (Wizard) |
| **"Lisensi kedaluwarsa. Transaksi dan top-up dinonaktifkan."** | Lisensi server habis | Hubungi pemilik lisensi — transaksi & top-up otomatis mati sampai lisensi diperpanjang |
| **"Lisensi terkunci…"** | Lisensi dikunci (mis. dengan sengaja dimatikan) | Hubungi pemilik lisensi |
| **"Lisensi belum diaktivasi atau tidak valid…"** | Lisensi belum diaktivasi | Hubungi vendor untuk kode aktivasi |
| Wahana tersimpan tapi **Kode Gate kosong** | Ada wahana lama sebelum sistem ini | Isi Kode Gate manual di halaman Wahana, atau hapus & buat ulang lewat Wizard |
| Kode Terminal **duplikat** / ditolak | Terminal dengan nama sama sudah ada | Pakai nama berbeda, atau cek daftar terminal yang sudah ada |
| **"Kode Terminal belum siap dipakai"** saat setup tablet | Terminal belum terhubung ke Wahana, **atau** terminal Gate/Loket-nya dipetakan ke >1 wahana | Kembali ke **Langkah 3** (pastikan 1 terminal = 1 wahana) |
| Tombol **"Kode pairing"** tidak muncul di baris terminal | Tipenya bukan **Gate**/**Loket** | Untuk alat kasir pilih tipe **Loket** (bukan POS/Kiosk) |
| **"Kode Terminal tidak dikenal server"** saat setup tablet | Kode Terminal salah ketik / belum terdaftar | Cocokkan dengan kolom Kode Terminal di **Terminal & Gate** |
| **"Kode Pairing salah atau sudah pernah dipakai"** | Kode salah ketik, atau **sudah dipakai** | Terbitkan **kode baru** (kode hanya bisa dipakai 1x) |
| Pairing code **hilang** | Halaman sudah di-refresh | Terbitkan kode baru — kode lama tak bisa dilihat lagi |

---

## 🔐 Catatan Keamanan

| Aturan | Kenapa |
|:--|:--|
| **Jangan** bagikan kode pairing di grup WhatsApp | Kode = tiket masuk ke sistem Anda |
| **Jangan** menulis password admin di kolom mana pun | Panel ini tak butuh password device |
| Kode pairing **segera** diberikan ke operator yang tepat | Berlaku 24 jam, sekali pakai |
| Jangan screenshot halaman **Terminal & Gate** lalu kirim ke orang yang tak perlu | Halaman itu memuat kode pairing yang masih aktif |

---

## 📞 Contacts — Siapa yang Dihubungi

| Masalah | Hubungi |
|:--|:--|
| Tidak bisa buka halaman (izin kurang) | **Admin sistem** (pemberi akun) |
| Lisensi kedaluwarsa | **Pemilik lisensi** |
| Kode pairing habis / tablet ditolak | **Admin sistem** (publish code baru) |
| Panel lambat / error | **Tim teknis** |

---

## 📎 Lampiran — Untuk Tim Teknis

| Topik | Letak |
|:--|:--|
| Route & permission | `GET /admin/setup` (wizard, izin `master.terminal`/`master.gate`/`master.sector` · salah satu) · `GET /admin/terminal` (izin `master.terminal`) · `GET /admin/wahana` (izin `master.sector`) |
| Tipe terminal | `app/Models/TerminalType.php` — `isGateOrLoket(name, code)`: **hanya Gate (code 2) & Loket (code 3)** yang boleh mendapat kode pairing & dibatasi 1 wahana. `terminal_types.code` = wire contract (1 EDC, 2 Gate, **3 Loket**, 4 POS, 5 Kiosk, 6 Locker, 7 Dashboard) |
| Pembuatan kode otomatis | `app/Services/Master/AutoNumberService.php` — prefix: `GATE→GTE`, **`LOKET→LOK`**, `KIOSK→KSK`, `LOCKER→LCK`, `DASHBOARD→DSH`, `EDC→EDC`, `POS→POS`; format `<PREFIX>-<2 digit>` |
| Kode pairing | 8 karakter alfanumerik · berlaku 1440 menit (24 jam) · sekali pakai · hanya hash tersimpan di server (`Hash::make`) |
| Endpoint claim device | `POST /dolan/v1/device/claim` — server menentukan `kode_gate` dari pemetaan; pemetaan ambigu ⇒ HTTP 409 |
| Pairing lama | `POST /dolan/v1/device/pairing` masih hidup (backward compatible), kode 6 digit tetap diterima |
| Middleware lisensi | `app/Http/Middleware/EnsureLicenseIsActive.php` — semua halaman admin mensyaratkannya |
| Panduan tablet | `Panduan-Instalasi-APK-Sederhana.md` / `.html` |
| Panduan setup device | `Panduan-Setup-Device-Loket-Gate.md` (referensi teknis) |

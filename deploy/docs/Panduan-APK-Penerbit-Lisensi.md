# Panduan APK Penerbit Lisensi

> **Untuk:** penerbit (Aji) — **bukan** untuk operator/kasir di klien.
> **Alat:** aplikasi Android "Penerbit Lisensi" (APK), 100% offline, tanpa internet.
> **Ganti fungsi:** script `issue-license.sh` (bulan) & `issue-license-days.php` (hari).

---

## ⚠️ 3 peringatan sebelum mulai

1. **APK ini BUKAN untuk dibagikan ke klien.** APK ini adalah alat penerbit.
   Jangan pernah dikirim ke pelanggan — cukup kirim **kode lisensi**-nya.
2. **Passphrase kamu yang tentukan sendiri** (bukan diambil dari mana pun).
   Kunci privat disimpan terenkripsi di perangkat ini dengan passphrase itu.
   Hilang ⇒ **tidak fatal**: pasang ulang dari berkas `.pem` asli dengan
   passphrase baru. Tidak perlu generate ulang kunci.
3. **Passphrase minimal 8 karakter**, disarankan 20+ karakter acak.
   Kalau terlalu lemah, orang yang pegang APK-nya bisa mencoba menebak.

---

## 🎯 Apa yang berubah dari cara lama

| | Cara lama ❌ | APK ✅ |
|:--|:--|:--|
| Cara terbit | Terminal + 2 perintah + private key di disk | Buka APK → isi durasi → tap tombol |
| Durasi | bulanan **atau** harian (2 script) | 1 form: Hari / Minggu / Bulan / Tahun |
| Lamanya | ±3 menit | ±20 detik |
| Kode | harus disalin manual dari terminal | tampil di layar, tombol **Salin** |

---

## 📦 Yang perlu disiapkan

| Kebutuhan | Keterangan |
|:--|:--|
| Berkas private key | `issuer-private-k202601.pem` (mode 600). **Jangan dikirim ke siapa pun.** |
| Passphrase | ⭐ **Kamu yang menentukan sendiri** saat menekan "Pasang Kunci" — bukan dari mana pun. Lihat catatan di bawah. |
| Perangkat | HP/tablet Android milik penerbit (min Android 7.0) |

> ### ⭐soal passphrase: kamu yang membuatnya, bukan mencari
>
> **Tidak ada passphrase yang "tersimpan" untuk alat ini.** Berkas `.pem`
> itu **tidak** dienkripsi dengan passphrase — isinya private key PKCS#8 polos
> (bisa dicek: `grep -c "DEK-Info" issuer-private-k202601.pem` → `0`).
>
> Yang terjadi di aplikasi:
>
> 1. Kamu mengetik passphrase **pilihanmu sendiri** (minimal 8 karakter).
> 2. Aplikasi memakai passphrase itu untuk **mengenkripsi salinan** private key
>    di penyimpanan privat perangkat (AES-256-GCM + PBKDF2).
> 3. Vault private key asli **tetap polos** di mesin penerbit.
>
> Jadi **tidak ada yang perlu dicari** — cukup pilih satu passphrase kuat dan
> ingat. Konsekuensinya:
>
> - Kalau lupa → **tidak fatal**: uninstall APK, pasang ulang, pilih `.pem` lagi,
>   dan masukkan **passphrase baru**. Tidak perlu generate ulang kunci, dan
>   lisensi yang sudah terbit tidak ikut berubah.
> - Passphrase ini **tidak pernah** dikirim ke server klien dan **tidak pernah**
>   menyentuh `.pem` asli. Jangan reuse password dari aplikasi lain.

> Berkas `.pem` itu **tidak pernah** ikut masuk APK dan **tidak pernah** ada di
> server klien. Yang di server klien cuma public key-nya.

---

## 👣 Langkah 1 — Pasang APK

1. Copy `license-issuer-release.apk` ke perangkat.
2. Buka dari file manager. Android akan minta izin "install dari sumber tak dikenal" → izinkan **file manager** yang kamu pakai.
3. Setelah terpasang, buka aplikasi **Penerbit Lisensi**.

> **Kalau Android minta izin install:** itu normal untuk APK yang di-install manual
> (bukan dari Play Store). Pilih "Install anyway".

---

## 🔐 Langkah 2 — Pasang Kunci Penerbit (sekali saja)

1. Tap **"Pilih berkas kunci (.pem)"** → pilih `issuer-private-k202601.pem`.
2. Isi **Passphrase**.
3. Tap **"Pasang Kunci"**.

Kalau muncul ✅ **"Kunci terpasang."** → selesai. Kunci sekarang tersimpan
terenkripsi (AES-256-GCM) di penyimpanan privat aplikasi.

> Kenapa begini, bukan private key-nya langsung dijejalkan ke APK?
> Karena APK itu bisa dibongkar orang lain. Kalau private key-nya tertanam di
> dalam APK, klien bisa membuat lisensi sendiri — nilai lisensi jadi hilang.
> Dengan cara ini, **APK-nya sendiri nol byte private key**.

Kalau mau pindah ke HP lain: uninstall APK ini, install ulang, pilih ulang berkas
`.pem`, masukkan passphrase yang sama. Tidak perlu generate ulang.

---

## 📝 Langkah 3 — Terbitkan Kode

Isi form, lalu tap **"Terbitkan Kode"**:

| Kolom | Isi | Keterangan |
|:--|:--|:--|
| **Merchant** | `1` | Tenant klien. Saat ini: 1 = Taman Wahana Ecopark |
| **Jumlah** | angka | Durasi, mis. `1`, `3`, `12` |
| **Satuan** | Hari / Minggu / Bulan / Tahun | Pilih sesuai kebutuhan |
| **Periode** | `2026-12` | Boleh dikosongkan (otomatis = bulan berjalan). Maks 20 karakter |
| **Device** | opsional | Kode device terminal, kalau mau mengikat lisensi ke perangkat |

Teks **"Berlaku: ... sampai ..."** di bawah form menampilkan masa berlaku yang
akan dipakai — **periksa sebelum menerbitkan**.

Hasilnya: kode `LIC1.…` tampil di layar, tinggal tap **Salin** (atau **Simpan ke File**).

### Contoh

| Diminta | Isi form | Berlaku |
|:--|:--|:--|
| 1 bulan | Jumlah `1`, Satuan `Bulan` | 23 Des 2026 00:00 → 23 Jan 2027 23:59:59 |
| 7 hari | Jumlah `7`, Satuan `Hari` | 23 Des 2026 00:00 → 30 Des 2026 23:59:59 |
| 1 tahun | Jumlah `1`, Satuan `Tahun` | 23 Des 2026 00:00 → 23 Des 2027 23:59:59 |

Semua jam dihitung dalam **WIB (Asia/Jakarta)**, sama persis dengan server.

---

## 📤 Langkah 4 — Kirim ke Klien & Redeem

1. **Kirim kode** `LIC1.…` ke klien (WhatsApp/email — kode ini aman dikirim).
2. Klien membuka panel admin server-nya → **`/admin/license`**
   (menu Lisensi, butuh akun Super Admin).
3. Di kotak **"Redeem kode"**, tempel kode → **Redeem kode**.
4. Kalau sukses, panel langsung menampilkan status lisensi & masa berlakunya.

> Server klien memverifikasi tanda tangan dengan **public key** miliknya.
> Kode yang tidak cocok key atau rusak akan ditolak — itu normal, bukan bug.

---

## ⚠️ Aturan Periode (penting)

`licenses.period` di server punya **satu baris unik per (merchant, periode)**.
Artinya:

- Kode dengan **periode yang sama** → **MENGGANTI** lisensi periode itu (bukan menambah).
- Kode dengan **periode berbeda** → membuat baris lisensi terpisah.

| Tujuan | Cara |
|:--|:--|
| Perpanjang lisensi yang sedang jalan | Pakai **periode yang sama** dengan yang aktif. Perhatikan masa berlaku di pratinjau — kalau lebih pendek, lisensi jadi lebih pendek. |
| Simpan lisensi terpisah (mis. lisensi uji coba) | Pakai **periode berbeda**, mis. `2026-12` untuk yang aktif dan `2027-01` untuk yang lain. |

---

## 🛠️ Kalau Ada Masalah

| Pesan di aplikasi | Artinya | Yang harus dilakukan |
|:--|:--|:--|
| "Berkas ini bukan private key PEM yang valid" | Berkas yang dipilih bukan private key | Pilih berkas `issuer-private-*.pem` yang benar |
| "Passphrase salah atau berkas kunci rusak" | Passphrase tidak cocok dengan yang dipakai saat pasang | Ulangi passphrase. Kalau lupa: uninstall APK → pasang ulang → pilih `.pem` → **passphrase baru** |
| "Passphrase minimal 8 karakter" | Terlalu pendek | Pakai passphrase lebih panjang |
| "Masukkan jumlah antara 1 dan 3650" | Durasi di luar batas | Masukkan angka 1..3650 |
| "Periode maksimal 20 karakter" | Periode kepanjangan | Pendekkan periode |
| "Merchant harus berupa angka lebih dari 0" | Kolom merchant kosong/salah | Isi `1` |
| "Kunci penerbit belum terpasang" | Kunci terhapus / belum dipasang | Ulangi Langkah 2 |
| Klien: `unknown_key` | Kunci publisher di perangkat ini berbeda dari yang dipercaya server klien | Pasang private key yang **key_id-nya** `k202601` |
| Klien: `bad_signature` | Kode rusak saat dikirim / karakter berubah | Terbitkan ulang, kirim ulang |
| Klien: `merchant_mismatch` | Merchant di kode ≠ tenant klien | Terbitkan ulang dengan Merchant yang benar |

---

## 🔒 Keamanan — yang perlu dijaga

| Yang dijamin aplikasi | Yang jadi tanggung jawabmu |
|:--|:--|
| APK **tidak memuat** private key (nol byte, sudah diverifikasi saat build) | Jangan bagikan APK ini ke klien |
| Kunci privat terenkripsi AES-256-GCM di perangkat | Simpan berkas `.pem` asli di tempat aman |
| Passphrase tidak pernah ditulis ke disk | Jangan pakai passphrase yang dipakai juga di tempat lain |
| Aplikasi tidak punya akses internet | Jangan install dari sumber tak dikenal |

### ⚠️ Kenapa `grep "BEGIN PRIVATE KEY"` bukan bukti yang sah

Source code APK **wajib** memuat string header PEM `-----BEGIN PRIVATE KEY-----`
untuk **memeriksa format** berkas yang dipilih pengguna. Header itu **bukan kunci**.
Jadi `grep -c "BEGIN PRIVATE KEY"` akan keluar **2** (satu header, satu di dalam
teks pesan error) — itu NORMAL dan AMAN.

Yang harus dibuktikan (dan memang dibuktikan skrip):

| Cek | Hasil di APK release 0.1.0 |
|:--|:--|
| File `.pem` / `.key` / `.p12` / `issuer-key` di dalam APK | **0** |
| String base64 yang bisa di-decode jadi PKCS#8 RSA private key | **0** (71 kandidat diperiksa) |
| Marker "BEGIN PRIVATE KEY" | hanya **konstanta header** (27 char) + teks pesan (99 char) — tanpa body kunci |
| Aset di dalam APK | hanya profil baseline AndroidX (`assets/dexopt/baseline.prof*`), tanpa rahasia |

> ⚠️ **Risiko yang perlu diketahui:** di perangkat yang sudah di-*root* atau
> diinstrumentasi, private key bisa terbaca saat sedang dibuka. Untuk itu
> APK ini sebaiknya dipakai di perangkat publisher yang bersih dan tidak di-root.

---

## 🔎 Verifikasi Mandiri (opsional, di mesin penerbit)

Untuk memastikan tanda tangan yang dibuat APK sama persis dengan yang dipakai
server klien:

```bash
# 1) jalankan test modul -> menghasilkan fixture
cd device-apps
export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11 ANDROID_HOME=/home/hype_amd/android-sdk
gradle :license-issuer:test

# 2) verifikasi dengan PHP (offline, tanpa sentuh server)
cd ..
php deploy/scripts/verify-license-apk-token.php
```

Hasil yang benar:

```
PASS|SIGNATURE_MATCH|len=512
PASS|IDENTICAL|signature APK == signature PHP (byte per byte)
PASS|NEGATIVE|1 byte diubah => verifikasi ditolak (benar)
PASS|PAYLOAD_OK|field wajib lengkap, kode decode ke payload yang sama
RESULT|ALL_OK
```

---

## 📎 Lampiran — Fakta Teknis

| Item | Nilai |
|:--|:--|
| ID aplikasi | `id.mdd.ticketing.licenseissuer` |
| Versi | `0.1.0` (versionCode 1) |
| Android minimum | 7.0 (API 24) |
| Permission | Tidak ada. AndroidX menambah 1 permission internal milik app sendiri (signature-level, tanpa akses data pengguna) |
| Format kode | `LIC1.<base64url(payload)>.<base64url(signature)>` |
| Algoritma tanda tangan | RSA-SHA256 (PKCS#1 v1.5), atas byte payload mentah |
| Kunci penerbit | RSA 4096-bit, PKCS#8, `key_id = k202601` |
| Payload | `v, merchant_id, period, starts_at, not_after, issued_at, code_id, key_id` |
| Enkripsi kunci lokal | AES-256-GCM + PBKDF2-HMAC-SHA256 (200.000 iterasi), AAD = `key_id` |
| Lokasi kunci lokal | `filesDir/issuer-key.bin` (storage privat app) |
| Server klien | **tidak disentuh** — nol migrasi, nol endpoint baru |

### Sumber - perintah yang sering dipakai

| Tujuan | Perintah |
|:--|:--|
| Bangun ulang APK | `cd device-apps && gradle :license-issuer:assembleRelease` |
| Jalankan test | `cd device-apps && gradle :license-issuer:test` |
| Verifikasi tanda tangan | `php deploy/scripts/verify-license-apk-token.php` |
| Cek APK bebas private key | `php deploy/scripts/verify-license-apk-no-key.php <apk> --no-assets` → harus `RESULT\|AMAN` |

# Tools Vendor — Penerbitan Lisensi

> ⭐ **Folder ini SISI VENDOR (kita).** Tidak pernah dikirim ke klien.
> ⚠️ Script di sini memakai **private key penerbit**. Jaga ketat.

---

## Kenapa folder terpisah?

Lisensi adalah **senjata pembayaran**. Semua tooling yang menyentuh private key
diberi satu tempat supaya:
- tidak tercampur dengan tools lain,
- mudah dicek "ini alat penerbit, bukan alat umum",
- tidak ikut ke paket deploy ke klien.

---

## Isi

| File | Fungsi |
|:--|:--|
| `generate-license-keypair.sh` | Generate RSA-4096 keypair penerbit (sekali seumur hidup, atau untuk rotasi) |
| `issue-license.sh` | Terbitkan kode aktivasi untuk satu merchant |

---

## Lokasi Key

Default: `/home/hype_amd/secrets/ticketing-license-issuer/`

```
issuer-private-k202601.pem   ← mode 600. JANGAN PERNAH keluar dari mesin ini.
issuer-public-k202601.pem    ← mode 644. Yang dikirim ke klien.
trusted-keys-k202601.json    ← format untuk TrustedKeyStore. Yang dikirim ke klien.
issuer-fingerprint-k202601.txt
```

Override: `export LICENSE_ISSUER_DIR=/path/lain`

---

## Alur Kerja

### 1. (Sekali) Generate keypair

```bash
bash tools/license-vendor/generate-license-keypair.sh k202601
```

Output memverifikasi dirinya sendiri: private/public pasangan, dan uji tanda
tangan (`openssl dgst -verify` → `Verified OK`).

### 2. (Sekali) Masukkan public key ke paket deploy

```bash
cp /home/hype_amd/secrets/ticketing-license-issuer/trusted-keys-k202601.json \
   deploy/tls/license/trusted-keys.json
```

Public key aman masuk paket — memang harus ada di server klien supaya
verifikasi tanda tangan bisa jalan.

### 3. (Per periode) Terbitkan lisensi

```bash
export LICENSE_ISSUER_KEY_ID=k202601
export LICENSE_ISSUER_PRIVATE_KEY_PATH=/home/hype_amd/secrets/ticketing-license-issuer/issuer-private-k202601.pem

bash tools/license-vendor/issue-license.sh --merchant=1 --months=1
```

Output: kode `LIC1.<payload>.<signature>` → kirim ke klien.

> ⭐ `issue-license.sh` memanggil `php artisan license:issue` milik aplikasi —
> format kode dijamin identik dengan yang diverifikasi server klien.

### 4. Klien mengaktifkan

Di server lokal klien: panel admin → `/admin/license` → **Redeem kode**.

### 5. Perpanjangan

Ulangi langkah 3 dengan periode baru. Kode lama (periode lama) masih berlaku
sampai `not_after`-nya — jadi **kirim kode baru SEBELUM periode lama habis**.

---

## Rotasi Kunci

```bash
bash tools/license-vendor/generate-license-keypair.sh k202601-r2
```

Lalu **gabungkan** kedua public key di `trusted-keys.json` (JSON berisi array
`keys`), dan masukkan ke server klien. Kunci lama diberi `valid_to` agar
kode lamanya tidak diterima setelahnya.

---

## ⛔ Aturan Kebocoran

| Larangan | Kenapa |
|:--|:--|
| Jangan commit `issuer-private-*.pem` | Orang lain bisa menandatangani lisensi untuk dirinya sendiri |
| Jangan kirim private key ke klien | Menghapus seluruh nilai lisensi |
| Jangan simpan private key di Obsidian/chat/email | Jejak digital permanen |
| Jangan generate keypair di server klien | Lingkaran: klien memegang private key ⇒ bisa terbitkan lisensi sendiri |

Guard berlapis di repo:
- `.gitignore` menolak `*.pem` & `*.key`
- `deploy/scripts/00-build-package.sh` **gagal** kalau private key bocor ke paket
- `issue-license.sh` menolak jalan kalau mode private key ≠ 600

---

## Troubleshooting

| Gejala | Solusi |
|:--|:--|
| `Private key penerbit tidak dikonfigurasi` | Export `LICENSE_ISSUER_PRIVATE_KEY_PATH` |
| `Private key sudah ada` | Namamu key_id baru (rotasi), atau memang perlu pakai yang lama |
| `Kode lisensi tidak ditemukan di output` | Jalankan `php artisan license:issue` langsung untuk lihat output mentahnya |
| `Merchant #N tidak ditemukan` | Cek `php artisan tinker` → `Merchant::pluck('code','id')` |

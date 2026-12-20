# Panduan Lisensi & Pembayaran — Ticketing Wahana

> ⭐ Ini panduan **SISI VENDOR (kita)** + **sisi klien**. Dua bagian, jangan dicampur.

---

## Bagian A — Sisi Vendor (kita, penerbit)

### A1. Lokasi tooling & kunci

| Apa | Di mana |
|:--|:--|
| Script penerbitan | `tools/license-vendor/` (dalam repo) |
| **Private key penerbit** | `/home/hype_amd/secrets/ticketing-license-issuer/` (mode 700, **di luar repo**) |
| Public key (untuk klien) | `deploy/tls/license/trusted-keys.json` (dalam paket deploy) |

> ⛔ **Private key tidak boleh:** masuk git, dikirim ke klien, disimpan di Obsidian/chat/email.

### A2. Terbitkan lisensi (tiap periode, default 30 hari)

```bash
export LICENSE_ISSUER_KEY_ID=k202601
export LICENSE_ISSUER_PRIVATE_KEY_PATH=/home/hype_amd/secrets/ticketing-license-issuer/issuer-private-k202601.pem

bash tools/license-vendor/issue-license.sh --merchant=1 --months=1
```

Output:

```
KODE AKTIVASI (kirim ke klien):
  LIC1.eyJ2IjoxLCJrZXlf...
```

Kirim kode ini ke klien (WhatsApp/email) **beserta invoice pembayaran**.

> ⭐ `--months=1` = 30 hari (bukan kalender bulanan): dari tanggal terbit + 1 bulan, ujung hari.

### A3. Perpanjang

Issue kode baru **sebelum** periode lama habis. Kode lama tetap berlaku sampai `not_after`-nya, jaditumpang tindih tidak masalah.

### A4. Kalau klien telat bayar

- Tidak ada kode baru ⇒ lisensi lama expired ⇒ top-up & transaksi **otomatis mati**.
- Butuh revoke jarak jauh (klien masih online) ⇒ pakai `LICENSE_CLOUD_API_URL` + `LICENSE_CLOUD_API_KEY` di server klien, lalu `POST /api/license/activations/{id}/revoke` dari panel vendor.

---

## Bagian B — Sisi Klien (server lokal)

### B1. Trusted key sudah terpasang?

Paket deploy sudah membawa public key penerbit. `03-setup-app.sh` memasangnya ke:

```
/etc/ticketing/license/trusted-keys.json   (mode 644, owner root)
```

Cek:

```bash
sudo ls -l /etc/ticketing/license/trusted-keys.json
sudo grep -c '"key_id"' /etc/ticketing/license/trusted-keys.json
grep LICENSE_TRUSTED_KEYS_PATH /var/www/ticketing-wahana/backend/.env
```

> ⭐ Public key ini **wajib ada** — tanpa itu kode aktivasi apa pun akan ditolak.

### B2. Aktivasi

```bash
cd /opt/ticketing-packages/deploy-ticketing-wahana
sudo bash scripts/07-license-activate.sh --code='LIC1.xxx.yyy'
```

Output berhasil:

```
Lisensi berhasil diaktivasi.
  Merchant : #1
  Periode  : 2026-12
  Berlaku  : 2027-01-20T23:59:59+07:00
  Status   : active
```

Alternatif: panel admin → `/admin/license` → form **"Redeem kode"**.

### B3. Verifikasi

```bash
sudo bash scripts/06-verify-deployment.sh
```

Bagian "7. Lisensi (proteksi pembayaran)" harus hijau:

```
✅ Trusted key file ada (mode 644)
✅ LICENSE_TRUSTED_KEYS_PATH menunjuk ke file yang benar
✅ command license:redeem tersedia
✅ Lisensi dengan grant bertanda tangan: 1 (total lisensi: 1)
```

---

## Bagian C — Bagaimana enforced (untuk-sale ke klien)

| Situasi | Top-up & transaksi | Read / laporan |
|:--|:--|:--|
| Lisensi aktif | ✅ jalan | ✅ |
| H-3 sebelum berakhir | ✅ jalan (status `warning` + banner) | ✅ |
| Sudah kedaluwarsa | ❌ **403** | ✅ |
| Belum pernah diaktivasi | ❌ **403** | ✅ |
| Dikunci vendor (`locked`) | ❌ **403** | ✅ |
| Grant dirusak / dicocokkan ke public key lain | ❌ **403** | ✅ |

Yang **ditolak 403** (write): `/api/v1/topup-inquiry`, `/api/v1/topup-confirm`,
`/api/v1/deduct`, `/api/v1/pos/refund`, plus seluruh endpoint tulis panel admin.

Yang **tetap bisa** (read): `/api/v1/topup-amount-list`, `/api/v1/get-block-list`,
`/api/v1/card-validation`, laporan, export, riwayat.

---

## Bagian D — Yang dilindungi & yang tidak

### Terlindungi

| Serangan | Hasil |
|:--|:--|
| `UPDATE licenses SET not_after = NULL, status = 'perpetual'` | ❌ **GAGAL** — `not_after` diambil dari grant bertanda tangan |
| Ganti public key di `license_trusted_keys` | ❌ **GAGAL** — public key dibaca dari FILE, DB diabaikan |
| Kode aktivasi bertanda tangan public key sendiri | ❌ **DITOLAK** ("tanda tangan tidak cocok") |
| Hapus file trusted key | ❌ **GAGAL** — fail-closed: tidak ada key dipercaya ⇒ semua kode ditolak |

### Tidak terlindungi 100% (sengaja, disclosed)

Kalau klien punya **root** di server-nya, dia bisa:
- mengganti file `/etc/ticketing/license/trusted-keys.json`
- mem-patch kode PHP aplikasi

Yang bisa kita lakukan: **audit berkala** (lihat `license_events` + `license_activations.last_seen_at`),
perjanjian kontraktual, dan **minta heartbeat berkala** sebagai buktiLisensi masih dipakai.

> ⭐_Karenanya lisensi tidak pernah "perpetual" tanpa.payload pengesahan — self-declare perpetual harus lewat kode dari kita.

---

## Bagian E — Rotasi Kunci

```bash
bash tools/license-vendor/generate-license-keypair.sh k202601-r2
```

Lalu **gabungkan** dua public key di `trusted-keys.json` (array `keys`), pasang ke
server klien, dan **kirim kode baru**. Kunci lama diberi `valid_to` supaya kode
lama berhenti diterima setelah waktu itu — tanpa memutus lisensi aktif.

---

## Troubleshooting

| Gejala | Penyebab | Solusi |
|:--|:--|:--|
| `Redeem gagal: tanda tangan tidak cocok` | Trusted key file tidak ada / berbeda dengan penerbit | Pasang `tls/license/trusted-keys.json` yang benar; `config:clear && config:cache` |
| `Kode aktivasi ditolak: kunci penerbit tidak dikenal` | `key_id` di kode ≠ di file | Terbitkan ulang dengan `LICENSE_ISSUER_KEY_ID` yang sama |
| `Lisensi belum diaktivasi` saat top-up | Belum ada lisensi di DB | `07-license-activate.sh` |
| `Lisensi kedaluwarsa` | Periode habis | Issue kode baru + redeem |
| `Lisensi tidak valid` | Grant dirusak di DB | Redeem ulang kode baru |
| Redeem lewat panel gagal | Admin belum login / permission | Login sebagai Super Admin |
| `license:redeem` tidak ditemukan | Paket deploy versi lama | Update source server (paket baru) |

---

## Addendum — Perbedaan dengan model "server publik"

Di server publik, proteksi lisensi bisa bersandar pada update dari sisi kami. Di **server
lokal klien**, server sepenuhnya milik mereka — sehingga:

1. **Public key** pindah dari DB → file root (sumber kebenaran).
2. **`not_after`** pindah dari kolom DB → payload bertanda tangan.
3. **Lisensi tidak lagi di-seed gratis** di production.
4. **Endpoint device (jalur uang)** sekarang ikut dikontrol lisensi.
5. **Tanpa lisensi valid, write diblokir** — sistem tidak bisa dipakai tanpa bayar.

Yang tersisa butuh root ⇒ ditutup lewat kontrak + audit berkala.

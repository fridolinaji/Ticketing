# Checklist Distribusi CA Internal & TLS — 24 Tablet Gate/Loket

> **Owner:** Hermes (profile `ticketing`) · **Status:** 19 Nov 2026 · **Acuan:** `Plan-F6-Kriptografi-TLS.md`
> **Penting:** checklist ini **MANUAL** — tidak bisa digantikan otomatis. Butuh akses ke 24 tablet.

---

## 0. Kenapa ini WAJIB (bukan sekadar formalitas)

| Fakta | Dampak kalau CA tidak trusted |
|:--|:--|
| Browser hanya mengizinkan `getUserMedia` (kamera) di **secure context** | ⭐ **Kamera scan QR MATI TOTAL** di tablet gate → loket tidak bisa scan tiket sama sekali |
| `getUserMedia` butuh sertifikat yang **trusted** (atau `localhost`) | Self-signed tanpa CA terinstall → error `NotAllowedError` |
| Service Worker / PWA install butuh secure context | ⭐ **PWA tidak bisa di-install** → tablet selalu buka browser, cache offline hilang |
| Cookie sesi `Secure` | Sesi bisa bocor lewat http:// di LAN onsite |

⭐ Jadi: **TLS + CA terinstall di 24 tablet = syarat PWA offline & scan QR bisa jalan.**
Ini blocker fitur, bukan hiasan.

---

## 1. Yang perlu disiapkan (oleh tim klien / kita)

| # | Artefak | Keterangan |
|:-:|:--|:--|
| 1 | **CA internal** (root/intermediate) | Dibuat onsite, private key disimpan klien (bukan di repo kita) |
| 2 | **Sertifikat server** (leaf) untuk hostname onsite | Ditandatangani CA internal · SAN berisi hostname + IP onsite |
| 3 | **Sertifikat client** per device (opsional, mutual TLS) | Untuk device-facing endpoint kalau `TLS_VERIFY_CLIENT_CERT=true` |
| 4 | Berkas CA (`.crt`/`.pem`) untuk distribusi ke tablet | Hanya sertifikat publik — private key TIDAK boleh keluar |

---

## 2. Instalasi CA di 24 tablet

### Android (gate/loket — kemungkinan majoritas)
1. Salin `internal-ca.crt` ke tablet (USB/email/kartu SD).
2. **Settings → Security → Encryption & credentials → Install a certificate → CA certificate**.
3. Pilih `internal-ca.crt` → masukkan PIN → konfirmasi.
4. **Penting (Android 7+):** CA user-installed **tidak** dipakai oleh beberapa app
   yang memakai `network_security_config` ketat. Untuk PWA di Chrome, CA user
   biasanya cukup; kalau tidak, tambahkan CA ke **System** store (butuh root)
   atau-issue sertifikat dari CA yang sudah ada di System store.
5. Verifikasi: buka `https://<server-onsite>` di Chrome → **tidak ada warning**.

### iPadOS / iOS (loket)
1. Kirim `internal-ca.crt` → buka di Safari → "Install Profile" → Settings →
   General → VPN & Device Management → **Install** → masukkan passcode.
2. Verifikasi: Settings → General → About → **Certificate Trust Settings** →
   aktifkan saklar untuk CA internal. ⭐ Tanpa langkah ini, CA tetap tidak dipercaya.

### Windows (bila ada PC loket)
1. Salin `internal-ca.crt` → klik dua kali → **Install Certificate** →
   Local Machine → **Trusted Root Certification Authorities** → Finish.

---

## 3. Checklist per tablet (isi manual, 24 device)

| # | Item | Cara cek | ✅ |
|:-:|:--|:--|:-:|
| 1 | CA terinstall & trusted | Browser: buka `https://<server>` tanpa warning | ⬜ |
| 2 | HTTPS aktif | Alamat diawali `https://` + kunci gembok | ⬜ |
| 3 | **Kamera bisa dibuka** | PWA/panel → tombol scan → pratinjau kamera muncul | ⬜ |
| 4 | Scan QR benar-benar membaca | Scan tiket contoh → data tiket tampil | ⬜ |
| 5 | PWA ter-install | Ikon app ada di home screen, dibuka **standalone** (tanpa address bar) | ⬜ |
| 6 | Offline service worker aktif | Matikan Wi-Fi server → app tetap buka shell | ⬜ |
| 7 | Scan QR **offline** tetap jalan | Matikan Wi-Fi → scan tiket → validasi dari cache lokal | ⬜ |
| 8 | Cookie sesi aman | DevTools → Application → Cookies → flag `Secure` ✅ | ⬜ |

---

## 4. Catatan Mutual TLS (device)

Kalau `TLS_VERIFY_CLIENT_CERT=true` di `.env`:

| Item | Nilai |
|:--|:--|
| Sertifikat device | Satu per device gate/loket (CN = device id) |
| Penempatan | `/etc/ssl/ticketing/` di tablet (Android: app-private dir) |
| Header ke app | nginx meneruskan sertifikat via `X-SSL-Client-Cert` (base64 PEM) |
| Perilaku app | `TrustSiteCertificate` menolak (403) sertifikat yang tidak ditandatangani CA internal |
| Alur device | Device presents sertifikat → sudah punya shared key device (F6.7) → device-auth |

⭐ **Rekomendasi:** deploy **tahap 1** (TLS + CA, tanpa mutual TLS) dulu, ukur
stabilitas di lapangan, baru nyalakan mutual TLS. Menyalakannya bersamaan
risiko semua 24 device langsung kehilangan akses.

---

## 5. Bukti yang harus dikumpulkan (untuk serah terima)

| Bukti | Format |
|:--|:--|
| Screenshot Chrome tanpa warning sertifikat | per tipe tablet (1 cukup per tipe) |
| Screenshot kamera scan QR aktif | per tipe tablet |
| Screenshot PWA ter-install | per tipe tablet |
| Hasil `php tools/verify_tls.php` | teks terminal (48/48 atau sesuai) |
| Daftar tablet + status trust CA | tabel di bawah |

### Tabel status (isi saat rollout)

| # | Device ID | Tipe | CA trusted | Kamera OK | PWA OK | Scan offline OK | Tanggal |
|:-:|:--|:--|:-:|:-:|:-:|:-:|:--|
| 1 | | | ⬜ | ⬜ | ⬜ | ⬜ | |
| 2 | | | ⬜ | ⬜ | ⬜ | ⬜ | |
| … | | | | | | | |
| 24 | | | ⬜ | ⬜ | ⬜ | ⬜ | |

---

## 6. Kalau ada tablet yang GAGAL

| Gejala | Penyebab | Tindakan |
|:--|:--|:--|
| Warning sertifikat | CA belum terinstall / belum "trusted" | Ulangi langkah install; cek Trust Settings (iOS) |
| Kamera `NotAllowedError` | Bukan secure context | Pastikan `https://` (bukan IP http) |
| Kamera denied | Izin kamera ditolak browser | Settings → Site permissions → Camera → Allow |
| PWA tidak bisa install | Manifest/service worker belum terdaftar | `npm run build` + hard reload; cek `/manifest.json` |
| Scan offline gagal | Cache shell belum terisi | Buka app sekali online → tunggu SW aktif → coba offline |

---

*Disusun 19 Nov 2026 (F6.6). Verifier server: `tools/verify_tls.php` — ia TIDAK
menggantikan checklist manual ini.*

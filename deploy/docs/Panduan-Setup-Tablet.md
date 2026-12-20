# Panduan Setup Tablet — Gate & Loket

> **Untuk:** operator yang memasang APK di tablet gate/loket di lokasi klien
> **Waktu:** ± 15 menit per tablet

---

## 0. Yang Dibutuhkan

| # | Item | Dari mana |
|:-:|:--|:--|
| 1 | File **APK release** | `apk/loket-release.apk` dan `apk/gate-release.apk` (di paket ini) |
| 2 | File **CA** | `ticketing-ca.crt` — salin dari server (`/etc/ssl/ticketing/ticketing-ca.crt`) |
| 3 | **Kode pairing** | Dari admin panel (dibuat admin onsite) |
| 4 | **Base URL server** | `https://<IP-SERVER>` — mis. `https://192.168.1.10` |

> ⭐ **Jangan pakai APK debug untuk produksi.** APK release = HTTPS only. APK debug hanya untuk testing di PC dev.

---

## 1. Pastikan Tablet di LAN yang Sama

```bash
# Dari PC di lokasi klien
ping -c 3 192.168.1.10        # IP server
```

Di tablet: **Settings → WiFi →** jaringan yang sama dengan server.

> Tablet harus punya **IP server yang tetap**. Kalau tablet dapat IP dari DHCP dan berubah-ubah, hubungi admin jaringan untuk reserve IP.

---

## 2. Install CA (WAJIB — langkah ini sering dilewatkan)

Self-signed certificate **tidak** dipercaya Android secara default. Tanpa CA terinstall, tablet akan error TLS meskipun server-nya sehat.

### 2a. Salin file CA ke tablet

- **USB cable** → salin `ticketing-ca.crt` ke internal storage
- atau **Google Drive / email** → unduh di tablet
- atau **ADB** (kalau tablet bisa kabel):
  ```bash
  adb push ticketing-ca.crt /sdcard/Download/
  ```

### 2b. Install di Android

```
Settings → Security → Encryption & credentials
        → Install a certificate → CA certificate
        → pilih ticketing-ca.crt dari Download
        → masukkan PIN → konfirmasi "Done"
```

> ⚠️ Android 7+ (API 24): setelah diinstall, CA **tidak otomatis dipakai**. Harus **diaktifkan manual**:
> ```
> Settings → Security → Encryption & credentials
>         → Trusted credentials → tab "User"
>         → pilih CA "Ticketing Wahana Onsite Root CA" → toggle ON
> ```
> Tab "User" biasanya tersembunyi — ketuk "Advanced"/scroll ke bawah.

### 2c. Verifikasi CA (WAJIB sebelum lanjut)

Buka **Chrome** di tablet:

```
https://<IP-SERVER>/
```

| Hasil | Arti | Tindakan |
|:--|:--|:--|
| 🔒 Gembok, tanpa warning | CA trusted ✅ | Lanjut ke §3 |
| ⚠️ "Your connection is not private" | CA belum aktif | Ulangi §2b (aktifkan di "Trusted credentials → User") |
| "ERR_CERT_DATE_INVALID" | Jam tablet salah | Set waktu & zona otomatis di Settings |

> ⭐ **Chrome harus bisa dibuka tanpa warning** — ini yang menjamin PWA & scan QR (kamera) bisa jalan. `getUserMedia` (kamera) HANYA jalan di *secure context* (HTTPS + trusted).

---

## 3. Install APK

```
1. Buka file APK di tablet (Files → Download → loket-release.apk / gate-release.apk)
2. Kalau muncul "App from unknown source" / "For your security, your phone is not allowed to install unknown apps":
   → Settings → Apps → Special app access → Install unknown apps
   → pilih aplikasi yang dipakai membuka file (Files / Chrome) → Allow
3. Install
4. Buka aplikasi
```

Verifikasi instalasi:

```bash
adb shell pm list packages | grep ticketing
# harus muncul: id.mdd.ticketing.loket  dan/atau  id.mdd.ticketing.gate
```

> **Release** = package ID tanpa `.debug`. Kalau muncul `.debug`, berarti APK yang terinstall adalah build debug — hapus dulu (`Settings → Apps → uninstall`).

---

## 4. Isi Konfigurasi (Layar Setup)

Saat pertama dibuka, aplikasi meminta:

| Field | Isi dengan |
|:--|:--|
| **Base URL / Server URL** | `https://<IP-SERVER>` — **WAJIB `https://`, tanpa slash di akhir** |
| **Kode Gate / Kode Terminal** | Kode numerik dari admin panel |
| **Kode Pairing / Code** | Kode pairing dari admin panel (berlaku 15 menit, sekali pakai) |
| **SN / Serial Number** | Serial number tablet (Settings → About, atau label fisik di belakang tablet) |

Tekan **Simpan / Pairing**.

### Kalau pairing gagal

| Gejala | Penyebab | Solusi |
|:--|:--|:--|
| "Kode pairing tidak valid" | Kode kedaluwarsa (15 menit) atau sudah dipakai | Minta kode baru dari admin |
| "Tidak bisa menghubungi server" | Base URL salah / CA belum trusted | Ulangi §2c, cek Base URL |
| "Device sudah terdaftar" | Tablet ini sudah pernah pairing | Hapus data app: `Settings → Apps → Loket → Clear data`, lalu pairing ulang dengan kode baru |
| SSL error | CA belum terinstall | Ulangi §2 |

---

## 5. Pairing Gate / Terminal di Admin Panel

Admin panel diakses dari PC browser:

```
https://<IP-SERVER>/admin
```

Langkah admin:
1. **Terminal** → buat terminal untuk lokasi klien (mis. "Loket Taman Kyai Langgeng - 01")
2. Terminal dapat **kode gate** (angka) + **kode pairing** (string, TTL 15 menit, sekali pakai)
3. Beri kode ke operator → operator pairing di tablet
4. Setelah pairing sukses, terminal **terhubung** (status hijau)

> Pairing menghasilkan **device token + shared key** yang disimpan app. Jangan pernah screenshot/salin token ini ke chat atau email.

---

## 6. Uji Fungsi (Acceptance per Tablet)

| # | Uji | Cara | ✅ |
|:-:|:--|:--|:-:|
| 1 | CA trusted | Chrome buka `https://IP-SERVER` tanpa warning | ⬜ |
| 2 | APK terinstall | Launcher ada, nama "Loket"/"Gate" (tanpa "DEBUG") | ⬜ |
| 3 | Setup success | Layar setup → pairing berhasil | ⬜ |
| 4 | Server terhubung | Layar utama tidak complaint koneksi | ⬜ |
| 5 | Reader detected | Status "Reader: siap" | ⬜ |
| 6 | Scan QR | Scan tiket contoh → data muncul | ⬜ |
| 7 | Validasi gate | Tiket valid → "LANGSUNG MASUK" | ⬜ |
| 8 | Double-scan ditolak | Scan tiket sama 2x → "SUDAH DIPAKAI" | ⬜ |
| 9 | Top-up loket | Top-up nominal → saldo bertambah | ⬜ |
| 10 | PWA installable | Browser → "Install app", ikon di home screen | ⬜ |

---

## 7. Peringatan Umum

| # | Peringatan | Arti |
|:-:|:--|:--|
| 1 | "Tidak bisa menghubungi server" | Server mati / IP berubah / CA belum trusted |
| 2 | "Tidak bisa menghubungi server" **saat top-up saja** | Server single-worker / macet → sudah diperbaiki di versi terbaru (multi-worker) |
| 3 | Error TLS | CA belum diinstall atau belum diaktifkan |
| 4 | "Reader: belum terdeteksi" | Reader USB belum ter-enumerate → cek kabel USB-A, jalankan ulang app |
| 5 | "Kartu tidak terdaftar" | Kartu ini belum didaftarkan → tekan "Daftarkan kartu ini" |

---

## 8. Troubleshooting Reader

| Gejala | Solusi |
|:--|:--|
| Reader tidak terdeteksi | Colok reader ke **USB-A** tablet. **Micro-USB harus dicabut** (dipakai hanya untuk charging/passthrough) — kalau Micro-USB masih tersambung, tablet jadi USB device (gadget mode) dan reader tidak jadi host ⇒ reader tidak ter-enumerate. |
| Reader terdeteksi tapi kartu tidak terbaca | Geser kartu, pastikan IC chip menghadap atas, coba bersihkan |
| "Kartu tidak terdaftar" | Perlu registrasi: tekan "Daftarkan kartu ini" (butuh operator dengan hak) |
| Android minta izin USB | Beri izin "Use USB" saat dialog muncul |

---

## 9. Uninstall / Reset

```bash
# Reset data app (pairing hilang, perlu pairing ulang)
adb shell pm clear id.mdd.ticketing.loket

# Uninstall
adb uninstall id.mdd.ticketing.loket
```

Setelah reset, pairing ulang perlu **kode pairing baru** dari admin.

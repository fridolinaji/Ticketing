# Hasil-F8-2f-Topup-Gagal-Server-Mati-Jaringan-Ganti-2026-12-20.md

## 1. Kronologi & Gejala

Aji (20 Des 2026, ~11:30 WIB):
> "aku sudah coba tap tombol daftarkan kartu ini dan sudah berhasil, tapi ketika ingin
> menyelesaikan top up masih error dengan keterangan 'tidak bisa menghubungi server'"

Posisi saat itu: **Aji tidak bisa terhubung ke tablet/device**.

## 2. Diagnosis — 3 Fakta Independen

### F1 — Kartu BERHASIL terdaftar ✅ (bukan bagian yang rusak)
```
Card::where('card_uid','DBA7FD9F')->first()
  id=14  merchant=1  balance=0  expiry=2027-12-19  type=3
  created_at = 2026-12-19 13:10:36
```
⇒ Alur "Daftarkan kartu ini" (K-C registrasi UID) **sukses**. Persona default
server (expiry +1 tahun, type 3) terisi benar.

### F2 — Server dev MATI ⇒ penyebab langsung error top-up
```
ss -ltn | grep 8010        → (kosong, tidak ada listener)
curl http://127.0.0.1:8010/     → 000 (connection refused)
curl http://192.168.1.24:8010/  → 000
ps aux | grep "artisan serve"   → (kosong)
```
Request **tidak pernah sampai** ke server ⇒ APK menampilkan "tidak bisa
menghubungi server".

**Timeline dari `laravel.log` + DB:**
| Waktu (19 Des) | Kejadian |
|:--|:--|
| 13:10:36 | Kartu DBA7FD9F terdaftar (server **hidup**) |
| 13:10:52 | Request **terakhir** yang tercatat di server |
| setelah itu | Server mati — **tidak ada** request lagi |
| 13:20:51 | mtime terakhir laravel.log (sesi dihentikan) |

**Kenapa mati?** `php artisan serve` = PHP built-in server **single-worker**,
dijalankan sebagai background process Hermes. Begitu proses itu berakhir
(sesi dihentikan / host restart), port 8010 **tidak pernah rise-up lagi**.
Tidak ada crash stack trace — `local.ERROR` terakhir masih 17 Des ⇒ **mati
bersih, bukan crash**.

### F3 — Jaringan WiFi BERUBAH total ⭐ (penyebab struktural)
```
SEBELUM (19 Des):  WiFi subnet 192.168.1.x   PC = 192.168.1.24   tablet = 192.168.1.49
SEKARANG (20 Des): WiFi subnet 192.168.0.x   PC = 192.168.0.111  tablet = ???
```
- SSID tetap **"Kontrak Nyeni"**, tapi router/subnet **berbeda**.
- `ping 192.168.1.49` → 100% packet loss; `connect 192.168.1.49:5555` →
  **No route to host**.
- Ping sweep seluruh `192.168.0.0/24` → **hanya gateway (192.168.0.1)** yang
  merespons ⇒ **tablet tidak ada di subnet baru**.
- PnP Windows: tidak ada device Android/ADB yang terpasang ⇒ tablet juga
  tidak tersambung via USB.

⇒ Tablet kemungkinan **mati / WiFi-nya disconnect / belum di-charge**, atau
masih tersambung ke access point lama yang tidak bisa dijangkau dari PC.

## 3. Akar masalah (berlapis)

| Lapis | Masalah | Status |
|:--|:--|:--|
| **L1** | Port 8010 **tidak diawasi supervisor** ⇒ server mati = pilot mati | ✅ FIXED |
| **L1b** | `artisan serve` **single-worker** ⇒ 1 request lambat memblokir semua | ✅ FIXED |
| **L2** | Base URL APK **hardcode IP** ⇒ ganti WiFi = APK tidak bisa connect | ✅ FIXED (NSC + helper) |
| **L3** | Tablet sedang offline (tidak bisa diuji end-to-end) | ⏳ **BUTUH AKI** |

### L1 — FIX: entry supervisor untuk port 8010
`~/bin/hermes-supervisor.sh` sudah punya `ticketing-web` di port **8137**,
tapi **tidak ada** entry untuk **8010** (port pilot tablet).

```bash
SERVICES[ticketing-dev-8010]="8010|ticketing|cd /home/hype_amd/workspace/ticketing-wahana/backend && /home/hype_amd/.local/bin/php artisan serve --host=0.0.0.0 --port=8010"
```

**Crash test (bukti auto-recovery):**
```
kill -TERM <PID 3837>          → port 8010 kosong
tunggu 40 detik                → PID baru 3927 LISTEN 0.0.0.0:8010
supervisor log: [ticketing-dev-8010] DOWN (port 8010) — restarting
                [ticketing-dev-8010] Recovery SUCCESS
probe: http://127.0.0.1:8010/ → 302 ✅
```

### L1b — FIX tambahan: MULTI-WORKER (20 Des 2026)
`artisan serve` tanpa `PHP_CLI_SERVER_WORKERS` = **single worker**. Warning
resmi Laravel saat start:
```
WARN  Unable to respect the `PHP_CLI_SERVER_WORKERS` environment variable
      without the `--no-reload` flag. Only creating a single server.
```
⇒ **1 request lambat/menggantung (mis. topup yang hold lock DB) ⇒ SEMUA
request lain ikut macet** ⇒ tablet dapat "tidak bisa menghubungi server"
padahal server-nya hidup. Ini sebab kedua (setelah server mati total).

Fix di entry supervisor:
```bash
PHP_CLI_SERVER_WORKERS=4 /home/hype_amd/.local/bin/php artisan serve \
  --host=0.0.0.0 --port=8010 --no-reload
```
`--no-reload` WAJIB (tanpa itu env var diabaikan) — sekaligus hemat RAM
(tanpa file watcher).

**Bukti multi-worker aktif & berguna:**
```
ss -ltnp | grep :8010 → 5 PID: master 6664 (child supervisor 6659) + 4 worker
Uji 8 request paralel      → semua 200, wall 0.31s, slowest 0.30s
Uji 5 request berat + 1 normal → request NORMAL jawab HTTP 200 dalam 0.04s
                                  (single-worker would've waited ~1s+)
Health probe GET /        → 302 ✅
opcache.validate_timestamps=On, revalidate_freq=2 → perubahan kode tetap
                            ter-pick-up tanpa perlu restart server
```

### L2 — FIX: whitelist NSC + helper update Base URL
`device-apps/loket/src/debug/res/xml/network_security_config.xml` +
`device-apps/gate/src/debug/res/xml/network_security_config.xml`:
- Tambah `192.168.0.111` (IP baru) — tetap menyimpan `192.168.1.24` (IP lama).
- ⚠️ Release build **tidak** punya file ini ⇒ **tetap HTTPS-only** (hard rule #10).

Helper baru: `device-apps/tools/patch_loket_base_url.py`
```bash
python3 device-apps/tools/patch_loket_base_url.py 192.168.0.111:8010
```
Patch protobuf binary-safe di DataStore (field wiretype-2), baca-balik
identik byte-per-byte, **tidak pernah mencetak secret**.

## 4. Verifikasi Flow Top-Up (server-side, tanpa tablet)

Karena tablet offline, flow top-up diverifikasi **langsung ke server** dengan
kredensial device + terminal + kartu nyata:

```bash
# device token dari backend/.env (nilai tidak dicetak)
TOKEN=<SEED_DEVICE_TOKEN>
MID=taman-kyai-langgeng
TID=pos-taman-kyai-langgeng-1-0051
CARD=DBA7FD9F
```

| Endpoint | Hasil |
|:--|:--|
| `POST /api/v1/topup-amount-list` | HTTP **200** — `amounts: [50000,100000,150000,200000]` |
| `POST /api/v1/card-validation` | HTTP **200** — `is_exists: true`, `card_balance: 0` |
| `POST /api/v1/topup-inquiry` | HTTP **200** — `approval_code: APCWQ6LL29F43JM9`, `reff_no: 79`, `prev_balance: 0` |
| `POST /api/v1/topup-confirm` | HTTP **200** — `last_balance: 50000` |

**Dampak di DB (satu transaksi top-up Rp50.000 pada kartu DBA7FD9F):**
```
cards.balance_cached : 0 → 50000
card_transactions    : id=26 type=topup amount=50000 reff=79
topup_intents        : id=79 status=confirmed (tidak ada yang menggantung)
```

⇒ **Alur top-up proven bekerja.** Error Aji murni karena server mati, bukan
karena logika top-up.

⚠️ Catatan: `TopupInquiryRequest` **sudah** membawa `tid`+`username` ⇒
endpoint top-up tidak terkena bug 401 yang sama seperti `card-validation`.

## 5. Number Verified

| Item | Nilai |
|:--|:--|
| Server | `0.0.0.0:8010` (LISTEN), PID diawasi supervisor |
| Root probe | HTTP 302 |
| Firewall | `ticketing-dev-8010` — inbound TCP 8010, `RemoteAddress LocalSubnet` (auto-ikut subnet baru) |
| Device test | 313 tests (loket 56 + shared 195 + gate 62), **0 failure / 0 error** |
| Release APK | **tanpa** network_security_config ⇒ HTTPS-only ✅ |
| Debug APK | SHA-256 `594841a8fd3291c6d4425526a00390f8d0fd0e551e3d3c009300ca5af09cd08a` (loket) · `e027e001474344ec90ea6c31c402955e9cff2c48b58193f1006ec60632637250` (gate) |

## 6. Yang MASIH perlu aksi fisik Aji

1. **Colok Micro-USB tablet ke PC** (atau pastikan tablet nyala & WiFi
   menyambung ke "Kontrak Nyeni" subnet 192.168.0.x).
2. Saya: `adb tcpip 5555` → `connect` → install APK baru → patch Base URL
   → `adb reverse` (opsional).
3. Aji tap kartu → top up → **verifikasi approval code & saldo naik**.

## 7. Pelajaran (untuk runbook berikutnya)

1. ⭐ **Port pilot WAJIB ada di supervisor.** Port yang tidak diawasi =
   satu-satunya titik kegagalan yang menewaskan seluruh pilot.
2. ⭐ **Jangan hardcode IP LAN di APK pilot.** Ganti WiFi/router = pilot mati.
   Sediakan: (a) whitelist NSC contain beberapa IP, (b) helper update Base URL,
   (c) opsi `adb reverse` + `127.0.0.1` (Base URL tidak pernah berubah).
3. ⭐ **`php artisan serve` single-worker & fragile** — selalu supervision
   **DAN** pakai `PHP_CLI_SERVER_WORKERS=4 --no-reload` (bukan cuma 1 worker).
4. ⭐ **Verifikasi flow lewat server bisa jadi backup** saat device offline:
   kredensial device + terminal + kartu nyata cukup untuk membuktikan alur.

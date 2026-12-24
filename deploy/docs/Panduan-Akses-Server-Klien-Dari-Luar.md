# Akses Server Klien dari Luar Jaringan (Tailscale)

Dokumen ini **internal** (bukan untuk paket klien).
Tujuannya: accessing server Ticketing Wahana milik klien **dari luar jaringan
klien** (dari rumah, dari luar kota) dengan HTTPS yang **valid** dan **tanpa
mengubah konfigurasi server produksi**.

---

## 1. Kenapa butuh cara ini

Server Ticketing Wahana berdiri **di dalam LAN klien**:

| Fakta | Nilai |
|:--|:--|
| IP LAN server | `192.168.2.8` (prefix /24, interface Ethernet 2) |
| IP kedua di NIC yang sama | `192.168.3.100` — **tidak merespons**, jangan dipakai |
| Tailscale IP server | `100.126.73.43` |
| DNS internal klien | `ticketing.onsite.local` |
| Tailnet server | `tklmagelang2027` (`tail1ddce4.ts.net`) — **tailnet berbeda** dari mesin kita (`fridolinaji@gmail.com` / `tailb010c9.ts.net`) |

Karena `192.168.2.8` = **IP privat**, server **tidak bisa** dijangkau dari
internet publik. `merchant.dolanapp.com` / `admin.dolanapp.com` adalah
**aplikasi Dolan yang sudah ada**, bukan aplikasi ticketing kita — jangan
disamakan.

## 2. Solusi yang dipakai: nama DNS yang ada di SAN + Tailscale

Sertifikat server (diterbitkan CA privat **Ticketing Wahana Local CA**)
memuat SAN berikut:

```
IP Address=192.168.2.8, IP Address=127.0.0.1,
DNS Name=localhost, DNS Name=ticketing.onsite.local, DNS Name=WIN-0TT3GEQP005
```

⇒ `ticketing.onsite.local` **sudah cocok** dengan sertifikat ⇒ cukup
mengarahkan nama itu ke IP Tailscale server. **Server produksi tidak perlu
disentuh sama sekali.**

### Langkah (sudah dilakukan di mesin ini)

| # | Langkah | Perintah / lokasi | Status |
|:-:|:--|:--|:--|
| 1 | Pasang CA privat ke trust store Windows (per-user, tanpa admin) | `certutil -user -addstore Root ca.crt` | ✅ `CN=Ticketing Wahana Local CA`, thumbprint `AC8D374250CAF72617D3562A7065D2AF748085A1` |
| 2 | Tambah 1 baris di `C:\Windows\System32\drivers\etc\hosts` | `100.126.73.43<TAB>ticketing.onsite.local` | ✅ (backup: `hosts.bak-ticketing-<timestamp>`) |
| 3 | Nonaktifkan pemeriksaan revocation untuk user ini | `HKCU\SOFTWARE\Microsoft\SystemCertificates\ChainEngine\Config` → `ChainRevocation=0`, `RevocationNotifications=0` | ✅ |
| 4 | Verifikasi dari Windows | `curl --ssl-no-revoke https://ticketing.onsite.local/api/health` → **200** | ✅ |

Skrip siap pakai (butuh admin **satu kali**, UAC):
`C:\Users\<user>\Desktop\Aktifkan-Akses-Server-Klien.bat`
(idempoten; membuat backup `hosts` otomatis; menulis hasil ke
`Desktop\akses-server-klien-hasil.txt`).

## 3. Cara pakai

| Kebutuhan | Alamat |
|:--|:--|
| Panel admin (browser) | `https://ticketing.onsite.local/` |
| Health check | `https://ticketing.onsite.local/api/health` |
| Dari dalam LAN klien | `https://192.168.2.8/` |

Sudah dibuktikan: **Chrome di Windows** memuat halaman login
(`Masuk · Ticketing Wahana`) **tanpa peringatan sertifikat** ✔

## 4. Jebakan yang sudah ditemukan

| Jebakan | Gejala | Solusi |
|:--|:--|:--|
| **Subnet route Tailscale tidak berguna** | Node server ada di **tailnet lain** (device sharing) ⇒ route `192.168.2.0/24` **tidak** terbawa ke tailnet kita | Pakai DNS name + `hosts` |
| **CA privat tanpa CRL** | `curl.exe` (schannel) gagal: `CRYPT_E_NO_REVOCATION_CHECK` | `curl --ssl-no-revoke`, atau `ChainRevocation=0` di registry |
| **Port 8080 = jalan buntu untuk UI** | `http://192.168.2.8:8080/` → **301 ke `https://192.168.2.8:8080/`** tapi port 8080 **tidak punya listener TLS** ⇒ handshake gagal | Jangan pakai HTTP untuk UI; pakai HTTPS 443 |
| **`nslookup` bukan uji resolve** | `nslookup` selalu ke DNS server, **tidak** membaca `hosts` | Pakai `ping`/`curl` untuk uji resolve |
| **Halaman login jalan buntu** | `https://ticketing.onsite.local/` → **302 ke `/dashboard`** (belum login) | Buka `/login` |

## 5. Jalur alternatif tanpa `hosts` (kalau `hosts` tidak boleh diubah)

SSH tunnel — nama `localhost` **juga ada di SAN** ⇒ sertifikat tetap valid:

```bash
ssh -N -L 9443:192.168.2.8:443 xr@100.126.73.43
# lalu buka: https://localhost:9443/
```

Sudah diuji: `https://localhost:9443/api/health` → **200**, TLS valid ✔
(Catatan: butuh autentikasi; tanpa key ⇒ password tiap mulai.)

## 6. Pemeriksaan cepat (read-only)

```bash
# dari mesin yang sudah Tailscale:
curl -sS --cacert ca.crt https://ticketing.onsite.local/api/health
# dari Windows:
curl -sS --ssl-no-revoke https://ticketing.onsite.local/api/health
```

Status server saat dokumen ini dibuat (23 Des 2026): IIS site `Ticketing`
**Started**, binding `http/*:8080:` + `https/*:443:`, http.sys SSL di
`0.0.0.0:443` + `192.168.2.8:443`, firewall inbound 443 **Allow** (Any),
`/api/health` → **200**.

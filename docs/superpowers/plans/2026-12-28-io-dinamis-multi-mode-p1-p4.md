# Plan — P1–P4: I/O Dinamis Multi-Mode + Profil Server (Reader & Palang)

> **Tanggal:** 28 Des 2026 · **Status:** 🔄 **DIEKSEKUSI** (disetujui Aji 28 Des 2026)
> **Design:** `docs/superpowers/specs/2026-12-28-io-dinamis-multi-mode-profil-server.md`
> **Tujuan:** palang **sustain di segala kondisi** & reader benar-benar dinamis —
> **tanpa** perangkat Gate asli.

---

## P1 — Fondasi: profil I/O + simulator + transport nyata

| # | Task | File | Status |
|:-:|:--|:--|:-:|
| 1.1 | Model profil I/O (kotlinx.serialization, whitelist & default aman) | `shared/.../gate/hardware/IoProfile.kt` | ✅ |
| 1.2 | Test profil (12 skenario: JSON rusak, field asing, channel, baud, tcp/serial) | `shared/src/test/.../IoProfileTest.kt` | ✅ |
| 1.3 | Transport palang **TCP** (kanal abstrak ⇒ uji JVM tanpa jaringan) | `shared/.../gate/hardware/TcpBarrierTransport.kt` | ✅ |
| 1.4 | Test transport TCP (respons, multi-perintah, timeout, exception) | `shared/src/test/.../TcpBarrierTransportTest.kt` | ✅ |
| 1.5 | Transport palang **serial** (platform API MediaTek → file I/O mentah) | `shared/.../gate/hardware/SerialBarrierTransport.kt` | ✅ |
| 1.6 | **Discovery port serial** + pabrik kandidat (profil → vendor → discovery) | `shared/.../gate/hardware/BarrierTransportFactory.kt` | ✅ |
| 1.7 | Test discovery & pabrik (urutan, exclude, node reader, default vendor) | `shared/src/test/.../BarrierTransportFactoryTest.kt` | ✅ |
| 1.8 | ⭐ **Simulator palang** (relay4, TCP + pty, skenario diam/tunda, jejak JSONL) | `tools/barrier-sim/palang_sim.py` | ✅ |
| 1.9 | **Server**: tabel `terminal_io_profiles` + model + whitelist + `io_profile` di `gate/sync` + simpan dari admin | `backend/...` | ✅ |
| 1.10 | **App**: `TerminalData.io_profile` + `ioProfileSetter` + pasang transport palang (`transportFactory`) | `shared/.../GateDtos.kt`, `gate/MainActivity.kt` | ✅ |

## P2 — Reader multi-mode (akar "Kode 5" di klien)

| # | Task | File | Status |
|:-:|:--|:--|:-:|
| 2.1 | ⭐ Kandidat pembuka reader **multi-mode** (profil → USB auto-pick → USB VID:PID → **COM/board** → hint vendor) | `card-reader-vendor/.../ReaderOpenCandidates.kt` | ✅ |
| 2.2 | Test kandidat (mode COM selalu ada, profil didahulukan, dedup, normalisasi) | `card-reader-vendor/src/test/.../ReaderOpenCandidatesTest.kt` | ✅ |
| 2.3 | Engine: `ensureReaderOpen()` mencoba semua mode; log mode aktif | `card-reader-vendor/.../MddNativeEngine.kt` | ✅ |
| 2.4 | Pemegang profil reader (dari server) | `card-reader-vendor/.../ReaderProfileHolder.kt` | ✅ |
| 2.5 | ⭐ **APK diagnostik mencoba mode `COM`** (node `/dev/dc_*`) ⇒ bukti lapangan | `gate-diagnostic/.../DeviceProbe.kt`, `DiagnosticReport.kt` | ✅ |

## P3 — Runtime: multi-kandidat, fail-closed, manual, audit

| # | Task | File | Status |
|:-:|:--|:--|:-:|
| 3.1 | `AutoBarrierTransport` dipakai ⇒ kandidat runtime + cooldown 30 detik + probe fail-safe (tutup relay) | `shared/.../AutoBarrierTransport.kt` (dipakai) | ✅ |
| 3.2 | Probe memakai `expect_close` dari profil kalau ada | `shared/.../BarrierTransportFactory.kt` | ✅ |
| 3.3 | Node reader dikecualikan dari kandidat palang | `gate/MainActivity.kt` | ✅ |
| 3.4 | Banner operator "palang belum terkonfigurasi" (✅) + tombol buka manual + audit | 🟡 banner ✅ · buka manual + audit ⏳ |

## P4 — Bukti & rilis

| # | Task | Status |
|:-:|:--|:-:|
| 4.1 | Jalankan simulator + Gate di tablet ⇒ **palang benar-benar terbuka** (jejak `*OUT1ON#`) | ⏳ **TERBLOKIR: tablet T2mini offline** (Wi-Fi down 28 Des 20:20) |
| 4.2 | Skenario gagal: palang diam ⇒ refund otomatis (fail-closed) | ⏳ |
| 4.3 | Build **release 0.3.4** + bundel + checksum | ⏳ |
| 4.4 | Dokumentasi + mirror vault | ⏳ |

---

## Verifikasi P1 (sudah)

```
$ python3 tools/barrier-sim/palang_sim.py --tcp-port 19911 --log sim.log
{"event":"listening","transport":"tcp","port":19911}
{"event":"command","command":"*OUT1ON#","response":"OUTPUT ON OK","channels":{"1":true,...}}
{"event":"command","command":"*OUT1OFF#","response":"OUTPUT OFF OK","channels":{"1":false,...}}
{"event":"command","command":"*TRIG1#","response":"TRIGGER OK"}
```

## Konfigurasi uji lokal (DB test, produksi tidak disentuh)

`terminal_io_profiles` untuk GATE01 (terminal 6):
```json
{"reader":{"mode":"auto_usb","baud":115200},
 "barrier":{"media":"tcp","host":"192.168.1.33","port":"19911","channel":1,
            "open_hold_ms":5000,"timeout_ms":1200}}
```


---

## Status P1–P3 (28 Des 2026, commit `60987ab`)

**Sudah terbukti:**
- Simulator palang: `*OUT1ON#` → `OUTPUT ON OK` (channel terlacak, jejak JSONL).
- Rantai palang **end-to-end di JVM** terhadap server TCP sungguhan
  (`BarrierChainEndToEndTest`, 3 test): buka → `OUTPUT ON OK`, tutup →
  `OUTPUT OFF OK`, server diam → `null` ⇒ gagal (fail-closed).
- Profil I/O server: whitelist + clamp + default aman; 7/7 test backend hijau.
- Reader multi-mode: `ReaderOpenCandidates` (profil → USB auto-pick → USB
  VID:PID → **COM/board** → hint vendor) + `ReaderProfileHolder`.
- APK diagnostik mencoba mode `COM` (node `/dev/dc_*`) ⇒ bukti lapangan.

**Test total:** 396 test/varian device (0 fail) + 7 backend.

**TERBLOKIR (menunggu perangkat):** tablet T2mini offline (Wi-Fi down) ⇒ uji
P4 di perangkat (bukti `*OUT1ON#` dari Gate ke simulator) belum bisa dijalankan.
Server lokal (8000/8010) + simulator (19911) sudah hidup dan siap.

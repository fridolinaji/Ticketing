# Plan F8.2b — USB Host Transport untuk Reader DECARD (Bridge)

> Tanggal: 26 Nov 2026 · butuh hardware: ⚠️ **YA** (reader + kartu) · device: SUNMI D2 Mini
> : F8.1 (stub JNI ✅), F8.4 (server ✅), `Hasil-F8-2a-Reader-DECARD-Live.md`

## 0. Konteks — kenapa plan ini muncul

Reader DECARD `257B:A001` **terbukti live** di D2 Mini:
- enumerate `/dev/bus/usb/001/00X` (bulk 32B IN/OUT + interrupt 8B)
- SN terbaca: `8N.TD0BB00UB.0104.DC4.SVN173.190730`
- engine MIFARE vendor: `onSuccessInitEngine()`

⭐ **Tapi**: reader itu di-claim **vendor app `com.mdd.dolan_tablet`**, yang butuh
**login** dulu sebelum bisa scan (`usb count = 0` di halaman login "dolan").
Kita **tidak boleh** bergantung pada vendor app di device produksi.

⇒ Bridge kita harus **claim reader sendiri** lewat Android USB Host API.

## 1. Temuan arsitektur yang mengubah desain

| Temuan | Dampak |
|:--|:--|
| `VendorReaderBridge` masih **interface** | Perlu implementasi konkret |
| `VendorNative.kt` sudah punya **semua signature JNI** | Tidak perlu tebak API native |
| ⭐ JNI `libnative-lib.so` sudah punya `findCardJNI`, `mifareAuthJNI`, `mifareReadBlockJNI`, `mifareWriteBlockJNI`, `getMKey` | Kita **tidak** perlu reimplementasi framing D8 → **Opsi B1 tetap benar** |
| ⭐ JNI butuh **Context + USB device** dari vendor SDK (`loadLibraryJNI(context, i, ...)`) | Kita butuh pass USB device ke native |
| Vendor app scan `usb count = 0` saat belum login | Konfirmasi: **permission USB harus di-grant** ke app kita |

## 2. Deliverable

| # | Item | Keterangan |
|:-:|:--|:--|
| 1 | `UsbHostReader` — Android `UsbManager` bulk transfer | transport untuk reader DECARD |
| 2 | `VendorUsbReaderBridge` — implementasi `VendorReaderBridge` | bridge JNI + transport USB |
| 3 | Permission USB di `bridge` manifest | `uses-feature usb.host` + DeviceFilter `257B:A001` |
| 4 | `UsbPermissionHelper` — runtime request permission | grant via dialog |
| 5 | Test unit (transport mocked) | TDD |
| 6 | E2E di device: SN + UID kartu | butuh kartu fisik |

## 3. Aturan keras

1. ⭐ **Semua library vendor TIDAK BOLEH keluar dari modul `card-reader-vendor`.**
   Modul `bridge` hanya boleh bicara `CardReader` interface milik kita.
2. ⭐ **Permission fail-closed** — tanpa permission USB, operation menolak.
3. ⭐ **Jangan sampai reader底层 blocking** — timeout wajib di setiap transfer
   (reader bisa wedged → `adbd` hang, kejadian nyata 26 Nov 2026).
4. **Jangan sentuh** `MifareCardSession` — itu sudah ter-lock parity PHP.
5. Uangnya integer, TZ Asia/Jakarta.

## 4. Task (TDD)

| # | Task | Test |
|:-:|:--|:--|
| T1 | `UsbHostTransport` — open/close, bulk in/out, timeout | unit (mock `UsbDeviceConnection`) |
| T2 | `VendorUsbReaderBridge` — map `VendorReaderBridge` → USB + JNI | unit (mock transport + native) |
| T3 | Manifest: `usb.host` feature + DeviceFilter | manifest merge check |
| T4 | `UsbPermissionHelper` — request permission + device filter match | unit |
| T5 | Build APK + install ke D2 Mini | ⭐ E2E |
| T6 | E2E: SN reader + UID kartu | ⭐ butuh kartu |
| T7 | Integrasi ke `CardService` (bridge) | integration |

## 5. Definition of Done

- [ ] APK bridge terinstall di D2 Mini
- [ ] Bridge claim reader **tanpa** vendor app
- [ ] SN reader terbaca lewat bridge
- [ ] UID kartu terbaca
- [ ] `php artisan test` tetap hijau (623/2420)
- [ ] device suite tetap hijau (386)

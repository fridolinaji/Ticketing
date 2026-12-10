# Task 8 — Aktivasi Kartu via NATIVE Vendor (pengganti `dc_write_hex`)

> **Status:** ✅ **SELESAI** (Task 8.1–8.5, 10 Des 2026) — regression device
> **486 test / 0 failure** (+13 test baru). APK ter-build & ter-install;
> verifikasi lapangan native **menunggu kartu `2BD2FA9E` di reader**.
> **Konteks:** Task 1–6 ✅ · Task 7 🟡 (Bug #1 ✅, Bug #2 ⛔) · dokumen induk:
> `2026-12-10-fix-registrasi-kartu-dan-saldo-ui.md`.
>
> **⭐ Akar bug (terbukti 2× di hardware, 10 Des 2026):**
> `dc_write_hex` ke blok 12 **GAGAL `FFFF` di SEMUA kartu** — termasuk kartu
> venue `CB77F59F` yang top-up native-nya **berhasil**. Auth key A LOLOS,
> access bits "DIIZINKAN", tapi write no-op byte-identik tetap FFFF.
> ⇒ `ValueBlockActivator` (internal) **tidak pernah bisa mengaktifkan kartu**.
> ⇒ Aktivasi WAJIB lewat **native vendor**.

---

## Tujuan

`POST /api/v1/card/register` (server) **tidak boleh** jalan sebelum kartu
benar-benar aktif di sisi fisik. Saat ini aktivasi fisik gagal ⇒ registrasi
server **tidak pernah** boleh terjadi. Setelah Task 8:

1. Kartu baru (persona vendor, `2BD2FA9E`) bisa **diaktifkan via native**.
2. Registrasi server tetap **fail-closed**: aktivasi native GAGAL ⇒ server
   **tidak** disentuh.
3. Kartu **sudah aktif** (`CB77F59F`) ⇒ **tidak ditulis** (idempoten).

---

## Keputusan Desain

| Aspect | Keputusan | Alasan |
|:--|:--|:--|
| **Who writes** | **Native vendor** (`mddTicketingSetPerso`) | `dc_write_hex` terbukti buntu di semua kartu |
| **Urutan** | native dulu → **hanya kalau sukses** → server | fail-closed, sama seperti top-up |
| **Kartu sudah aktif** | **tidak ditulis** (MAC valid + counter ≠ 0xFF) | idempoten; kartu circulating utuh |
| **Sumber native** | `MddNativeEngine` + `VendorPayloadResolver` (venue payload, **tanpa forge**) | forge MDD_WK ⇒ `0x5001` (skill §A.2) |
| **Fallback** | `ValueBlockActivator` **tetap ada** tapi **tidak lagi jadi jalur utama** |Ia tetap berguna untuk kartu yang value block-nya kosong & key internal berlaku |
| **MAC read** | dual-endian (BE + LE) | venue LE, persona vendor BE (Task 4) |

⭐ **Penting — yang TIDAK berubah:** urutan fail-closed "kartu dulu, server
susul" dan verifikasi read-back fisik. Native **sukses tanpa read-back yang
cocok** ⇒ dianggap GAGAL.

---

## Kontrak Native (dari korpus vendor `MifareTicketingV2.postPersoCardPOSTask`)

```
findCard → getCardType → getCardInfoNative → getRegDB → checkHostValidation
→ mddTicketingSetPerso(name, regDb, cSessionId, cardExpDelta, version, deposit, minBalance, out)
→ mddTicketingSetCardType(3)
```

Binding native sudah tersedia:
`mddMoneyLib.kt` (`mddTicketingSetPerso`, `mddTicketingSetCardType`,
`mddTicketingValidateKeyJNI`), `MddNativeEngine` (`openVendorSession`,
`activateLibrary`, `withMddLib`, `readCard`), `VendorPayloadResolver`
(resolve payload venue). Contoh implementasi lengkap: `VendorPostPersoProbe`.

---

## Task List (TDD, bite-sized)

### Task 8.1 — `NativeCardActivator` (interface-level, pure logic) 🟢
**File baru:** `device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/NativeCardActivator.kt`
**Test baru:** `.../shared/src/test/.../card/NativeCardActivatorTest.kt`

- [ ] **RED** — test: MAC valid (BE) + counter `0xFF` + saldo `0` ⇒ **aktivasi
      sukses, TIDAK menulis**.
- [ ] **RED** — test: MAC valid (LE) + counter `0x05` + saldo `50.000` ⇒
      **sudah aktif** ⇒ sukses, **TIDAK menulis**.
- [ ] **RED** — test: native GAGAL ⇒ `activate()` = **false**.
- [ ] **GREEN** — implementasi `NativeCardActivator` yang:
      1. baca value block + klasifikasi (reuse `ValueBlockCrc` + aturan
         `isUnusedValueBlock`),
      2. **kartu sudah aktif** ⇒ `true` tanpa menulis,
      3. **kartu belum aktif** ⇒ panggil port native `activateNative()`,
      4. native sukses ⇒ **read-back** & cocokkan ⇒ `true`, kalau tidak ⇒ `false`.
- [ ] **GREEN** — `activate()` **tidak pernah** melempar exception (fail-closed
      jadi `false` + log).

**Port native (agar pure & testable):**
```kotlin
interface NativeActivationPort {
    /** @return true kalau native benar-benar menulis kartu. */
    fun activateNative(cardNumber: String): Boolean
    /** Baca balik value block setelah tulis; null kalau gagal/tidak terbaca. */
    fun readValueBlock(): ByteArray?
}
```

### Task 8.2 — Port native ke `MddNativeEngine` 🟡
**File baru:** `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/MddNativeActivationPort.kt`

- [ ] `activateNative()`:
      1. `activateLibrary()`
      2. `openVendorSession(payload venue)` (**tanpa forge**) ⇒ `ok`?
      3. `readCard()` ⇒ UID terbaca?
      4. `mddTicketingSetPerso(...)` ⇒ ok?
      5. `mddTicketingSetCardType(3)`
      6. **read-back** value block + UID
- [ ] **Gagal di langkah mana pun ⇒ `false`** (tidak melempar lewat boundary JNI).
- [ ] **Tidak ada** forge `MDD_WK` di jalur ini (skill §A.2).

### Task 8.3 — Wiring produksi 🟡
**File:** `device-apps/bridge/src/main/java/id/mdd/ticketing/bridge/card/CardService.kt`

- [ ] `CardService` menerima `nativeActivationPort: NativeActivationPort?`.
- [ ] `activator` jadi **komposisi**: kalau port native tersedia ⇒
      `NativeCardActivator`; kalau tidak ⇒ `ValueBlockActivator` (fallback).
- [ ] `MainActivity`/`CardServiceFactory` mengoper port native.

### Task 8.4 — Test integrasi LOKET 🟢
**File:** `device-apps/loket/src/test/.../LoketCardCoordinatorTest.kt` (atau baru)

- [ ] **RED** — aktivasi native GAGAL ⇒ **server TIDAK dipanggil**
      (=`POST /api/v1/card/register` tidak terjadi).
- [ ] **RED** — aktivasi native SUKSES ⇒ server dipanggil **tepat 1×**.
- [ ] **GREEN** — wiring di `LoketCardCoordinator` (tidak ubah urutan).

### Task 8.5 — Regression + build + install 🟡

- [ ] `:shared:testDebugUnitTest` hijau
- [ ] `:loket:testDebugUnitTest` hijau
- [ ] `:bridge:testDebugUnitTest` hijau (guardrail checksum! `shared/card/*.kt`
      berubah ⇒ update checksum **di file test** + komentar alasan)
- [ ] `:card-reader-vendor:testDebugUnitTest` hijau
- [ ] Total test **≥ baseline** (473), failures = 0
- [ ] `:loket:assembleDebug` sukses → `adb install -r` sukses

### Task 8.6 — Verifikasi lapangan 🟡
**Butuh kartu `2BD2FA9E` di reader** (kartu persona vendor).

- [ ] APK terpasang ⇒ UI "Kunci perangkat: OK"
- [ ] Tap kartu ⇒ `ValueBlockActivator`/native classification benar
- [ ] Tap "Daftarkan kartu ini" ⇒ native `SetPerso` **OK**
- [ ] **Read-back**: value block valid (MAC BE), counter/saldo sesuai
- [ ] `POST /api/v1/card/register` **200**
- [ ] DB: kartu terdaftar, `balance_cached = 0`
- [ ] ⚠️ **TIDAK** top-up / deduct (GATE deduct tetap suspended)

---

## Risiko & Mitigasi

| Risiko | Mitigasi |
|:--|:--|
| Native `SetPerso` butuh **card type 2** (kartu persona) | probe log `cardType`; kalau ≠ 2 ⇒ laporkan, jangan paksa |
| `SetPerso` mengubah **persona/expiry** kartu | itu memang tujuan "aktivasi" (binding ke produk); tetap **read-back** expiry & regDb setelah tulis |
| Native crash (`jmethodID was NULL`) | `openVendorSession` **tepat sekali** per operasi (skill §A.1) |
| `MDD_WK` salah ⇒ `0x5001` | pakai payload venue apa adanya, **tanpa forge** (skill §A.2) |
| Guardrail checksum `SharedCodeIntegrityTest` | update checksum **conscious** + komentar alasan |
| Test stylus | `SharedCodeIntegrityTest` **hijack** solver |

---

## Definition of Done

- [ ] Task 8.1–8.5 hijau, tercommit
- [ ] Task 8.6 terverifikasi di hardware **dengan bukti log + dump + DB**
- [ ] Tidak ada saldo uji tertinggal di server/kartu
- [ ] Vault + skill ter-update
- [ ] Klaim jujur: jika Task 8.6 belum jalan ⇒ sebut **belum terverifikasi**

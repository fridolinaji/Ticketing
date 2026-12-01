package id.mdd.ticketing.cardreadervendor

import id.mdd.ticketing.shared.card.CardActivator
import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.CardTech

/**
 * ⭐⭐⭐ ADAPTER KARTU BERBASIS ENGINE MDD (`libmdd-lib.so`).
 *
 * ⭐⭐⭐ MENGAPA ADAPTER INI (hasil RE 30 Nov 2026, tablet SUNMI T2mini)
 * ------------------------------------------------------------------------
 * Dua jalur lama **tidak bisa dipakai** di perangkat ini:
 *
 * 1. `findCardJNI` (`libnative-lib.so`) → **crash** `jmethodID was NULL`.
 *    Backtrace: `findCardJNI` → `isContactlessAvailable` → `CallObjectMethodV`.
 *    `isContactlessAvailable` mencari method (`getSelectedDriver`,
 *    `loadSelectedDriver`, `getMk`, `getMc`, `getWk`, ...) yang **tidak ada**
 *    di `halDriver` ⇒ `GetMethodID` NULL ⇒ crash.
 *
 * 2. `enableReaderMode` (NFC built-in) → `isReaderOptionSupported = false` di
 *    ROM T2mini, dan controller-nya dikonfigurasi smartcard/eSE
 *    (`persist.nfc.smartcard.config = [SIM1,eSE1]`) sehingga tidak pernah
 *    polling MIFARE.
 *
 * ⭐ TAPI `libmdd-lib.so` menyediakan **engine ticketing mandiri** yang
 * **tidak** butuh `findCardJNI` dan **tidak** `FindClass` ke class aplikasi
 * kita. API-nya persis flow Aji minta:
 *
 * - registrasi kartu → `mddTicketingActivate`
 * - top up di loket → `mddTicketingBalanceTopupJNI`
 * - baca + potong di gate → `mddTicketingIsMyCardJNI` + `mddTicketingDeductJNI`
 *
 * ⭐⭐ **Pemisahan tanggung jawab tetap berlaku:** kelas ini hanya
 * menjembatani I/O vendor ke interface `CardReader` milik kita. Seluruh
 * logika value block, counter, MAC, dan alur gate/loket tetap di `:shared`.
 *
 * ⚠️ **Tidak ada nilai kunci, saldo, atau UID yang dicetak** ke log.
 */
class MddCardReader(
    private val engine: MddEngine,
) : CardReader, CardActivator {

    /**
     * ⭐⭐ Aktifkan kartu (binding ke produk) via engine vendor.
     *
     * Delegasi ke [MddEngine.activateCard] — `mddTicketingActivate()`.
     */
    override fun activate(): Boolean = engine.activateCard()

    override fun findCard(timeoutMs: Int): CardHandle? {
        val card = engine.readCard(timeoutMs) ?: return null
        return CardHandle(uid = card.uid, tech = CardTech.MIFARE_CLASSIC)
    }

    override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean =
        engine.authenticateSector(sector, key)

    override fun readBlock(handle: CardHandle, block: Int): ByteArray =
        engine.readBlock(block)

    override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean =
        engine.writeBlock(block, data)

    override fun isPresent(handle: CardHandle): Boolean = engine.isCardPresent()
}

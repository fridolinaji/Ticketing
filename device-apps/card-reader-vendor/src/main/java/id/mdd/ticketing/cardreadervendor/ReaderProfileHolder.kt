package id.mdd.ticketing.cardreadervendor

import id.mdd.ticketing.gate.hardware.ReaderConfig

/**
 * ⭐⭐⭐ PEMEGANG PROFIL READER — satu sumber kebenaran untuk engine native.
 *
 * 28 Des 2026 (Aji): reader harus **dinamis** sesuai device yang dipakai.
 *
 * ⭐ Profil diisi dari `dolan/v1/gate/sync` (`io_profile.reader`) ⇒ mode/path
 * reader bisa diubah **tanpa rebuild APK** (mis. Gate asli pakai mode `COM`
 * board/SPI, tablet uji pakai mode `AUSB` USB).
 */
object ReaderProfileHolder {

    /** ⭐ Profil reader aktif (null = pakai heuristik discovery). */
    @Volatile
    var profile: ReaderConfig? = null

    /** ⭐ Set profil (dari server atau dari UI setup). */
    fun set(profile: ReaderConfig?) {
        this.profile = profile
    }

    /** ⭐ Lepas profil (mis. perangkat berubah konfigurasi). */
    fun clear() {
        profile = null
    }
}

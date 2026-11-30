package id.mdd.ticketing.cardreadervendor

/**
 * ⭐⭐⭐ F8.2d — Kebijakan permission USB reader DECARD (pure, tanpa Android).
 *
 * ## Konteks (D2 Mini, 30 Nov 2026)
 *
 * Reader DECARD **re-enumerate** tiap ±74 detik. Setiap re-enumerate memberi
 * **device path baru** (`/dev/bus/usb/001/006` → `007` → `008` …), dan
 * permission Android terikat ke path itu ⇒ grant lama jadi **basi**.
 *
 * Gejalanya: **dialog "Allow USB device?" muncul terus-menerus** sehingga
 * operator tidak bisa memakai app. Terbukti dari logcat tablet:
 * ```
 * 11:39:20  001/006  re-attach → minta izin
 * 11:40:34  001/007  re-attach → minta izin
 * 11:41:48  001/008  re-attach → granted=true
 * 11:43:02  001/009  re-attach → minta izin   ← dialog kedua, tidak perlu
 * 11:43:21  001/009                     granted=true
 * ```
 *
 * ## Prinsip
 *
 * **Yang boleh mengganggu operator hanya izin yang belum pernah dia setujui.**
 * Setelah operator sekali menyetujui reader ini, re-enumerate berikutnya
 * **tidak boleh** memunculkan dialog lagi — app cukup membuka reader.
 *
 * Ini bukan "bypass": permission tetap diminta secara normal **satu kali**
 * (dan itu tetap butuh persetujuan operator), dan Android tetap yang
 * memegang/menegakkan permission. Yang diubah hanya **kapan** kitaaket ulang
 * pertanyaan yang sama.
 *
 * ## Kenapa "Always allow" tidak cukup
 *
 * `Device preferences` (auto-grant) berlaku saat attach **pertama**.
 * Path baru = instance baru ⇒ grant lama tidak ikut. Tapi request tetap
 * bisa dikirim **dengan diam-diam** (tanpa dialog) selama operator sudah
 * pernah menyetujui reader ini.
 *
 * ## Kenapa tidak ada Android di sini
 *
 * Keputusan ini murni boolean ⇒ bisa diuji tanpa Robolectric/instrumentation
 * (modul `card-reader-vendor` hanya punya JUnit murni). Lihat
 * [UsbPermissionPolicyTest].
 */
object UsbPermissionPolicy {

    /** Apa yang harus dilakukan app saat reader ter-attach. */
    enum class Decision {
        /** Bukan reader kita — abaikan sepenuhnya. */
        IGNORE,

        /** Permission untuk device ini sudah ada — pakai, jangan minta. */
        USE_EXISTING_PERMISSION,

        /**
         * Operator **pernah** menyetujui reader ini, grant lama basi karena
         * path berubah. Buka reader tanpaAsk permission lagi.
         *
         * Android meng-grant otomatis device yang cocok DeviceFilter saat
         * attach (entry "Device preferences" di `dumpsys usb`), sehingga
         * `hasPermission()` menjadi true tanpa dialog.
         */
        OPEN_WITHOUT_ASKING,

        /** Perlu minta izin — dialog pertama (atau setelah penolakan). */
        REQUEST_PERMISSION,
    }

    /**
     * @param hasPermissionNow `UsbManager.hasPermission(device)` saat ini.
     * @param isOurReader device cocok VID:PID `257B:A001`.
     * @param operatorApprovedBefore operator pernah menyetujui reader ini
     *   (diIngat lintas re-enumerate, per sesi app).
     * @param lastRequestWasDenied hasil permintaan terakhir ditolak operator.
     */
    fun decide(
        hasPermissionNow: Boolean,
        isOurReader: Boolean,
        operatorApprovedBefore: Boolean,
        lastRequestWasDenied: Boolean,
    ): Decision {
        // Device bukan reader kita → jangan sentuh sama sekali.
        if (!isOurReader) return Decision.IGNORE

        // Permission untuk device ini sudah ada → pakai.
        if (hasPermissionNow) return Decision.USE_EXISTING_PERMISSION

        // Operator menolak terakhir kali → jangan auto-buka diam-diam.
        if (lastRequestWasDenied) return Decision.REQUEST_PERMISSION

        // Operator sudah pernah menyetujui reader ini (path berubah karena
        // re-enumerate) → buka tanpa dialog.
        if (operatorApprovedBefore) return Decision.OPEN_WITHOUT_ASKING

        // Belum pernah disetujui → memang harus minta.
        return Decision.REQUEST_PERMISSION
    }
}

/**
 * ⭐ Helper: apakah keputusan ini boleh menampilkan dialog ke user?
 *
 * Hanya [UsbPermissionPolicy.Decision.REQUEST_PERMISSION] yang boleh —
 * itulah satu-satunya kondisi yang benar-benar butuh interaksi operator.
 */
val UsbPermissionPolicy.Decision.needsUserDialog: Boolean
    get() = this == UsbPermissionPolicy.Decision.REQUEST_PERMISSION

/**
 * ⭐ Helper: apakah keputusan ini berarti "coba buka reader sekarang"?
 */
val UsbPermissionPolicy.Decision.shouldOpenReader: Boolean
    get() = this == UsbPermissionPolicy.Decision.USE_EXISTING_PERMISSION ||
        this == UsbPermissionPolicy.Decision.OPEN_WITHOUT_ASKING

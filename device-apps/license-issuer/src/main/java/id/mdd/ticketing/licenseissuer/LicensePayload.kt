package id.mdd.ticketing.licenseissuer

/**
 * Isi payload lisensi yang ditandatangani.
 *
 * ⭐ WAJIB SAMA dengan `backend/app/Services/License/LicenseSigner.php`:
 *   - nama field   : `v, merchant_id, period, starts_at, not_after, issued_at, code_id, key_id`
 *   - urutan field : TETAP (payload ditandatangani atas byte mentah)
 *   - `key_id` WAJIB sama dengan key_id trusted key di server klien
 */
data class LicensePayload(
    val merchantId: Int,
    val period: String,
    val startsAt: String,
    val notAfter: String,
    val issuedAt: String,
    val codeId: String,
    val keyId: String,
) {

    /**
     * JSON compact - tanpa spasi, urutan field tetap.
     *
     * Dibuat manual (bukan serializer umum) supaya urutan field dan cara
     * escape-nya 100% terkendali dan identik dengan `json_encode()` PHP.
     */
    fun toJson(): String = buildString {
        append("{\"v\":").append(VERSION)
        append(",\"merchant_id\":").append(merchantId)
        append(",\"period\":\"").append(jsonEscape(period)).append('"')
        append(",\"starts_at\":\"").append(jsonEscape(startsAt)).append('"')
        append(",\"not_after\":\"").append(jsonEscape(notAfter)).append('"')
        append(",\"issued_at\":\"").append(jsonEscape(issuedAt)).append('"')
        append(",\"code_id\":\"").append(jsonEscape(codeId)).append('"')
        append(",\"key_id\":\"").append(jsonEscape(keyId)).append('"')
        append('}')
    }

    companion object {
        const val VERSION = 1

        /**
         * Escape JSON yang meniru `json_encode()` PHP:
         * `/` TIDAK di-escape (PHP pakai JSON_UNESCAPED_SLASHES),
         * karakter kontrol memakai bentuk pendek bila ada,
         * sisanya `\u00xx`.
         */
        fun jsonEscape(value: String): String {
            val sb = StringBuilder(value.length + 8)
            for (ch in value) {
                when (ch) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> {
                        if (ch < ' ') {
                            sb.append("\\u").append(String.format("%04x", ch.code))
                        } else {
                            sb.append(ch)
                        }
                    }
                }
            }
            return sb.toString()
        }
    }
}

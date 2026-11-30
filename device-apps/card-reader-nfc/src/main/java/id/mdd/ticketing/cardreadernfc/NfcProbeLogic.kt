package id.mdd.ticketing.cardreadernfc

import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.MifareLayout

/**
 * ⭐ Logika probe NFC — dipisah dari Android supaya bisa diuji penuh tanpa
 * perangkat.
 *
 * Ini adalah **field-work verification** untuk Task T3
 * (`Rencana-Flow-Kartu-Loket-Gate.md`): membuktikan di tablet SUNMI T2mini
 * bahwa jalur NFC built-in benar-benar bekerja:
 *  1. `enableReaderMode` memberi tag (belum pernah diuji di ROM ini),
 *  2. auth sektor 0 dengan `static_key1`,
 *  3. auth sektor 3 dengan `static_key2`,
 *  4. blok 12/13/14 terbaca.
 *
 * ⭐⭐ **Tidak ada nilai kunci yang boleh muncul di [messages].** Hanya
 * informasi non-rahasia: UID kartu, nomor sektor, nomor blok, hasil auth.
 */
class NfcProbeLogic(
    private val gateway: MifareGateway,
) {

    /** Hasil probe. */
    data class Result(
        /** Kartu ditemukan & tipe MIFARE Classic? */
        val cardFound: Boolean = false,
        /** UID kartu hex uppercase (null bila tidak ada kartu). */
        val uidHex: String? = null,
        /** Sektor yang berhasil diautentikasi. */
        val authenticatedSectors: List<Int> = emptyList(),
        /** Blok yang berhasil dibaca. */
        val blocksRead: List<Int> = emptyList(),
        /** Log manusiawi — tanpa materi kunci. */
        val messages: List<String> = emptyList(),
        /** Error fatal (bukan sekadar auth gagal). */
        val fatal: String? = null,
    )

    /**
     * Jalankan probe.
     *
     * @param keys kunci sektor (dari [SectorKeyProvider]).
     * @param timeoutMs batas menunggu kartu.
     * @param sectors sektor yang akan diuji (default: 0 dan 3).
     * @param blocks blok yang akan dibaca (default: value block 12/13/14).
     */
    fun run(
        keys: CardKeys,
        timeoutMs: Int = 8000,
        sectors: List<Int> = listOf(0, 3),
        blocks: List<Int> = listOf(
            MifareLayout.MAIN_VALUE_BLOCK,
            MifareLayout.MAIN_VALUE_BLOCK + 1,
            MifareLayout.MAIN_VALUE_BLOCK + 2,
        ),
    ): Result {
        val messages = mutableListOf<String>()

        val tag = try {
            gateway.awaitTag(timeoutMs)
        } catch (e: Exception) {
            return Result(
                messages = listOf("Gagal menunggu tag: ${e.javaClass.simpleName}"),
                fatal = e.message,
            )
        }

        if (tag == null) {
            messages += "Tidak ada kartu terdeteksi dalam ${timeoutMs} ms"
            return Result(messages = messages)
        }

        val uidHex = tag.uid.joinToString("") { "%02X".format(it) }
        messages += "Kartu terdeteksi: UID=$uidHex tech=${tag.tech}"

        if (tag.tech != CardTechKind.MIFARE_CLASSIC) {
            messages += "Kartu bukan MIFARE Classic (ditemukan ${tag.tech}) — probe dihentikan"
            return Result(uidHex = uidHex, messages = messages)
        }

        try {
            gateway.connect(tag)
        } catch (e: Exception) {
            messages += "Gagal connect ke kartu: ${e.javaClass.simpleName}: ${e.message}"
            return Result(uidHex = uidHex, messages = messages, fatal = e.message)
        }
        messages += "Kartu terhubung"

        // ── Autentikasi per sektor ────────────────────────────────
        val authed = mutableListOf<Int>()
        for (sector in sectors) {
            val key = keys.keyFor(sector)
            val ok = try {
                gateway.authenticateSector(tag, sector, key, keyTypeA = true)
            } catch (e: Exception) {
                false
            }
            if (ok) {
                authed += sector
                messages += "Auth sektor $sector: OK"
            } else {
                messages += "Auth sektor $sector: GAGAL (auth gagal)"
            }
        }

        // ── Baca blok ────────────────────────────────────────────
        val readBlocks = mutableListOf<Int>()
        for (block in blocks) {
            // Blok hanya bisa dibaca SEBELUM auth sukses. Sektornya:
            // blok 12/13/14 → sektor 3 (block >> 2).
            val sector = block shr 2
            if (sector !in authed) {
                messages += "Blok $block dilewati: sektor $sector belum terautentikasi"
                continue
            }
            try {
                val raw = gateway.readBlock(tag, block)
                readBlocks += block
                messages += "Blok $block terbaca (16 byte, non-null=${raw.isNotEmpty()})"
            } catch (e: Exception) {
                messages += "Blok $block GAGAL dibaca: ${e.javaClass.simpleName}: ${e.message}"
            }
        }

        try {
            gateway.disconnect(tag)
        } catch (e: Exception) {
            // disconnect gagal tidak maju-b。まずは catatan di pesan.
            messages += "Disconnect gagal (diabaikan): ${e.javaClass.simpleName}"
        }

        return Result(
            cardFound = true,
            uidHex = uidHex,
            authenticatedSectors = authed,
            blocksRead = readBlocks,
            messages = messages,
        )
    }
}

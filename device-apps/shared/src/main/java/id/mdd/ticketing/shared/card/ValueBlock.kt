package id.mdd.ticketing.shared.card

/**
 * ⭐ Value block kartu MIFARE — representasi terstruktur atas 16 byte mentah.
 *
 * Lihat `docs/card-engine/Format-Kartu-ValueBlock.md` untuk detail format.
 */
data class ValueBlock(
    /** Saldo ride balance — integer rupiah. */
    val balance: Int = 0,
    /** Application Transaction Counter. */
    val atc: Int = 0,
    /** Counter anti-replay 1 byte. */
    val counter: Int = 0,
    /** 3 byte MAC sebelumnya. */
    val previousMac: ByteArray = ByteArray(3),
    /** 4 byte MAC saat ini. */
    val mac: ByteArray = ByteArray(4),
) {
    /** Parse 16 byte mentah menjadi value block terstruktur. */
    fun parse(raw: ByteArray): ValueBlock {
        require(raw.size == ValueBlockCrc.BLOCK_SIZE) { "Value block harus 16 byte." }

        return ValueBlock(
            balance = readInt32Le(raw, 0),
            atc = readInt32Le(raw, 4).let { it and 0xFFFFFFFF.toInt() },
            counter = raw[8].toInt() and 0xFF,
            previousMac = raw.copyOfRange(9, 12),
            mac = raw.copyOfRange(12, 16),
        )
    }

    /** Susun 16 byte dari nilai terstruktur (MAC belum dihitung). */
    fun toRaw(): ByteArray {
        val out = ByteArray(ValueBlockCrc.BLOCK_SIZE)
        writeInt32Le(out, 0, balance)
        writeInt32Le(out, 4, atc)
        out[8] = (counter and 0xFF).toByte()
        previousMac.copyInto(out, 9)
        mac.copyInto(out, 12)
        return out
    }

    /** Salinan dengan MAC dihitung ulang dari isi saat ini. */
    fun signed(blockIndex: Int = ValueBlockCrc.MAIN_VALUE_BLOCK): ValueBlock {
        val raw = ValueBlockCrc.withMac(toRaw(), blockIndex)
        return parse(raw)
    }

    /** Salinan dengan saldo baru (MAC dihitung ulang otomatis). */
    fun withBalance(newBalance: Int, blockIndex: Int = ValueBlockCrc.MAIN_VALUE_BLOCK): ValueBlock =
        copy(balance = newBalance).signed(blockIndex)

    /**
     * Salinan dengan counter baru, lalu MAC dihitung ulang.
     *
     * ⭐ PENTING: counter SEBELUM MAC — karena seed CRC adalah counter itu
     * sendiri (`vb[8]`). Kalau counter dihitung setelah MAC, MAC jadi tidak valid.
     */
    fun signedWithCounter(
        newCounter: Int,
        blockIndex: Int = ValueBlockCrc.MAIN_VALUE_BLOCK,
    ): ValueBlock {
        val withCounter = copy(counter = newCounter)
        val raw = ValueBlockCrc.withMac(withCounter.toRaw(), blockIndex)
        return parse(raw)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ValueBlock) return false
        return balance == other.balance &&
            atc == other.atc &&
            counter == other.counter &&
            previousMac.contentEquals(other.previousMac) &&
            mac.contentEquals(other.mac)
    }

    override fun hashCode(): Int {
        var result = balance
        result = 31 * result + atc
        result = 31 * result + counter
        result = 31 * result + previousMac.contentHashCode()
        result = 31 * result + mac.contentHashCode()
        return result
    }

    companion object {
        private fun readInt32Le(raw: ByteArray, offset: Int): Int =
            (raw[offset].toInt() and 0xFF) or
                ((raw[offset + 1].toInt() and 0xFF) shl 8) or
                ((raw[offset + 2].toInt() and 0xFF) shl 16) or
                ((raw[offset + 3].toInt() and 0xFF) shl 24)

        private fun writeInt32Le(out: ByteArray, offset: Int, value: Int) {
            out[offset] = (value and 0xFF).toByte()
            out[offset + 1] = ((value ushr 8) and 0xFF).toByte()
            out[offset + 2] = ((value ushr 16) and 0xFF).toByte()
            out[offset + 3] = ((value ushr 24) and 0xFF).toByte()
        }
    }
}

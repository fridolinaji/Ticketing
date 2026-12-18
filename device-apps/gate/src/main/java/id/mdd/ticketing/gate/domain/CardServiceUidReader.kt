package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.bridge.card.CardService

/**
 * ⭐⭐⭐ ADAPTER PEMBACA UID — `CardService` → [UidReader].
 *
 * ⭐ Memakai `CardService.detectCard(timeoutMs)` — operasi `findCard`
 * (anti-collision) yang **hanya membaca UID**:
 *  - ❌ tidak ada autentikasi sektor
 *  - ❌ tidak ada aktivasi value block
 *  - ❌ tidak ada write apa pun ke kartu
 *
 * ⭐ Ini adalah SATU-SATUNYA operasi kartu di jalur Gate mode kartu
 * (arsitektur kartu token UID, K-C).
 */
class CardServiceUidReader(
    private val cardService: CardService,
) : UidReader {

    override fun detectUid(timeoutMs: Int): String =
        cardService.detectCard(timeoutMs).uppercase()
}

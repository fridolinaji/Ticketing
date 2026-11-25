/**
 * ⭐ F8.4 — Orkestrasi alur kartu di gerbang (layer UI).
 *
 * ⭐ **Padanan JS** dari `CardGateFlow.kt` (Kotlin, device) — supaya aturan
 *   §1 "potong → catat → buka" bisa dibuktikan di layer UI juga, bukan hanya
 *   di server & device.
 *
 * ⭐ Modul ini **murni** (tanpa DOM/fetch) supaya bisa diuji dengan
 *   `node --test`. Semua I/O masuk lewat parameter `deps`:
 *   - `inquiry(payload)`    → baca saldo + hitung fee (TIDAK ubah saldo)
 *   - `deduct(payload)`     → potong saldo di server
 *   - `openBarrier(payload)`→ buka palang lewat bridge
 *   - `rollback(payload)`   → kembalikan saldo ke kartu
 *
 * ⭐ **Aturan emas** (dijaga oleh test):
 *   - palang **TIDAK PERNAH** dibuka sebelum potong saldo sukses;
 *   - saldo kurang ⇒ palang tidak dibuka sama sekali;
 *   - palang gagal ⇒ rollback supaya pengunjung tidak kehilangan uang.
 */

/** Nama langkah dalam alur. */
export const STEP = {
    INQUIRY: 'inquiry',
    DEDUCT: 'deduct',
    BARRIER: 'barrier',
    ROLLBACK: 'rollback',
};

/** Alasan kegagalan (dipakai UI untuk memilih pesan). */
export const REASON = {
    INQUIRY_FAILED: 'inquiry_failed',
    INSUFFICIENT_FUND: 'insufficient_fund',
    DEDUCT_FAILED: 'deduct_failed',
    BARRIER_FAILED: 'barrier_failed',
};

/**
 * Jalankan alur tap kartu di gerbang.
 *
 * ⭐ `deps` **wajib** mengembalikan bentuk ternormalisasi
 *   (`normalizeCardResponse` dari `card-api.js`) — `{ ok, code, message, data }`
 *   dengan `ok` = bisnis sukses. ⚠️ Bentuk mentah `fetch` **tidak boleh**
 *   dipakai langsung: error bisnis prepaid datang sebagai HTTP 200, jadi
 *   `response.ok` selalu `true` ⇒ UI salah baca "saldo tidak cukup".
 *
 * @param {object} input  `{ card_uid, card_number?, terminal, reff_no?, session_id? }`
 * @param {object} deps   `{ inquiry, deduct, openBarrier, rollback }`
 * @returns {Promise<object>} hasil + `steps` (jejak urutan) + `opened`
 */
export async function runCardTap(input, deps) {
    const steps = [];

    const record = (name, response) => {
        steps.push({ name, ok: !!(response && response.ok), code: response ? response.code : null });
        return response;
    };

    // ── 1. Baca kartu + hitung fee (TIDAK mengubah saldo) ──────────────
    const inquiry = record(STEP.INQUIRY, await deps.inquiry(input));

    if (!inquiry || !inquiry.ok) {
        return {
            ok: false,
            opened: false,
            reason: REASON.INQUIRY_FAILED,
            code: inquiry ? inquiry.code : null,
            message: inquiry ? inquiry.message : 'Gagal membaca kartu',
            inquiry,
            steps,
        };
    }

    const info = inquiry.data || {};

    // ⭐ Aturan A — saldo kurang ⇒ palang TIDAK boleh dibuka.
    if (!info.sufficient) {
        return {
            ok: false,
            opened: false,
            reason: REASON.INSUFFICIENT_FUND,
            code: 4099,
            message: 'Saldo tidak cukup',
            inquiry,
            steps,
        };
    }

    // ── 2. Potong saldo (SERVER) ───────────────────────────────────────
    const deduct = record(STEP.DEDUCT, await deps.deduct(input));

    if (!deduct || !deduct.ok) {
        return {
            ok: false,
            opened: false,
            reason: REASON.DEDUCT_FAILED,
            code: deduct ? deduct.code : null,
            message: deduct ? deduct.message : 'Gagal memotong saldo',
            inquiry,
            deduct,
            steps,
        };
    }

    const deducted = deduct.data || {};

    // ⭐ Server hanya mengizinkan buka palang kalau potong sukses.
    if (!deducted.may_open_barrier) {
        return {
            ok: false,
            opened: false,
            reason: REASON.DEDUCT_FAILED,
            code: deduct.code,
            message: 'Potong saldo tidak diizinkan membuka palang',
            inquiry,
            deduct,
            steps,
        };
    }

    // ── 3. Buka palang (bridge) — HANYA SESUDAH potong sukses ──────────
    const barrier = record(STEP.BARRIER, await deps.openBarrier(input));

    if (!barrier || !barrier.ok) {
        // ── 4. Palang gagal ⇒ rollback (saldo kembali ke kartu) ─────────
        const rollback = record(STEP.ROLLBACK, await deps.rollback(input));

        return {
            ok: false,
            opened: false,
            reason: REASON.BARRIER_FAILED,
            code: barrier ? barrier.code : null,
            message: barrier ? barrier.message : 'Gerbang gagal dibuka',
            inquiry,
            deduct,
            barrier,
            rollback,
            steps,
        };
    }

    return {
        ok: true,
        opened: true,
        reason: 'ok',
        code: 0,
        message: null,
        inquiry,
        deduct,
        barrier,
        steps,
    };
}

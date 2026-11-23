/**
 * ⭐ P0-4 — Penjadwal flush antrean offline.
 *
 * ⭐ Kenapa perlu: event `window.online` **HANYA** menyala saat interface
 *   jaringan berubah status. Kalau WiFi tetap nyala tapi **server lokal mati /
 *   restart** (skenario nyata di lapangan!), event itu **tidak pernah datang**
 *   ⇒ antrean offline tersangkut selamanya ⇒ operator melihat
 *   "Menunggu sinkron: N" tanpa henti.
 *
 * Karena itu flush tidak boleh bergantung pada event `online` saja:
 *  1. ada **retry berkala** dengan backoff ✓
 *  2. ada flush **saat server kembali bisa dihubungi** (setiap request sukses
 *     loved ⇒ server hidup ⇒ queue bisa dikirim) ✓
 *  3. ada flush **saat app kembali ke foreground** ✓
 *
 * Modul ini **murni** (tanpa timer/DOM) ⇒ bisa diuji `node --test`.
 */

/** Delay retry pertama (detik). */
export const FLUSH_BASE_DELAY_SECONDS = 30;

/** Batas atas backoff (detik). */
export const FLUSH_MAX_DELAY_SECONDS = 300;

/** Interval pemeriksaan berkala (detik). */
export const FLUSH_TICK_SECONDS = 60;

/**
 * Hitung delay retry berikutnya (backoff eksponensial, dibatasi).
 *
 * @param {number} attempt percobaan ke-1, ke-2, ke-3, ...
 * @returns {number} delay dalam detik
 */
export function nextFlushDelaySeconds(attempt) {
    const n = Number.isFinite(attempt) && attempt >= 1 ? Math.floor(attempt) : 1;

    return Math.min(FLUSH_BASE_DELAY_SECONDS * (2 ** (n - 1)), FLUSH_MAX_DELAY_SECONDS);
}

/**
 * Apakah flush otomatis SHOULD dijalankan sekarang.
 *
 * @param {{pendingCount: number, attempt: number, nextAllowedAt: number, now: number}} state
 * @returns {boolean}
 */
export function shouldAutoFlush(state) {
    const pending = Number(state && state.pendingCount) || 0;

    if (pending <= 0) return false;

    const nextAllowedAt = Number(state && state.nextAllowedAt) || 0;
    const now = Number(state && state.now) || 0;

    if (now < nextAllowedAt) return false;

    return true;
}

/**
 * State flush berikutnya setelah percobaan gagal.
 *
 * @param {{attempt: number, now: number}} state
 * @returns {{attempt: number, nextAllowedAt: number, delaySeconds: number}}
 */
export function afterFailedFlush(state) {
    const attempt = (Number(state && state.attempt) || 0) + 1;
    const delaySeconds = nextFlushDelaySeconds(attempt);
    const now = Number(state && state.now) || 0;

    return { attempt, nextAllowedAt: now + delaySeconds * 1000, delaySeconds };
}

/**
 * State flush berikutnya setelah percobaan BERHASIL (backoff direset).
 *
 * @param {{now: number}} state
 * @returns {{attempt: number, nextAllowedAt: number}}
 */
export function afterSuccessfulFlush(state) {
    return { attempt: 0, nextAllowedAt: 0 };
}

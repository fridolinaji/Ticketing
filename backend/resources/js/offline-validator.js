/**
 * ⭐ F6.13 — Aturan validasi tiket **lokal** (offline).
 *
 * ⭐ Modul ini SENGAJA tanpa dependency (tanpa IndexedDB, tanpa DOM) supaya
 *   bisa diuji dengan `node --test` — bukan sekadar "kayaknya benar".
 *
 * ⭐ Aturan harus **MIRIP** dengan server (`TicketGateService`):
 *   - tiket kedaluwarsa → 601
 *   - tiket sudah terpakai → 602
 *   - tiket tidak dikenal → 404
 *   - selain itu → 200
 *
 * ⚠️ Server tetap otoritatif: saat koneksi kembali, antrean disinkronkan
 *   dan hasilnya yang dipakai sebagai kebenaran.
 */

/** Kode hasil — sama dengan `DolanResponse` di backend. */
export const RC = {
    OK: 200,
    GENERAL_ERROR: 600,
    EXPIRED: 601,
    ALREADY_USED: 602,
    NOT_FOUND: 404,
};

/** Batas lama cache tiket (ms). Setelah itu tiket dianggap tidak dikenal. */
export const DEFAULT_TICKET_TTL_MS = 6 * 60 * 60 * 1000; // 6 jam

/**
 * Apakah tiket kedaluwarsa?
 *
 * @param {{expired_at?: string|null}} ticket
 * @param {number} now epoch ms
 */
export function isExpired(ticket, now = Date.now()) {
    if (!ticket || !ticket.expired_at) return false;

    const until = Date.parse(ticket.expired_at);

    if (Number.isNaN(until)) return false;

    return until <= now;
}

/**
 * Validasi tiket secara lokal.
 *
 * @param {{ticket_no?: string, expired_at?: string|null, redeemed_at?: string|null, local_used_at?: string|null, cached_at?: string}|null} ticket
 * @param {{now?: number, ttlMs?: number}} options
 * @returns {{code:number, message:string, ticket:object|null, reason:string}}
 */
export function validateOffline(ticket, options = {}) {
    const now = options.now ?? Date.now();
    const ttlMs = options.ttlMs ?? DEFAULT_TICKET_TTL_MS;

    if (!ticket || !ticket.ticket_no) {
        return {
            code: RC.NOT_FOUND,
            message: 'Tiket tidak dikenal offline — perlu koneksi server.',
            ticket: null,
            reason: 'unknown_ticket',
        };
    }

    // ⭐ Cache basi: tiket yang tak pernah dilihat online dalam TTL → tak
    //   boleh dianggap sah (bisa saja sudah dipakai di tempat lain).
    if (ticket.cached_at) {
        const cached = Date.parse(ticket.cached_at);

        if (!Number.isNaN(cached) && now - cached > ttlMs) {
            return {
                code: RC.NOT_FOUND,
                message: 'Data tiket offline sudah kedaluwarsa — perlu koneksi server.',
                ticket,
                reason: 'cache_expired',
            };
        }
    }

    // ⭐ Tiket yang SUDAH dipakai di tablet ini (offline) → jangan dipakai lagi.
    if (ticket.local_used_at) {
        return {
            code: RC.ALREADY_USED,
            message: 'Tiket sudah dipakai di perangkat ini.',
            ticket,
            reason: 'local_used',
        };
    }

    if (isExpired(ticket, now)) {
        return {
            code: RC.EXPIRED,
            message: 'Tiket kedaluwarsa.',
            ticket,
            reason: 'expired',
        };
    }

    if (ticket.redeemed_at) {
        return {
            code: RC.ALREADY_USED,
            message: 'Tiket sudah dipakai.',
            ticket,
            reason: 'already_used',
        };
    }

    return {
        code: RC.OK,
        message: 'Tiket valid (offline).',
        ticket,
        reason: 'ok',
    };
}

/**
 * Bentuk item antrean offline.
 *
 * @param {{ticket_no:string, terminal?:string, action?:string, scanned_at?:string, operator?:string}} input
 */
export function buildQueueItem(input) {
    return {
        type: 'ticket_redeem',
        reff_no: String(input.ticket_no ?? '').trim(),
        ticket_no: String(input.ticket_no ?? '').trim(),
        action: input.action ?? 'redeem',
        terminal: input.terminal ?? '',
        scanned_at: input.scanned_at ?? new Date().toISOString(),
        operator: input.operator ?? '',
    };
}

/**
 * ⭐ `batch_ref` harus **stabil** untuk retries: batch yang sama dikirim
 *   ulang tidak boleh diproses dua kali (idempotensi level batch di server).
 *
 * @param {Array<{id?:string|number}>} items
 * @param {string} terminal
 */
export function buildBatchRef(items, terminal = 'unknown') {
    const list = Array.isArray(items) ? items : [];

    if (list.length === 0) return '';

    const first = list[0].id ?? list[0].reff_no ?? '0';
    const last = list[list.length - 1].id ?? list[list.length - 1].reff_no ?? '0';

    return `gate-${terminal}-${first}-${last}-${list.length}`;
}

/**
 * ⭐ F8.4 — Normalisasi respons API mode kartu.
 *
 * ⭐⭐ INI PERBAIKAN BUG YANG DITEMUKAN E2E BROWSER (25 Nov 2026):
 *
 *   Kontrak prepaid (`PrepaidResponse`) mengembalikan **error BISNIS sebagai
 *   HTTP 200** dengan kode di `response.code`. Artinya `response.ok` dari
 *   `fetch` **selalu `true`** untuk error bisnis.
 *
 *   Akibatnya UI mode kartu sempat salah menampilkan **"saldo tidak cukup"**
 *   padahal server mengembalikan `sufficient: true` — alurnya terus adalah:
 *   `response.ok` (HTTP) ≠ "bisnis sukses".
 *
 * ⭐ Modul ini menerjemahkan envelope itu ke satu bentuk seragam:
 *   `{ ok, code, message, data, isInsufficientFund }`
 *   dengan `ok` = **bisnis sukses** (`response.code === 0`).
 *
 * ⭐ Dipakai bersama oleh:
 *   - `card-gate-flow.js` (orchestrator alur gate)
 *   - Alpine `cardRegisterApp` · `cardTopupApp` · `cardGateApp`
 */

/** Kode ticketing yang dipakai di jalur mode kartu. */
export const CARD_API = {
    /** Saldo tidak cukup (sama dengan vendor + device — patch T-7). */
    INSUFFICIENT_FUND: 4099,
    /** Kartu tidak ditemukan. */
    CARD_NOT_FOUND: 65488,
    /** Host validation failed (kode vendor — patch T-7). */
    HOST_VALIDATION_FAILED: 1025,
    /** Error tidak dikenal. */
    UNKNOWN: 65535,
};

/**
 * Normalkan respons HTTP jadi bentuk yang bisa dipakai UI.
 *
 * @param {{ok:boolean,status:number,body:object|null,message?:string|null}} res
 * @returns {{ok:boolean,code:number,message:string,data:object|null,isInsufficientFund:boolean}}
 */
export function normalizeCardResponse(res) {
    const status = res && typeof res.status === 'number' ? res.status : 0;
    const body = res ? res.body : null;

    // ── Respons tanpa body (HTML error page, timeout, dll.) ─────────────
    if (!body || typeof body !== 'object') {
        return {
            ok: false,
            code: status > 0 ? status : CARD_API.UNKNOWN,
            message:
                (res && res.message) ||
                (status === 0
                    ? 'Server tidak bisa dihubungi.'
                    : 'Respons server tidak valid.'),
            data: null,
            isInsufficientFund: false,
        };
    }

    const envelope = body.response && typeof body.response === 'object' ? body.response : null;

    // ⭐ Envelope tanpa `response.code` ⇒ tidak boleh dianggap sukses.
    if (!envelope || typeof envelope.code !== 'number') {
        return {
            ok: false,
            code: status > 0 ? status : CARD_API.UNKNOWN,
            message: (res && res.message) || 'Respons server tidak lengkap.',
            data: body.data ?? null,
            isInsufficientFund: false,
        };
    }

    const code = envelope.code;
    const ok = code === 0;

    return {
        ok,
        code,
        message: envelope.message || (ok ? 'OK' : 'Gagal.'),
        data: body.data ?? null,
        isInsufficientFund: code === CARD_API.INSUFFICIENT_FUND,
    };
}


/**
 * ⭐ Normalisasi respons **BRIDGE** (bukan server prepaid).
 *
 * ⭐ Bridge punya bentuk sendiri: `{ ok: true, state: "OPEN", channel: 1 }`
 *   di field `data` — **bukan** envelope `{ data, response:{code} }`.
 *   Jadi tidak boleh lewat `normalizeCardResponse` (itu khusus prepaid).
 *
 * ⭐ `bridgeFetch` sudah mengembalikan `{ ok, status, data, error }` dengan
 *   `ok` = status HTTP ⇒ untuk bridge itu **sudah benar** (bridge memang
 *   memakai HTTP untuk自觉 sucesso/tidak).
 *
 * @param {{ok:boolean,status:number,data:object|null,error?:string|null}} res
 * @returns {{ok:boolean,code:number,message:string,data:object|null,isInsufficientFund:boolean}}
 */
export function normalizeBridgeResponse(res) {
    const status = res && typeof res.status === 'number' ? res.status : 0;
    const ok = !!(res && res.ok);

    return {
        ok,
        code: ok ? 0 : (status > 0 ? status : CARD_API.UNKNOWN),
        message: ok
            ? 'OK'
            : (res && res.error) || 'Bridge tidak merespons.',
        data: (res && res.data) || null,
        isInsufficientFund: false,
    };
}

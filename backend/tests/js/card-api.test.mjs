/**
 * ⭐ F8.4 — Normalisasi respons API mode kartu (`node --test`).
 *
 * ⭐⭐ MASALAH YANG INI SELESAIKAN:
 *   Kontrak prepaid mengembalikan **error bisnis sebagai HTTP 200** dengan
 *   kode di `response.code` (lihat `PrepaidResponse`). Jadi `response.ok`
 *   dari `fetch` **selalu true** untuk error bisnis!
 *
 *   Akibatnya UI sempat salah baca "saldo tidak cukup" padahal server
 *   mengembalikan `sufficient: true` — ditemukan lewat E2E browser.
 *
 * ⭐ Modul ini menerjemahkan envelope itu jadi satu bentuk seragam:
 *   `{ ok, code, message, data }` dengan `ok` = **bisnis sukses**
 *   (`response.code === 0`), bukan HTTP sukses.
 *
 * ⭐ Kontrak ini dipakai bersama oleh `card-gate-flow.js` (orchestrator)
 *   dan ketiga Alpine component mode kartu.
 */
import test from 'node:test';
import assert from 'node:assert/strict';

import {
    CARD_API,
    normalizeBridgeResponse,
    normalizeCardResponse,
} from '../../resources/js/card-api.js';

/** Bentuk respons `fetch` seperti yang dihasilkan `postJson`/`getJson`. */
function httpRes(status, json) {
    return { ok: status >= 200 && status < 300, status, body: json };
}

/** Envelope sukses prepaid. */
function successEnvelope(data) {
    return {
        data,
        response: { code: 0, message: 'OK', host_timestamp: '2026-11-25 10:00:00' },
        errors: [],
    };
}

/** Envelope error bisnis prepaid — HTTP 200 tapi `code` != 0. */
function businessEnvelope(code, message) {
    return {
        data: null,
        response: { code, message, host_timestamp: '2026-11-25 10:00:00' },
        errors: [],
    };
}

// ═══════════════════════════════════════════════════════════════════════
// 1. Sukses
// ═══════════════════════════════════════════════════════════════════════

test('sukses: ok=true dan data diteruskan', () => {
    const res = normalizeCardResponse(httpRes(200, successEnvelope({ balance: 100 })));

    assert.equal(res.ok, true);
    assert.equal(res.code, 0);
    assert.deepEqual(res.data, { balance: 100 });
});

test('sukses: pesan dari envelope dipertahankan', () => {
    const res = normalizeCardResponse(httpRes(200, successEnvelope(null)));

    assert.equal(res.ok, true);
    assert.equal(res.message, 'OK');
});

// ═══════════════════════════════════════════════════════════════════════
// 2. ⭐ Error BISNIS (HTTP 200 tapi code != 0)
// ═══════════════════════════════════════════════════════════════════════

test('error bisnis: HTTP 200 tapi code!=0 => ok=false', () => {
    const res = normalizeCardResponse(httpRes(200, businessEnvelope(4099, 'Insufficient fund')));

    // ⭐ INI inti perbaikannya: `ok` ikut kode bisnis, bukan status HTTP.
    assert.equal(res.ok, false, 'error bisnis harus ok=false walau HTTP 200');
    assert.equal(res.code, 4099);
    assert.equal(res.message, 'Insufficient fund');
    assert.equal(res.data, null);
});

test('error bisnis: kode 65488 (kartu tidak ditemukan)', () => {
    const res = normalizeCardResponse(httpRes(200, businessEnvelope(65488, 'Card not found')));

    assert.equal(res.ok, false);
    assert.equal(res.code, 65488);
});

test('error bisnis: kode 4099 dikenali sebagai saldo kurang', () => {
    const res = normalizeCardResponse(httpRes(200, businessEnvelope(4099, 'Insufficient fund')));

    assert.equal(res.isInsufficientFund, true);
});

// ═══════════════════════════════════════════════════════════════════════
// 3. Error HTTP (401/403/500) & jaringan
// ═══════════════════════════════════════════════════════════════════════

test('HTTP 401: ok=false dengan pesan fallback', () => {
    const res = normalizeCardResponse(httpRes(401, null));

    assert.equal(res.ok, false);
    assert.equal(res.code, 401);
    assert.ok(res.message.length > 0, 'pesan tidak boleh kosong');
});

test('HTTP 500: ok=false', () => {
    const res = normalizeCardResponse(httpRes(500, null));

    assert.equal(res.ok, false);
    assert.equal(res.code, 500);
});

test('jaringan gagal (status 0): ok=false dengan kode unknown', () => {
    const res = normalizeCardResponse(httpRes(0, null));

    assert.equal(res.ok, false);
    // ⭐ Status 0 = jaringan/timeout ⇒ kode UNKNOWN (bukan 0, yang berarti sukses).
    assert.equal(res.code, CARD_API.UNKNOWN);
    assert.ok(res.message.length > 0);
});

// ═══════════════════════════════════════════════════════════════════════
// 4. Bentuk tak terduga
// ═══════════════════════════════════════════════════════════════════════

test('body null: tidak boleh exception', () => {
    const res = normalizeCardResponse(httpRes(200, null));

    assert.equal(res.ok, false);
    assert.equal(res.data, null);
});

test('envelope tanpa response.code: dianggap gagal, bukan sukses', () => {
    const res = normalizeCardResponse(httpRes(200, { data: { x: 1 } }));

    assert.equal(res.ok, false, 'envelope tanpa kode bisnis tidak boleh dianggap sukses');
});

// ═══════════════════════════════════════════════════════════════════════
// 5. ⭐ Kontrak bersama dengan orchestrator
// ═══════════════════════════════════════════════════════════════════════

test('orchestrator menerima bentuk hasil normalisasi', () => {
    // Bentuk yang dipakai `runCardTap` harus persis sama.
    const res = normalizeCardResponse(httpRes(200, successEnvelope({ sufficient: true })));

    assert.ok('ok' in res && 'code' in res && 'message' in res && 'data' in res);
    assert.equal(res.data.sufficient, true);
});

test('kode-kode penting sesuai vendor & server', () => {
    assert.equal(CARD_API.INSUFFICIENT_FUND, 4099);
    assert.equal(CARD_API.CARD_NOT_FOUND, 65488);
    assert.equal(CARD_API.HOST_VALIDATION_FAILED, 1025);
});

// ═══════════════════════════════════════════════════════════════════════
// 6. ⭐ Adapter BRIDGE (bentuk respons berbeda dari prepaid)
// ═══════════════════════════════════════════════════════════════════════

test('bridge sukses: ok=true, state diteruskan', () => {
    // Bentuk asli bridgeFetch → bridge stub.
    const res = normalizeBridgeResponse({
        ok: true,
        status: 200,
        data: { ok: true, state: 'OPEN', channel: 1 },
    });

    assert.equal(res.ok, true);
    assert.equal(res.code, 0);
    assert.equal(res.data.state, 'OPEN');
});

test('bridge gagal (HTTP 500): ok=false dengan pesan error', () => {
    const res = normalizeBridgeResponse({
        ok: false,
        status: 500,
        data: null,
        error: 'Bridge menolak (HTTP 500)',
    });

    assert.equal(res.ok, false);
    assert.equal(res.code, 500);
    assert.match(res.message, /Bridge menolak/);
});

test('bridge timeout (status 0): ok=false, kode unknown', () => {
    const res = normalizeBridgeResponse({
        ok: false,
        status: 0,
        data: null,
        error: 'Bridge tidak merespons (timeout). Pastikan aplikasi bridge berjalan.',
    });

    assert.equal(res.ok, false);
    assert.equal(res.code, CARD_API.UNKNOWN);
    assert.match(res.message, /timeout/);
});

test('bridge respons tanpa body tetap aman', () => {
    const res = normalizeBridgeResponse({ ok: true, status: 200, data: null });

    assert.equal(res.ok, true);
    assert.equal(res.data, null);
});

test('⭐ bridge TIDAK boleh salah dibaca sebagai envelope prepaid', () => {
    // Bentuk prepaid punya `response.code`; bridge tidak.
    const bridgeRes = { ok: true, status: 200, data: { state: 'OPEN' } };

    // Kalau dipaksakan ke normalizer prepaid ⇒ dianggap gagal (tanpa code).
    const wrong = normalizeCardResponse(bridgeRes);
    assert.equal(wrong.ok, false, 'prepaid normalizer tidak boleh menerima bentuk bridge');

    // Adapter bridge harus benar.
    assert.equal(normalizeBridgeResponse(bridgeRes).ok, true);
});

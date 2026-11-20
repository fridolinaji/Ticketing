/**
 * ⭐ F6.13 — Tes aturan validasi offline (`node --test`).
 *
 * Menjalankan: `node --test backend/tests/js/`
 */
import test from 'node:test';
import assert from 'node:assert/strict';

import {
    RC,
    buildBatchRef,
    buildQueueItem,
    isExpired,
    validateOffline,
} from '../../resources/js/offline-validator.js';

const NOW = Date.parse('2026-11-19T10:00:00Z');

function ticket(overrides = {}) {
    return {
        ticket_no: 'TKL-OFF-000123',
        expired_at: '2026-11-19T12:00:00Z',
        redeemed_at: null,
        cached_at: '2026-11-19T09:55:00Z',
        ...overrides,
    };
}

test('tiket valid → 200', () => {
    const result = validateOffline(ticket(), { now: NOW });

    assert.equal(result.code, RC.OK);
    assert.equal(result.reason, 'ok');
});

test('tiket kedaluwarsa → 601', () => {
    const result = validateOffline(
        ticket({ expired_at: '2026-11-19T09:00:00Z' }),
        { now: NOW },
    );

    assert.equal(result.code, RC.EXPIRED);
    assert.equal(result.reason, 'expired');
});

test('tiket sudah terpakai (server) → 602', () => {
    const result = validateOffline(
        ticket({ redeemed_at: '2026-11-19T09:30:00Z' }),
        { now: NOW },
    );

    assert.equal(result.code, RC.ALREADY_USED);
    assert.equal(result.reason, 'already_used');
});

test('tiket yang sudah dipakai di perangkat ini → 602 (anti pakai ganda)', () => {
    const result = validateOffline(
        ticket({ local_used_at: '2026-11-19T09:59:00Z' }),
        { now: NOW },
    );

    assert.equal(result.code, RC.ALREADY_USED);
    assert.equal(result.reason, 'local_used');
});

test('tiket tidak dikenal → 404', () => {
    const result = validateOffline(null, { now: NOW });

    assert.equal(result.code, RC.NOT_FOUND);
    assert.equal(result.reason, 'unknown_ticket');
});

test('cache tiket basi → 404 (tidak boleh dianggap sah)', () => {
    const result = validateOffline(
        ticket({ cached_at: '2026-11-19T01:00:00Z' }),
        { now: NOW },
    );

    assert.equal(result.code, RC.NOT_FOUND);
    assert.equal(result.reason, 'cache_expired');
});

test('tiket tanpa expired_at tidak dianggap kedaluwarsa', () => {
    const result = validateOffline(ticket({ expired_at: null }), { now: NOW });

    assert.equal(result.code, RC.OK);
});

test('isExpired memakai batas inklusif', () => {
    assert.equal(isExpired(ticket({ expired_at: '2026-11-19T10:00:00Z' }), NOW), true);
    assert.equal(isExpired(ticket({ expired_at: '2026-11-19T10:00:01Z' }), NOW), false);
});

test('item antrean memuat reff_no dan ticket_no yang sama', () => {
    const item = buildQueueItem({
        ticket_no: '  TKL-OFF-000123 ',
        terminal: 'GATE01',
        scanned_at: '2026-11-19T10:00:00Z',
    });

    assert.equal(item.type, 'ticket_redeem');
    assert.equal(item.reff_no, 'TKL-OFF-000123');
    assert.equal(item.ticket_no, 'TKL-OFF-000123');
    assert.equal(item.action, 'redeem');
    assert.equal(item.terminal, 'GATE01');
});

test('batch_ref stabil untuk antrean yang sama (idempotensi)', () => {
    const items = [
        { id: 'a', reff_no: 'TKL-1' },
        { id: 'b', reff_no: 'TKL-2' },
    ];

    const first = buildBatchRef(items, 'GATE01');
    const second = buildBatchRef(items, 'GATE01');

    assert.equal(first, second);
    assert.match(first, /^gate-GATE01-a-b-2$/);
});

test('batch_ref berbeda bila isi antrean berbeda', () => {
    const a = buildBatchRef([{ id: 'a' }], 'GATE01');
    const b = buildBatchRef([{ id: 'a' }, { id: 'b' }], 'GATE01');

    assert.notEqual(a, b);
});

test('batch_ref kosong untuk antrean kosong', () => {
    assert.equal(buildBatchRef([], 'GATE01'), '');
});

/**
 * ⭐ P0-4 — Tes penjadwal flush antrean offline (`node --test`).
 *
 * Menjalankan: `node --test backend/tests/js/`
 */
import test from 'node:test';
import assert from 'node:assert/strict';

import {
    FLUSH_BASE_DELAY_SECONDS,
    FLUSH_MAX_DELAY_SECONDS,
    FLUSH_TICK_SECONDS,
    afterFailedFlush,
    afterSuccessfulFlush,
    nextFlushDelaySeconds,
    shouldAutoFlush,
} from '../../resources/js/flush-scheduler.js';

test('delay retry pertama 30 detik', () => {
    assert.equal(nextFlushDelaySeconds(1), FLUSH_BASE_DELAY_SECONDS);
});

test('delay retry naik dua kali lipat', () => {
    assert.equal(nextFlushDelaySeconds(2), 60);
    assert.equal(nextFlushDelaySeconds(3), 120);
    assert.equal(nextFlushDelaySeconds(4), 240);
});

test('delay retry dibatasi maksimum', () => {
    assert.equal(nextFlushDelaySeconds(20), FLUSH_MAX_DELAY_SECONDS);
    assert.equal(nextFlushDelaySeconds(1000), FLUSH_MAX_DELAY_SECONDS);
});

test('attempt tidak valid jatuh ke percobaan pertama', () => {
    assert.equal(nextFlushDelaySeconds(0), FLUSH_BASE_DELAY_SECONDS);
    assert.equal(nextFlushDelaySeconds(-5), FLUSH_BASE_DELAY_SECONDS);
    assert.equal(nextFlushDelaySeconds(NaN), FLUSH_BASE_DELAY_SECONDS);
});

test('tidak ada antrean berarti tidak ada flush', () => {
    assert.equal(shouldAutoFlush({ pendingCount: 0, attempt: 0, nextAllowedAt: 0, now: 1000 }), false);
});

test('antrean ada dan backoff sudah jatuh tempo berarti flush', () => {
    assert.equal(shouldAutoFlush({ pendingCount: 3, attempt: 1, nextAllowedAt: 1000, now: 1000 }), true);
});

test('antrean ada tapi backoff belum jatuh tempo berarti tunggu', () => {
    assert.equal(shouldAutoFlush({ pendingCount: 3, attempt: 1, nextAllowedAt: 5000, now: 1000 }), false);
});

test('kegagalan menaikkan attempt dan menjadwalkan waktu berikutnya', () => {
    const next = afterFailedFlush({ attempt: 0, now: 1000 });

    assert.equal(next.attempt, 1);
    assert.equal(next.delaySeconds, 30);
    assert.equal(next.nextAllowedAt, 1000 + 30 * 1000);
});

test('kegagalan beruntun memperpanjang jeda', () => {
    const first = afterFailedFlush({ attempt: 0, now: 0 });
    const second = afterFailedFlush({ attempt: first.attempt, now: 0 });

    assert.equal(second.delaySeconds, 60);
    assert.equal(second.nextAllowedAt, 60 * 1000);
});

test('keberhasilan mereset backoff', () => {
    const next = afterSuccessfulFlush({ now: 9999 });

    assert.equal(next.attempt, 0);
    assert.equal(next.nextAllowedAt, 0);
});

test('interval pemeriksaan berkala di bawah batas backoff maksimum', () => {
    assert.ok(FLUSH_TICK_SECONDS > 0);
    assert.ok(FLUSH_TICK_SECONDS <= FLUSH_MAX_DELAY_SECONDS);
});

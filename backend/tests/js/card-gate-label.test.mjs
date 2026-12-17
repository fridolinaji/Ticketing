/**
 * ⭐ FASE 7 — Label wahana/gate UI loket (`node --test`).
 *
 * Saldo kartu hanya berlaku untuk 1 wahana (D1) ⇒ kasir harus melihat
 * NAMA wahana + gate-nya, baik di daftar saldo per gate maupun di struk.
 *
 * Yang dijaga:
 *  1. Gate ada ⇒ label berisi nama wahana + nomor gate.
 *  2. Gate tak ada ⇒ **JANGAN** menebak nama (fail-closed, label polos).
 *  3. `kode_gate` kosong/0 ⇒ "—".
 *  4. `gateBalanceRows` menghasilkan baris saldo per gate yang siap tampil.
 */
import test from 'node:test';
import assert from 'node:assert/strict';

import { gateBalanceRows, wahanaLabel } from '../../resources/js/card-gate-label.js';

const WAHANA = [
    { kode_gate: 1, name: 'Wahana Utama' },
    { kode_gate: 2, name: 'Wahana Dua' },
];

test('gate ada - label berisi nama wahana dan nomor gate', () => {
    assert.equal(wahanaLabel(WAHANA, 1), 'Wahana Utama (gate 1)');
    assert.equal(wahanaLabel(WAHANA, 2), 'Wahana Dua (gate 2)');
});

test('gate tidak ada - nama TIDAK ditebak', () => {
    assert.equal(wahanaLabel(WAHANA, 99), 'gate 99');
});

test('kode_gate kosong - label strip', () => {
    assert.equal(wahanaLabel(WAHANA, null), '—');
    assert.equal(wahanaLabel(WAHANA, 0), '—');
    assert.equal(wahanaLabel(WAHANA, ''), '—');
});

test('daftar wahana bukan array - tidak boleh error', () => {
    assert.equal(wahanaLabel(null, 1), 'gate 1');
    assert.equal(wahanaLabel(undefined, 1), 'gate 1');
});

test('gateBalanceRows membuat baris saldo per gate', () => {
    const rows = gateBalanceRows(
        [
            { kode_gate: 1, balance: 75000 },
            { kode_gate: 2, balance: 0 },
        ],
        WAHANA,
    );

    assert.equal(rows.length, 2);
    assert.equal(rows[0].kode_gate, 1);
    assert.equal(rows[0].balance, 75000);
    assert.equal(rows[0].label, 'Wahana Utama (gate 1)');
    assert.equal(rows[1].balance, 0);
});

test('gateBalanceRows menangani input kosong', () => {
    assert.deepEqual(gateBalanceRows(null, WAHANA), []);
    assert.deepEqual(gateBalanceRows([], WAHANA), []);
});

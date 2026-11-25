/**
 * ⭐ F8.4 — Tes urutan alur kartu di gerbang (`node --test`).
 *
 * Menjalankan: `npm run test:js` (atau `node --test backend/tests/js/`)
 *
 * ⭐ Modul ini adalah **padanan JS** dari `CardGateFlow.kt` (Kotlin) — supaya
 *   aturan §1 "potong → catat → buka" bisa dibuktikan di layer UI, bukan
 *   hanya di server & device.
 *
 * ⭐ Yang dikunci:
 *  1. ⭐ **Urutan**: inquiry → deduct → barrier. Palang TIDAK boleh dibuka
 *     sebelum potong saldo sukses.
 *  2. ⭐ **Saldo kurang ⇒ palang tidak dibuka** sama sekali.
 *  3. ⭐ **Palang gagal ⇒ rollback** (saldo dikembalikan ke kartu).
 *  4. ⭐ Deduct gagal ⇒ **tidak** ada panggilan barrier.
 */
import test from 'node:test';
import assert from 'node:assert/strict';

import {
    STEP,
    REASON,
    runCardTap,
} from '../../resources/js/card-gate-flow.js';

/** Bentuk respons API yang dipakai modul (diformat normal). */
function ok(data) {
    return { ok: true, code: 0, message: null, data };
}

function fail(code, message) {
    return { ok: false, code, message, data: null };
}

/**
 * Dependency palsu yang mencatat urutan pemanggilan.
 */
function makeDeps(overrides = {}) {
    const calls = [];

    const deps = {
        calls,
        inquiry: async () => {
            calls.push('inquiry');
            return ok({
                card_uid: 'UID-0001',
                balance_before: 100000,
                fee: 50000,
                balance_after: 50000,
                sufficient: true,
            });
        },
        deduct: async () => {
            calls.push('deduct');
            return ok({
                card_uid: 'UID-0001',
                balance_before: 100000,
                balance_after: 50000,
                fee: 50000,
                may_open_barrier: true,
            });
        },
        openBarrier: async () => {
            calls.push('barrier');
            return ok({ opened: true });
        },
        rollback: async () => {
            calls.push('rollback');
            return ok({ card_uid: 'UID-0001', balance_after: 100000 });
        },
    };

    return Object.assign(deps, overrides);
}

const INPUT = { card_uid: 'UID-0001', terminal: 'GATE01', reff_no: 'REFF-1' };

// ═══════════════════════════════════════════════════════════════════════
// 1. Berhasil — urutan inquiry → deduct → barrier
// ═══════════════════════════════════════════════════════════════════════

test('alur berhasil: urutan inquiry → deduct → barrier', async () => {
    const deps = makeDeps();

    const result = await runCardTap(INPUT, deps);

    assert.equal(result.ok, true);
    assert.equal(result.opened, true);
    assert.deepEqual(deps.calls, ['inquiry', 'deduct', 'barrier']);
});

test('langkah yang tercatat urut dan lengkap', async () => {
    const deps = makeDeps();

    const result = await runCardTap(INPUT, deps);

    assert.deepEqual(
        result.steps.map((s) => s.name),
        [STEP.INQUIRY, STEP.DEDUCT, STEP.BARRIER],
    );
});

// ═══════════════════════════════════════════════════════════════════════
// 2. Saldo kurang ⇒ palang TIDAK dibuka
// ═══════════════════════════════════════════════════════════════════════

test('saldo kurang: palang tidak dibuka & deduct tidak dipanggil', async () => {
    const deps = makeDeps({
        inquiry: async () => {
            deps.calls.push('inquiry');
            return ok({
                card_uid: 'UID-0001',
                balance_before: 10000,
                fee: 50000,
                balance_after: -40000,
                sufficient: false,
            });
        },
    });

    const result = await runCardTap(INPUT, deps);

    assert.equal(result.ok, false);
    assert.equal(result.reason, REASON.INSUFFICIENT_FUND);
    assert.equal(result.opened, false, 'palang tidak boleh dibuka');
    assert.equal(result.code, 4099, 'kode harus 4099 (vendor + server)');

    assert.deepEqual(deps.calls, ['inquiry'], 'tidak boleh ada deduct/barrier');
});

// ═══════════════════════════════════════════════════════════════════════
// 3. Deduct gagal ⇒ barrier TIDAK dipanggil
// ═══════════════════════════════════════════════════════════════════════

test('deduct gagal: barrier tidak dipanggil', async () => {
    const deps = makeDeps({
        deduct: async () => {
            deps.calls.push('deduct');
            return fail(4099, 'Saldo tidak cukup');
        },
    });

    const result = await runCardTap(INPUT, deps);

    assert.equal(result.ok, false);
    assert.equal(result.reason, REASON.DEDUCT_FAILED);
    assert.equal(result.opened, false);
    assert.deepEqual(deps.calls, ['inquiry', 'deduct']);
});

test('deduct sukses tapi may_open_barrier=false: barrier tidak dipanggil', async () => {
    const deps = makeDeps({
        deduct: async () => {
            deps.calls.push('deduct');
            return ok({ balance_after: 50000, may_open_barrier: false });
        },
    });

    const result = await runCardTap(INPUT, deps);

    assert.equal(result.ok, false);
    assert.equal(result.opened, false);
    assert.deepEqual(deps.calls, ['inquiry', 'deduct']);
});

// ═══════════════════════════════════════════════════════════════════════
// 4. Palang gagal ⇒ rollback
// ═══════════════════════════════════════════════════════════════════════

test('palang gagal: rollback dipanggil dan saldo dikembalikan', async () => {
    const deps = makeDeps({
        openBarrier: async () => {
            deps.calls.push('barrier');
            return fail(500, 'Palang tidak merespons');
        },
    });

    const result = await runCardTap(INPUT, deps);

    assert.equal(result.ok, false);
    assert.equal(result.reason, REASON.BARRIER_FAILED);
    assert.equal(result.opened, false);

    assert.deepEqual(deps.calls, ['inquiry', 'deduct', 'barrier', 'rollback']);

    // ⭐ Rollback mengembalikan saldo ke saldo awal.
    assert.equal(result.rollback.data.balance_after, 100000);
});

test('rollback gagal: tetap dilaporkan, palang tetap tidak terbuka', async () => {
    const deps = makeDeps({
        openBarrier: async () => {
            deps.calls.push('barrier');
            return fail(500, 'Palang gagal');
        },
        rollback: async () => {
            deps.calls.push('rollback');
            return fail(500, 'Rollback gagal');
        },
    });

    const result = await runCardTap(INPUT, deps);

    assert.equal(result.ok, false);
    assert.equal(result.opened, false);
    assert.equal(result.rollback.ok, false);
    assert.deepEqual(deps.calls, ['inquiry', 'deduct', 'barrier', 'rollback']);
});

// ═══════════════════════════════════════════════════════════════════════
// 5. Inquiry gagal
// ═══════════════════════════════════════════════════════════════════════

test('inquiry gagal: tidak ada langkah lanjut', async () => {
    const deps = makeDeps({
        inquiry: async () => {
            deps.calls.push('inquiry');
            return fail(65488, 'Card not found');
        },
    });

    const result = await runCardTap(INPUT, deps);

    assert.equal(result.ok, false);
    assert.equal(result.reason, REASON.INQUIRY_FAILED);
    assert.equal(result.code, 65488);
    assert.deepEqual(deps.calls, ['inquiry']);
});

// ═══════════════════════════════════════════════════════════════════════
// 6. ⭐ Aturan emas: palang TIDAK PERNAH dipanggil sebelum deduct sukses
// ═══════════════════════════════════════════════════════════════════════

test('⭐ palang tidak pernah dipanggil sebelum deduct sukses (fuzz skenario)', async () => {
    const scenarios = [
        { inquiry: 'ok', deduct: 'ok', barrier: 'ok' },
        { inquiry: 'ok', deduct: 'fail', barrier: 'ok' },
        { inquiry: 'ok', deduct: 'noFlag', barrier: 'ok' },
        { inquiry: 'kurang', deduct: 'ok', barrier: 'ok' },
        { inquiry: 'fail', deduct: 'ok', barrier: 'ok' },
        { inquiry: 'ok', deduct: 'ok', barrier: 'fail' },
    ];

    for (const s of scenarios) {
        const deps = makeDeps();

        deps.inquiry = async () => {
            deps.calls.push('inquiry');
            if (s.inquiry === 'fail') return fail(65488, 'Card not found');
            if (s.inquiry === 'kurang') {
                return ok({ balance_before: 1000, fee: 50000, sufficient: false });
            }
            return ok({ balance_before: 100000, fee: 50000, sufficient: true });
        };

        deps.deduct = async () => {
            deps.calls.push('deduct');
            if (s.deduct === 'fail') return fail(4099, 'Saldo tidak cukup');
            if (s.deduct === 'noFlag') return ok({ balance_after: 50000, may_open_barrier: false });
            return ok({ balance_after: 50000, may_open_barrier: true });
        };

        deps.openBarrier = async () => {
            deps.calls.push('barrier');
            return s.barrier === 'fail' ? fail(500, 'Gagal') : ok({ opened: true });
        };

        const result = await runCardTap(INPUT, deps);

        const deductIndex = deps.calls.indexOf('deduct');
        const barrierIndex = deps.calls.indexOf('barrier');

        if (result.opened) {
            assert.notEqual(barrierIndex, -1, 'palang harus terpanggil kalau dibuka');
            assert.ok(
                deductIndex > -1 && deductIndex < barrierIndex,
                `barrier harus SESUDAH deduct — skenario ${JSON.stringify(s)}`,
            );
        }
    }
});

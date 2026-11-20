/**
 * ⭐ F6.15 — Tes penyusun struk (`node --test`).
 *
 * Menjalankan: `node --test backend/tests/js/`
 */
import test from 'node:test';
import assert from 'node:assert/strict';

import {
    RECEIPT_WIDTH,
    buildReceiptLines,
    buildReceiptPayload,
    formatRupiah,
    padRow,
    separator,
} from '../../resources/js/receipt.js';

const SALE = {
    id: 7,
    invoice_no: 'INV-261120085053-271',
    payment_method: 'cash',
    subtotal: 100000,
    deposit_total: 0,
    grand_total: 100000,
    sale_at: '2026-11-20 08:50:53+07',
    items: [
        { product_name: 'Wahana Utama', product_code: 'WHA-001', quantity: 2, unit_price: 50000, subtotal: 100000 },
    ],
};

const TICKETS = [
    { ticket_no: 'TKL-261120-835930' },
    { ticket_no: 'TKL-261120-618860' },
];

test('format rupiah tanpa desimal', () => {
    assert.equal(formatRupiah(100000), 'Rp 100.000');
    assert.equal(formatRupiah(0), 'Rp 0');
    assert.equal(formatRupiah('50000'), 'Rp 50.000');
});

test('baris rata kiri dan kanan tetap lebarnya', () => {
    const row = padRow('TOTAL', 'Rp 100.000');

    assert.equal(row.length, RECEIPT_WIDTH);
    assert.ok(row.startsWith('TOTAL'));
    assert.ok(row.endsWith('Rp 100.000'));
});

test('label panjang dipotong agar tidak menabrak kolom kanan', () => {
    const row = padRow('Nama Produk Sangat Panjang Sekali', 'Rp 1');

    assert.ok(row.length <= RECEIPT_WIDTH + 1);
    assert.ok(row.endsWith('Rp 1'));
});

test('separator lebarnya tetap', () => {
    assert.equal(separator('-').length, RECEIPT_WIDTH);
    assert.equal(separator('=').length, RECEIPT_WIDTH);
});

test('struk memuat invoice, waktu, kasir, terminal', () => {
    const text = buildReceiptLines({
        sale: SALE,
        tickets: TICKETS,
        cashier: 'admin',
        terminal: 'GATE01',
    }).join('\n');

    assert.ok(text.includes('INV-261120085053-271'));
    assert.ok(text.includes('admin'));
    assert.ok(text.includes('GATE01'));
});

test('struk memuat item, jumlah, dan total', () => {
    const text = buildReceiptLines({ sale: SALE, tickets: TICKETS }).join('\n');

    assert.ok(text.includes('Wahana Utama'));
    assert.ok(text.includes('2 x Rp 50.000'));
    assert.ok(text.includes('TOTAL'));
    assert.ok(text.includes('Rp 100.000'));
    assert.ok(text.includes('CASH'));
});

test('struk memuat nomor tiket', () => {
    const text = buildReceiptLines({ sale: SALE, tickets: TICKETS }).join('\n');

    assert.ok(text.includes('TKL-261120-835930'));
    assert.ok(text.includes('TKL-261120-618860'));
});

test('struk tanpa tiket tetap_valid', () => {
    const lines = buildReceiptLines({ sale: SALE, tickets: [] });

    assert.ok(lines.length > 0);
    assert.ok(!lines.join('\n').includes('TIKET'));
});

test('payload bridge memakai field lines', () => {
    const payload = buildReceiptPayload({ sale: SALE, tickets: TICKETS });

    assert.ok(Array.isArray(payload.lines));
    assert.ok(payload.lines.length > 0);
    assert.equal(typeof payload.lines[0], 'string');
});

test('penjualan tanpa item menampilkan penanda, bukan crash', () => {
    const text = buildReceiptLines({ sale: { ...SALE, items: [] }, tickets: [] }).join('\n');

    assert.ok(text.includes('(tidak ada item)'));
});

test('semua baris tidak melebihi lebar struk', () => {
    const lines = buildReceiptLines({ sale: SALE, tickets: TICKETS });

    lines.forEach((line) => {
        assert.ok(line.length <= RECEIPT_WIDTH + 1, `baris terlalu panjang: "${line}"`);
    });
});

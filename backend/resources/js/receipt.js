/**
 * ⭐ F6.15 — Penyusun isi struk (ESC/POS) untuk web app.
 *
 * ⭐ Modul ini **murni** (tanpa DOM, tanpa bridge, tanpa network) supaya bisa
 *   diuji dengan `node --test` — bukan "kayaknya benar".
 *
 * ⭐ Alur cetak:
 *   web app (punya data sale + tiket) → susun baris → bridge (loopback) → printer
 *
 * ⚠️ Lebar struk dibatasi **32 kolom** (struk thermal 58mm) supaya tidak
 *   terpotong di tepi kertas.
 */

/** Lebar maksimum struk (kolom). */
export const RECEIPT_WIDTH = 32;

/**
 * Format rupiah tanpa desimal.
 *
 * @param {number|string} value
 */
export function formatRupiah(value) {
    const number = Number(value || 0);

    return 'Rp ' + Math.round(number).toLocaleString('id-ID');
}

/**
 * Ratakan baris menjadi lebar tetap, dengan rata kiri/rata kanan.
 *
 * @param {string} label
 * @param {string} right
 * @param {number} width
 */
export function padRow(label, right = '', width = RECEIPT_WIDTH) {
    const left = String(label ?? '');
    const rightText = String(right ?? '');

    if (!rightText) {
        return left.slice(0, width).padEnd(width, ' ');
    }

    const space = Math.max(1, width - left.length - rightText.length);
    const cut = left.length > width - rightText.length - 1
        ? left.slice(0, Math.max(0, width - rightText.length - 1))
        : left;

    return cut + ' '.repeat(space) + rightText;
}

/** Garis pemisah. */
export function separator(char = '-', width = RECEIPT_WIDTH) {
    return char.repeat(width);
}

/**
 * ⭐ Susun baris struk.
 *
 * @param {{sale: object, tickets?: Array<object>, cashier?: string, terminal?: string, printedAt?: string}} input
 * @returns {string[]}
 */
export function buildReceiptLines(input) {
    const sale = (input && input.sale) || {};
    const tickets = (input && input.tickets) || [];
    const items = Array.isArray(sale.items) ? sale.items : [];

    const lines = [];

    lines.push(separator('='));
    lines.push(padRow('TICKETING WAHANA'));
    lines.push(padRow('TKL ECOPARK'));
    lines.push(separator('='));

    lines.push(padRow('No. Invoice', String(sale.invoice_no || '-')));
    lines.push(padRow('Waktu', String(input.printedAt || sale.sale_at || '-')));

    if (input.cashier) {
        lines.push(padRow('Kasir', String(input.cashier)));
    }

    if (input.terminal) {
        lines.push(padRow('Terminal', String(input.terminal)));
    }

    lines.push(separator());

    items.forEach((item) => {
        const name = String(item.product_name || item.product_code || '-');
        const qty = Number(item.quantity || 1);
        const total = Number(item.subtotal ?? (Number(item.unit_price || 0) * qty));

        lines.push(padRow(name, formatRupiah(total)));
        lines.push(padRow(`  ${qty} x ${formatRupiah(item.unit_price || 0)}`));
    });

    if (items.length === 0) {
        lines.push(padRow('(tidak ada item)'));
    }

    lines.push(separator());

    if (Number(sale.deposit_total || 0) > 0) {
        lines.push(padRow('Subtotal', formatRupiah(sale.subtotal)));
        lines.push(padRow('Deposit sewa', formatRupiah(sale.deposit_total)));
    }

    lines.push(padRow('TOTAL', formatRupiah(sale.grand_total)));
    lines.push(padRow('Pembayaran', String(sale.payment_method || '-').toUpperCase()));

    if (tickets.length > 0) {
        lines.push(separator());
        lines.push(padRow('TIKET'));
        tickets.forEach((ticket) => {
            lines.push(padRow(' ', String(ticket.ticket_no || '-')));
        });
    }

    lines.push(separator('='));
    lines.push(padRow('Terima kasih'));

    return lines;
}

/**
 * Bentuk payload untuk bridge `POST /print/receipt`.
 *
 * @param {{sale: object, tickets?: Array<object>, cashier?: string, terminal?: string, printedAt?: string}} input
 * @returns {{lines: string[]}}
 */
export function buildReceiptPayload(input) {
    return { lines: buildReceiptLines(input) };
}

/**
 * ⭐ FASE 7 — Label wahana/gate untuk UI loket.
 *
 * Saldo kartu hanya berlaku untuk **1 wahana** (D1: 1 bucket per
 * `kode_gate`). Jadi kasir WAJIB melihat nama wahana + gate-nya, bukan
 * cuma angka — di daftar saldo per gate maupun di struk.
 *
 * ⭐ Modul ini **murni** (tanpa DOM, tanpa Alpine) ⇒ bisa diuji dengan
 * `node --test` seperti `card-api.js` & `card-gate-flow.js`.
 */

/**
 * Nama wahana untuk 1 `kode_gate`.
 *
 * @param {Array<{kode_gate:number,name?:string,product_name?:string,fee?:number}>} wahana
 * @param {number|string|null|undefined} kodeGate
 * @returns {string} label siap tampil, mis. "Wahana Utama (gate 1)"
 */
export function wahanaLabel(wahana, kodeGate) {
    const gate = Number(kodeGate);

    if (!gate) {
        return '—';
    }

    const list = Array.isArray(wahana) ? wahana : [];
    const found = list.find((w) => Number(w && w.kode_gate) === gate);

    if (!found) {
        // ☐ Gate tidak ada di daftar ⇒ JANGAN menebak nama.
        return 'gate ' + gate;
    }

    const name = String(found.name || found.product_name || '').trim();

    return name ? name + ' (gate ' + gate + ')' : 'gate ' + gate;
}

/**
 * Baris "saldo per gate" untuk UI.
 *
 * @param {Array<{kode_gate:number,balance:number}>} gateBalances
 * @param {Array<{kode_gate:number,name?:string}>} wahana
 * @returns {Array<{kode_gate:number,balance:number,label:string}>}
 */
export function gateBalanceRows(gateBalances, wahana) {
    const list = Array.isArray(gateBalances) ? gateBalances : [];

    return list.map((g) => ({
        kode_gate: Number(g && g.kode_gate) || 0,
        balance: Number(g && g.balance) || 0,
        label: wahanaLabel(wahana, g && g.kode_gate),
    }));
}

/**
 * ⭐ F6.13 — Antrean offline (IndexedDB).
 *
 * Dua store:
 *  - `tickets` — cache tiket dari validasi online terakhir (dipakai untuk
 *    validasi offline). Disimpan dengan `cached_at` → kalau basi, tiket
 *    dianggap tidak dikenal (bukan dianggap sah).
 *  - `queue` — antrean validasi offline yang menunggu sinkron ke server.
 *
 * ⭐ Modul ini TIDAK menyimpan kredensial apa pun: tidak ada token, tidak
 *   ada session, tidak ada key material. Yang disimpan hanya data tiket dan
 *   catatan scan.
 */

const DB_NAME = 'ticketing-offline';
const DB_VERSION = 1;
const STORE_TICKETS = 'tickets';
const STORE_QUEUE = 'queue';

/** ID item antrean. */
function newId() {
    if (globalThis.crypto && typeof globalThis.crypto.randomUUID === 'function') {
        return globalThis.crypto.randomUUID();
    }

    return `q-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`;
}

export class OfflineQueue {
    /** @param {IDBFactory} factory */
    constructor(factory = globalThis.indexedDB) {
        this.factory = factory;
        this.db = null;
    }

    get available() {
        return !!this.factory;
    }

    open() {
        if (this.db) return Promise.resolve(this.db);

        if (!this.available) {
            return Promise.reject(new Error('IndexedDB tidak tersedia di browser ini.'));
        }

        return new Promise((resolve, reject) => {
            const request = this.factory.open(DB_NAME, DB_VERSION);

            request.onupgradeneeded = () => {
                const db = request.result;

                if (!db.objectStoreNames.contains(STORE_TICKETS)) {
                    const tickets = db.createObjectStore(STORE_TICKETS, { keyPath: 'ticket_no' });
                    tickets.createIndex('cached_at', 'cached_at', { unique: false });
                }

                if (!db.objectStoreNames.contains(STORE_QUEUE)) {
                    const queue = db.createObjectStore(STORE_QUEUE, { keyPath: 'id' });
                    queue.createIndex('scanned_at', 'scanned_at', { unique: false });
                }
            };

            request.onsuccess = () => {
                this.db = request.result;
                resolve(this.db);
            };

            request.onerror = () => reject(request.error || new Error('Gagal membuka IndexedDB.'));
        });
    }

    /** Simpan/segarkan cache tiket. */
    async cacheTicket(ticket) {
        if (!ticket || !ticket.ticket_no) return null;

        const db = await this.open();

        const record = {
            ...ticket,
            cached_at: new Date().toISOString(),
        };

        await this._tx(db, STORE_TICKETS, 'readwrite', (store) => store.put(record));

        return record;
    }

    /** Ambil tiket dari cache. */
    async getTicket(ticketNo) {
        const db = await this.open();

        const result = await this._tx(db, STORE_TICKETS, 'readonly', (store) => store.get(ticketNo));

        return result ?? null;
    }

    /** Tandai tiket sudah dipakai **di perangkat ini** (anti pakai ganda offline). */
    async markUsed(ticketNo, at = new Date().toISOString()) {
        const db = await this.open();

        const existing = await this._tx(db, STORE_TICKETS, 'readonly', (store) => store.get(ticketNo));

        if (!existing) return null;

        const updated = { ...existing, local_used_at: at, status: 'redeemed' };

        await this._tx(db, STORE_TICKETS, 'readwrite', (store) => store.put(updated));

        return updated;
    }

    /** Masukkan item ke antrean. */
    async enqueue(item) {
        const db = await this.open();

        const record = { ...item, id: item.id ?? newId(), queued_at: new Date().toISOString() };

        await this._tx(db, STORE_QUEUE, 'readwrite', (store) => store.put(record));

        return record;
    }

    /** Semua item antrean (urutan scan). */
    async listQueue() {
        const db = await this.open();

        const items = await this._tx(db, STORE_QUEUE, 'readonly', (store) => store.getAll());

        return (items ?? []).sort((a, b) => String(a.scanned_at).localeCompare(String(b.scanned_at)));
    }

    /** Hapus item yang sudah berhasil disinkronkan. */
    async removeItems(ids) {
        const db = await this.open();

        const list = Array.isArray(ids) ? ids : [ids];

        await this._tx(db, STORE_QUEUE, 'readwrite', (store) => {
            list.forEach((id) => store.delete(id));
        });

        return list.length;
    }

    async count() {
        const db = await this.open();

        return this._tx(db, STORE_QUEUE, 'readonly', (store) => store.count());
    }

    /** Hapus semua (dipakai saat logout / reset perangkat). */
    async clear() {
        const db = await this.open();

        await this._tx(db, STORE_QUEUE, 'readwrite', (store) => store.clear());
        await this._tx(db, STORE_TICKETS, 'readwrite', (store) => store.clear());
    }

    /** Jalankan satu operasi dalam transaksi; resolve dengan hasil request. */
    _tx(db, storeName, mode, run) {
        return new Promise((resolve, reject) => {
            const transaction = db.transaction(storeName, mode);
            const store = transaction.objectStore(storeName);

            let request;

            try {
                request = run(store);
            } catch (error) {
                reject(error);
                return;
            }

            transaction.oncomplete = () => resolve(request ? request.result : undefined);
            transaction.onerror = () => reject(transaction.error || new Error('Transaksi IndexedDB gagal.'));
            transaction.onabort = () => reject(transaction.error || new Error('Transaksi IndexedDB dibatalkan.'));
        });
    }
}

export { DB_NAME, DB_VERSION, STORE_TICKETS, STORE_QUEUE };

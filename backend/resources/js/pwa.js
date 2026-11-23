/**
 * ⭐ F6.12 — Entry point WEB APP (PWA) untuk halaman gate & loket.
 *
 * Terpisah dari `app.js` (bundle admin) supaya halaman gate/loket ringan
 * dan tidak menarik dependensi admin.
 */

import './bootstrap';
import Alpine from 'alpinejs';

import QRCode from 'qrcode';

import { bridgeFetch, bridgeHealth } from './bridge-client';
import { createScanner, extractTicketCode } from './qr-scanner';
import { OfflineQueue } from './offline-queue';
import { buildReceiptPayload, formatRupiah as rupiah } from './receipt';
import { RC, buildBatchRef, buildQueueItem, validateOffline } from './offline-validator';
import {
    FLUSH_TICK_SECONDS,
    afterFailedFlush,
    afterSuccessfulFlush,
    shouldAutoFlush,
} from './flush-scheduler';

window.Alpine = Alpine;

/** Ambil token CSRF dari meta tag. */
function csrfToken() {
    const el = document.querySelector('meta[name="csrf-token"]');
    return el ? el.getAttribute('content') || '' : '';
}

/**
 * ⭐ P0-4 — Timeout request (detik).
 *
 * ⭐ Kenapa wajib: tanpa timeout, `fetch` yang menggantung (server lokal
 *   restart / query berat / koneksi putus) membuat state `busy` **macet
 *   selamanya** ⇒ operator gate tidak bisa scan apa-apa lagi ⇒ req apa pun
 *   berikutnya diabaikan. Timeout mengubah "menggantung" jadi "gagal cepat"
 *   ⇒ UI tetap bisa dipakai ✓.
 */
export const REQUEST_TIMEOUT_MS = 10000;

/**
 * POST JSON ke server (web app API).
 * Error dikembalikan sebagai nilai — tidak dilempar.
 */
async function postJson(url, body, timeoutMs = REQUEST_TIMEOUT_MS) {
    // ⭐ AbortController: batalkan request kalau lewat batas waktu.
    const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
    let timer = null;

    if (controller) {
        timer = setTimeout(() => controller.abort(), timeoutMs);
    }

    try {
        const response = await fetch(url, {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json',
                Accept: 'application/json',
                'X-CSRF-TOKEN': csrfToken(),
            },
            body: JSON.stringify(body),
            signal: controller ? controller.signal : undefined,
        });

        let json = null;
        try {
            json = await response.json();
        } catch (e) {
            json = null;
        }

        return {
            ok: response.ok,
            status: response.status,
            body: json,
            message: json && json.response ? json.response.message : null,
        };
    } catch (error) {
        // ⭐ status 0 dipakai flow OFFLINE ✓ (server mati / timeout).
        const timedOut = error && error.name === 'AbortError';

        return {
            ok: false,
            status: 0,
            body: null,
            message: timedOut
                ? 'Server tidak merespons (timeout). Mode offline aktif.'
                : 'Server tidak bisa dihubungi. Mode offline aktif.',
            error: timedOut ? 'timeout' : 'jaringan',
        };
    } finally {
        if (timer) clearTimeout(timer);
    }
}

const HISTORY_KEY = 'ticketing.gate.history.v1';

Alpine.data('gateApp', () => ({
    terminal: '',
    ticketNo: '',
    ticket: null,
    message: null,
    tone: 'info',
    busy: false,
    cameraError: null,
    cameraOn: false,
    bridge: { online: false, label: 'Bridge: belum dicek' },
    history: [],
    scanner: null,
    // ⭐ P0-4 — penjadwal flush (retry berkala, bukan hanya event `online`)
    flushAttempt: 0,
    nextFlushAt: 0,
    flushTimer: null,

    // ⭐ F6.13 — antrean offline
    queue: new OfflineQueue(),
    pendingSync: 0,
    offlineMode: false,

    async init() {
        this.loadHistory();
        this.checkBridge();

        try {
            await this.queue.open();
            this.pendingSync = await this.queue.count();
        } catch (e) {
            this.queue = null;
        }

        // ⭐ Saat koneksi kembali, antrean langsung dikirim.
        window.addEventListener('online', () => this.flushQueue());

        // ⭐ P0-4 — flush juga saat app kembali ke foreground (operator buka
        //   PWA lagi setelah server sempat mati) & pemeriksaan berkala.
        document.addEventListener('visibilitychange', () => {
            if (document.visibilityState === 'visible') {
                this.flushQueue();
            }
        });

        window.addEventListener('focus', () => this.flushQueue());

        this.flushQueue();

        // ⭐ P0-4 — pemeriksaan berkala dengan backoff.
        //   Event `online` TIDAK cukup: WiFi tetap nyala tapi server lokal
        //   restart ⇒ event tidak pernah datang ⇒ antrean tersangkut ✗
        this.flushTimer = setInterval(() => this.maybeAutoFlush(), FLUSH_TICK_SECONDS * 1000);

        // ⭐ Service worker minta flush (background sync).
        if (navigator.serviceWorker && 'serviceWorker' in navigator) {
            navigator.serviceWorker.addEventListener('message', (event) => {
                if (event.data && event.data.type === 'flush-offline-queue') {
                    this.flushQueue();
                }
            });
        }
    },

    // ── bridge ──────────────────────────────────────────────────────
    async checkBridge() {
        const res = await bridgeHealth();
        this.bridge.online = res.ok;
        this.bridge.label = res.ok ? 'Bridge: online' : 'Bridge: offline';
    },

    async openGate() {
        const res = await bridgeFetch('/barrier/open', { method: 'POST', body: {} });

        if (res.ok) {
            this.tone = 'ok';
            this.message = 'Gerbang dibuka.';
        } else {
            this.tone = 'error';
            this.message = res.error || 'Gagal membuka gerbang.';
        }
    },

    // ── kamera / scan ───────────────────────────────────────────────
    startCamera() {
        const video = this.$refs.video;
        const canvas = this.$refs.canvas;

        if (!video || !canvas) return;

        this.cameraError = null;

        this.scanner = createScanner({
            video,
            canvas,
            onResult: (raw) => this.onScanned(raw),
            onError: (message) => {
                this.cameraError = message;
                this.cameraOn = false;
            },
        });

        this.scanner.start();
        this.cameraOn = true;
    },

    stopCamera() {
        if (this.scanner) {
            this.scanner.stop();
            this.scanner = null;
        }
        this.cameraOn = false;
    },

    onScanned(raw) {
        const code = extractTicketCode(raw);
        this.ticketNo = code;
        this.inquiry();
    },

    // ── tiket ───────────────────────────────────────────────────────
    async inquiry() {
        if (!this.ticketNo || this.busy) return;
        if (!this.terminal) {
            this.tone = 'error';
            this.message = 'Pilih terminal terlebih dahulu.';
            return;
        }

        this.busy = true;
        this.message = null;

        const res = await postJson('/api/web/gate/ticket/inquiry', {
            ticket_no: this.ticketNo,
            terminal: this.terminal,
        });

        this.busy = false;

        // ⭐ Server mati (status 0) → Validasi OFFLINE dari cache lokal.
        if (res.status === 0) {
            await this.inquiryOffline();
            return;
        }

        if (!res.ok) {
            this.tone = 'error';
            this.message = res.message || 'Gagal memvalidasi tiket.';
            return;
        }

        const code = res.body && res.body.response ? res.body.response.code : 0;
        this.ticket = res.body ? res.body.data : null;

        if (code === 0 || code === 200) {
            this.tone = 'ok';
            this.message = 'Tiket valid.';
            this.offlineMode = false;

            // ⭐ Cache tiket untuk validasi offline nanti.
            if (this.ticket && this.queue) {
                await this.queue.cacheTicket({
                    ticket_no: this.ticket.ticket_no,
                    expired_at: this.ticket.expired_at ?? null,
                    redeemed_at: this.ticket.redeemed_at ?? null,
                });
            }

            // ⭐ P0-4 — server hidup ⇒ antrean offline (jika ada) langsung
            //   dikirim. Ini menutup kasus "WiFi nyala tapi server sempat mati".
            if (this.pendingSync > 0) {
                this.flushQueue();
            }
        } else {
            this.tone = 'error';
            this.message = (res.body && res.body.response && res.body.response.message) || 'Tiket tidak valid.';
        }
    },

    /**
     * ⭐ Validasi offline: pakai cache tiket terakhir yang diketahui sah.
     */
    async inquiryOffline() {
        this.offlineMode = true;

        if (!this.queue) {
            this.tone = 'error';
            this.message = 'Server tidak bisa dihubungi dan penyimpanan offline tidak tersedia.';
            return;
        }

        const cached = await this.queue.getTicket(this.ticketNo);
        const result = validateOffline(cached, { now: Date.now() });

        if (result.code === RC.OK) {
            this.ticket = cached;
            this.tone = 'warn';
            this.message = 'Tiket valid (offline) — hasil menunggu sinkron ke server.';
            return;
        }

        this.tone = 'error';
        this.message = result.message;
    },

    async redeem() {
        if (!this.ticketNo || this.busy) return;

        this.busy = true;

        const res = await postJson('/api/web/gate/ticket/redeem', {
            ticket_no: this.ticketNo,
            terminal: this.terminal,
        });

        this.busy = false;

        // ⭐ Server mati → validasi offline + masuk antrean (menunggu sinkron).
        if (res.status === 0) {
            await this.redeemOffline();
            return;
        }

        const code = res.body && res.body.response ? res.body.response.code : 0;

        if (res.ok && (code === 0 || code === 200)) {
            this.tone = 'ok';
            this.message = 'Tiket dipakai. Silakan buka gerbang.';
            this.pushHistory({ ticket_no: this.ticketNo, ok: true, at: Date.now() });
            this.ticketNo = '';
            this.ticket = null;
        } else {
            this.tone = 'error';
            this.message = (res.body && res.body.response && res.body.response.message) || 'Gagal redeem tiket.';
            this.pushHistory({ ticket_no: this.ticketNo, ok: false, at: Date.now() });
        }
    },

    /**
     * ⭐ Redeem offline: validasi lokal → tandai dipakai → masuk antrean.
     *
     * Tiket yang sudah dipakai di perangkat ini akan ditolak (anti pakai
     * ganda walau server mati).
     */
    async redeemOffline() {
        this.offlineMode = true;

        if (!this.queue) {
            this.tone = 'error';
            this.message = 'Server tidak bisa dihubungi dan penyimpanan offline tidak tersedia.';
            return;
        }

        const cached = await this.queue.getTicket(this.ticketNo);
        const result = validateOffline(cached, { now: Date.now() });

        if (result.code !== RC.OK) {
            this.tone = 'error';
            this.message = result.message;
            this.pushHistory({ ticket_no: this.ticketNo, ok: false, at: Date.now(), offline: true });
            return;
        }

        await this.queue.markUsed(this.ticketNo);

        const item = buildQueueItem({
            ticket_no: this.ticketNo,
            terminal: this.terminal,
            action: 'redeem',
        });

        await this.queue.enqueue(item);
        this.pendingSync = await this.queue.count();

        // ⭐ Minta browser menjalankan flush saat koneksi kembali (kalau didukung).
        this.requestBackgroundSync();

        this.tone = 'warn';
        this.message = `Validasi offline tersimpan — menunggu sinkron (${this.pendingSync} antrean).`;
        this.pushHistory({ ticket_no: this.ticketNo, ok: true, at: Date.now(), offline: true });
        this.ticketNo = '';
        this.ticket = null;
    },

    /** ⭐ Daftarkan Background Sync (opsional — browser fallback ke event `online`). */
    async requestBackgroundSync() {
        try {
            if (!('serviceWorker' in navigator)) return;

            const registration = await navigator.serviceWorker.ready;

            if (registration.sync && typeof registration.sync.register === 'function') {
                await registration.sync.register('ticketing-offline-queue');
            }
        } catch (e) {
            /* tidak didukung / ditolak → fallback event `online` tetap jalan */
        }
    },

    /**
     * ⭐ Kirim antrean offline ke server (kontrak F3 `device_sync_batches`).
     */
    /**
     * ⭐ P0-4 — Flush otomatis bila ada antrean & backoff sudah jatuh tempo.
     *
     * @returns {boolean} true kalau flush dicoba.
     */
    maybeAutoFlush() {
        const pending = Number(this.pendingSync) || 0;

        if (!shouldAutoFlush({
            pendingCount: pending,
            attempt: this.flushAttempt,
            nextAllowedAt: this.nextFlushAt,
            now: Date.now(),
        })) {
            return false;
        }

        this.flushQueue();

        return true;
    },

    async flushQueue() {
        if (!this.queue) return;

        let items = [];

        try {
            items = await this.queue.listQueue();
        } catch (e) {
            return;
        }

        if (!items.length) {
            this.pendingSync = 0;
            return;
        }

        const batchRef = buildBatchRef(items, this.terminal || 'unknown');

        const res = await postJson('/api/web/gate/sync/batch', {
            batch_ref: batchRef,
            terminal: this.terminal,
            device_id: this.terminal,
            items: items.map((item) => ({
                type: item.type,
                reff_no: item.reff_no,
                ticket_no: item.ticket_no,
                scanned_at: item.scanned_at,
            })),
        });

        if (!res.ok) {
            // ⭐ Server masih tak bisa dihubungi → antrean tetap tersimpan
            //   dan we'll coba lagi dengan backoff (P0-4).
            const next = afterFailedFlush({ attempt: this.flushAttempt, now: Date.now() });

            this.flushAttempt = next.attempt;
            this.nextFlushAt = next.nextAllowedAt;

            return;
        }

        // ⭐ P0-4 — server bisa dihubungi ⇒ antrean bisa dikirim.
        //   Backoff direset supaya kegagalan berikutnya mulai dari awal.
        this.flushAttempt = 0;
        this.nextFlushAt = 0;

        const results = (res.body && res.body.data && res.body.data.results) || [];
        const accepted = [];
        const rejected = [];
        const processed = [];

        items.forEach((item, index) => {
            const result = results[index];
            processed.push(item.id);

            if (result && result.code === 0) {
                accepted.push(item.id);
            } else {
                rejected.push({
                    ticket_no: item.ticket_no,
                    message: (result && result.message) || 'Ditolak server.',
                    gate_code: result ? result.gate_code : null,
                });
            }
        });

        // ⭐ Item yang ditolak server TIDAK boleh menggantung di antrean
        //   (bakal dikirim selamanya) — tapi dicatat di riwayat ✓.
        await this.queue.removeItems(processed);

        // ⭐ Item yang ditolak server tetap dicatat di riwayat (tidak hilang diam-diam).
        rejected.forEach((item) => {
            this.pushHistory({
                ticket_no: item.ticket_no,
                ok: false,
                at: Date.now(),
                conflict: true,
                message: item.message,
            });
        });

        this.pendingSync = await this.queue.count();

        if (rejected.length) {
            this.tone = 'error';
            this.message = `${accepted.length} antrean tersinkron, ${rejected.length} ditolak server (lihat riwayat).`;
        } else if (accepted.length) {
            this.tone = 'ok';
            this.message = `${accepted.length} validasi offline tersinkron ke server.`;
        }
    },

    // ── riwayat (lokal) ─────────────────────────────────────────────
    loadHistory() {
        try {
            const raw = window.localStorage.getItem(HISTORY_KEY);
            this.history = raw ? JSON.parse(raw) : [];
        } catch (e) {
            this.history = [];
        }
    },

    pushHistory(entry) {
        this.history = [entry, ...this.history].slice(0, 10);

        try {
            window.localStorage.setItem(HISTORY_KEY, JSON.stringify(this.history));
        } catch (e) {
            /* storage penuh / diblokir → riwayat tidak persisten, tidak fatal */
        }
    },
}));

Alpine.data('loketApp', () => ({
    bridge: { online: false, label: 'Bridge: belum dicek' },
    message: null,
    tone: 'info',

    // ⭐ F6.14 — katalog + shift kasir + penjualan
    terminal: '',
    products: [],
    categories: [],
    cart: [],
    shift: null,
    paymentMethod: 'cash',
    openingCash: 0,
    closingCash: 0,
    lastSale: null,
    ticketQr: [],
    busy: false,
    loadingCatalog: false,
    cashierName: '',

    init() {
        this.checkBridge();
        this.loadCatalog();
        // ⭐ Shift TIDAK dibuka otomatis — kasir menekan "Buka Shift" sendiri
        //   (modal awal harus diketik sadar, bukan default 0).
    },

    async checkBridge() {
        const res = await bridgeHealth();
        this.bridge.online = res.ok;
        this.bridge.label = res.ok ? 'Bridge: online' : 'Bridge: offline';
    },

    // ── katalog ─────────────────────────────────────────────────────
    async loadCatalog() {
        this.loadingCatalog = true;

        try {
            const response = await fetch('/api/web/loket/catalog', {
                headers: { Accept: 'application/json' },
                credentials: 'same-origin',
            });

            if (!response.ok) {
                this.tone = 'error';
                this.message = 'Katalog tidak bisa dimuat. Periksa sesi login.';
                return;
            }

            const body = await response.json();

            this.products = (body.data && body.data.products) || [];
            this.categories = (body.data && body.data.categories) || [];
        } catch (e) {
            this.tone = 'error';
            this.message = 'Katalog tidak bisa dimuat (server tidak bisa dihubungi).';
        } finally {
            this.loadingCatalog = false;
        }
    },

    categoryName(id) {
        const found = this.categories.find((c) => c.id === id);

        return found ? found.name : 'Umum';
    },

    // ── keranjang ───────────────────────────────────────────────────
    addToCart(product) {
        const existing = this.cart.find((item) => item.product_id === product.id);

        if (existing) {
            existing.quantity += 1;
        } else {
            this.cart.push({
                product_id: product.id,
                code: product.code,
                name: product.name,
                unit_price: product.price,
                quantity: 1,
            });
        }
    },

    removeFromCart(index) {
        this.cart.splice(index, 1);
    },

    setQuantity(index, delta) {
        const item = this.cart[index];

        if (!item) return;

        item.quantity += delta;

        if (item.quantity <= 0) {
            this.cart.splice(index, 1);
        }
    },

    get cartTotal() {
        return this.cart.reduce((sum, item) => sum + item.unit_price * item.quantity, 0);
    },

    /**
     * ⭐ Format rupiah untuk template.
     *
     * ⭐ Method ini memanggil helper dari `receipt.js` (satu sumber ✓) —
     *   import modul **tidak** otomatis masuk scope Alpine, jadi harus
     *   diekspos lewat method ✓.
     */
    formatRupiah(value) {
        return rupiah(value);
    },

    // ── shift kasir ─────────────────────────────────────────────────
    async openShift() {
        this.busy = true;

        const res = await postJson('/api/web/loket/session/open', {
            terminal: this.terminal,
            opening_cash: Number(this.openingCash || 0),
        });

        this.busy = false;

        if (!res.ok) {
            this.tone = 'error';
            this.message = res.message || 'Gagal membuka shift.';
            return;
        }

        this.shift = res.body.data.session;
        this.tone = 'ok';
        this.message = 'Shift kasir dibuka.';
    },

    async closeShift() {
        this.busy = true;

        const res = await postJson('/api/web/loket/session/close', {
            terminal: this.terminal,
            closing_cash: Number(this.closingCash || 0),
        });

        this.busy = false;

        if (!res.ok) {
            this.tone = 'error';
            this.message = res.message || 'Gagal menutup shift.';
            return;
        }

        this.shift = res.body.data.session;
        this.tone = 'ok';
        this.message = 'Shift kasir ditutup.';
    },

    // ── penjualan ───────────────────────────────────────────────────
    async checkout() {
        if (!this.terminal) {
            this.tone = 'error';
            this.message = 'Pilih terminal terlebih dahulu.';
            return;
        }

        if (!this.shift || this.shift.status !== 'open') {
            this.tone = 'error';
            this.message = 'Shift kasir belum dibuka.';
            return;
        }

        if (this.cart.length === 0) {
            this.tone = 'error';
            this.message = 'Keranjang masih kosong.';
            return;
        }

        this.busy = true;

        const res = await postJson('/api/web/loket/sale', {
            terminal: this.terminal,
            payment_method: this.paymentMethod,
            items: this.cart.map((item) => ({
                product_id: item.product_id,
                quantity: item.quantity,
            })),
            // ⭐ Idempotensi: key sama tidak akan menggandakan penjualan.
            idempotency_key: `loket-${this.terminal}-${Date.now()}-${Math.random().toString(16).slice(2, 8)}`,
        });

        this.busy = false;

        if (!res.ok) {
            this.tone = 'error';
            this.message = res.message || 'Penjualan gagal.';
            return;
        }

        this.lastSale = res.body.data.sale;
        this.tone = 'ok';
        this.message = `Penjualan ${res.body.data.sale.invoice_no} berhasil.`;
        this.cart = [];

        // ⭐ Tampilkan QR tiap tiket yang terbit.
        this.ticketQr = await Promise.all((res.body.data.tickets || []).map(async (ticket) => ({
            ticket_no: ticket.ticket_no,
            amount: ticket.amount,
            expired_at: ticket.expired_at,
            url: await QRCode.toDataURL(ticket.qr_payload || ticket.ticket_no, { width: 220, margin: 1 }),
        })));
    },

    // ── cetak struk (F6.15) ─────────────────────────────────────────
    /**
     * ⭐ Cetak struk: susun baris → bridge (loopback) → printer.
     *
     * ⭐ Printer tidak pernah dihubungi langsung dari browser ✓ — hanya lewat
     *   bridge (satu-satunya yang boleh bicara ke hardware ✓).
     */
    async printReceipt() {
        if (!this.lastSale) {
            this.tone = 'error';
            this.message = 'Belum ada penjualan untuk dicetak.';
            return;
        }

        this.busy = true;

        const payload = buildReceiptPayload({
            sale: this.lastSale,
            tickets: this.ticketQr,
            cashier: this.cashierName,
            terminal: this.terminal,
            printedAt: new Date().toLocaleString('id-ID'),
        });

        const res = await bridgeFetch('/print/receipt', {
            method: 'POST',
            body: payload,
        });

        this.busy = false;

        // ⭐ `bridgeFetch` mengembalikan payload di `res.data` (bukan `res.body`).
        if (res.ok && res.data && res.data.printed) {
            this.tone = 'ok';
            this.message = `Struk tercetak (${res.data.bytes} byte).`;
            return;
        }

        this.tone = 'error';
        this.message = (res.data && res.data.error) || res.error || 'Gagal mencetak struk.';
    },
}));

Alpine.start();

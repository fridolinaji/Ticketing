/**
 * ⭐ F6.12 — Entry point WEB APP (PWA) untuk halaman gate & loket.
 *
 * Terpisah dari `app.js` (bundle admin) supaya halaman gate/loket ringan
 * dan tidak menarik dependensi admin.
 */

import './bootstrap';
import Alpine from 'alpinejs';

import { bridgeFetch, bridgeHealth } from './bridge-client';
import { createScanner, extractTicketCode } from './qr-scanner';

window.Alpine = Alpine;

/** Ambil token CSRF dari meta tag. */
function csrfToken() {
    const el = document.querySelector('meta[name="csrf-token"]');
    return el ? el.getAttribute('content') || '' : '';
}

/**
 * POST JSON ke server (web app API).
 * Error dikembalikan sebagai nilai — tidak dilempar.
 */
async function postJson(url, body) {
    try {
        const response = await fetch(url, {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json',
                Accept: 'application/json',
                'X-CSRF-TOKEN': csrfToken(),
            },
            body: JSON.stringify(body),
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
        return {
            ok: false,
            status: 0,
            body: null,
            message: 'Server tidak bisa dihubungi. Mode offline aktif.',
        };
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

    init() {
        this.loadHistory();
        this.checkBridge();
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
        } else {
            this.tone = 'error';
            this.message = (res.body && res.body.response && res.body.response.message) || 'Tiket tidak valid.';
        }
    },

    async redeem() {
        if (!this.ticketNo || this.busy) return;

        this.busy = true;

        const res = await postJson('/api/web/gate/ticket/redeem', {
            ticket_no: this.ticketNo,
            terminal: this.terminal,
        });

        this.busy = false;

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

    init() {
        this.checkBridge();
    },

    async checkBridge() {
        const res = await bridgeHealth();
        this.bridge.online = res.ok;
        this.bridge.label = res.ok ? 'Bridge: online' : 'Bridge: offline';
    },
}));

Alpine.start();

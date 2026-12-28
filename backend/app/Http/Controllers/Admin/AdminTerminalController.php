<?php

namespace App\Http\Controllers\Admin;

use App\Exceptions\DevicePairingException;
use App\Http\Controllers\Controller;
use App\Models\GateSector;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Services\Audit\CryptoAuditLogger;
use App\Services\Device\DevicePairingService;
use Illuminate\Http\RedirectResponse;
use Illuminate\Http\Request;
use Illuminate\View\View;

/**
 * ⭐ F8.5 — Halaman master data Terminal (+ Gate sebagai filter preset).
 *
 * ⭐ **Terminal & Gate = SATU halaman.** Di sistem existing (Dolan) juga
 *   begitu: `/terminal` dengan filter tipe. Gate hanyalah terminal bertipe
 *   `Gate` ⇒ menu "Gate" = link preset `/admin/terminal?type=gate`.
 *   Dua halaman terpisah berarti dua tempat yang harus disinkronkan.
 *
 * ⭐ **Tenant dari SESI** — semua query difilter `merchant_id` user, bukan
 *   dari input. Update terminal milik tenant lain ⇒ **404** (bukan 403),
 *   supaya keberadaan objek tidak bocor.
 */
class AdminTerminalController extends Controller
{
    public function index(Request $request): View
    {
        $user = $request->user();
        $merchantId = (int) $user->merchant_id;

        // ⭐ Filter tipe — menu "Gate" mengirim ?type=gate.
        //
        // ⚠️ `terminal_types.code` berisi **ANGKA** dari wire contract existing
        //    (EDC=1, Gate=2, POS=4, Kiosk=5, Locker=6, Dashboard=7), sedangkan
        //    penamaan human-readable ada di kolom `name` ("Gate"). Jadi filter
        //    WAJIB mencocokkan `name`, bukan `code` — kalau `code`, filter
        //    "gate" tidak akan pernah match.
        $typeFilter = trim((string) $request->query('type', ''));
        $typeName = $typeFilter !== '' ? strtolower($typeFilter) : null;

        $terminals = Terminal::query()
            ->where('merchant_id', $merchantId)
            ->when($typeName !== null, function ($q) use ($typeName) {
                $q->whereHas('terminalType', fn ($t) => $t->whereRaw('LOWER(name) = ?', [$typeName]));
            })
            ->with(['terminalType'])
            ->orderBy('terminal_code')
            ->get();

        $types = TerminalType::query()->orderBy('code')->get();

        // Relasi produk per gate (gate_sectors) — untuk lihat wahana yang dijual.
        $gateSectors = GateSector::query()
            ->where('merchant_id', $merchantId)
            ->get()
            ->groupBy('terminal_id');

        // ⭐ FASE 5 — daftar sektor (wahana) untuk form mapping terminal → wahana.
        //   Sektor = 1 `kode_gate`; 1 wahana = 1 bucket (R1/D1).
        $sectors = ProductSector::query()
            // ⭐ Kolom WAJIB qualify — `merchant_id` & `active` ada di
            //   `products` DAN `product_sectors` ⇒ tanpa qualify ⇒ SQL ambigu.
            ->where('product_sectors.merchant_id', $merchantId)
            ->where('product_sectors.active', true)
            ->join('products as p', 'p.id', '=', 'product_sectors.product_id')
            ->orderBy('product_sectors.kode_gate')
            ->get([
                'product_sectors.id',
                'product_sectors.kode_gate',
                'product_sectors.sector_name',
                'product_sectors.quota_number',
                'p.name as product_name',
            ]);

        return view('admin.terminal', [
            'terminals'   => $terminals,
            'types'       => $types,
            'gateSectors' => $gateSectors,
            'sectors'     => $sectors,
            'typeFilter'  => $typeName,
            'userName'    => (string) ($user->name ?: $user->username),
            'roleName'    => (string) ($user->role_name ?? ''),
        ]);
    }

    /**
     * Menu "Gate" — halaman Terminal dengan filter preset tipe `Gate`.
     *
     * ⭐ Gate BUKAN entitas terpisah: gate = terminal bertipe `Gate`.
     *   Halaman ini memakai controller & query yang sama dengan `/admin/terminal`,
     *   jadi tidak ada CRUD dobel yang bisa tidak sinkron.
     *   Permission tetap terpisah (`master.gate` vs `master.terminal`).
     */
    public function gateIndex(Request $request): View
    {
        $request->merge(['type' => 'gate']);

        return $this->index($request);
    }

    /**
     * Buat terminal baru.
     */
    public function store(Request $request): RedirectResponse
    {
        $user = $request->user();

        $data = $request->validate([
            'terminal_code'    => ['required', 'string', 'max:50', 'unique:terminals,terminal_code'],
            'name'             => ['required', 'string', 'max:150'],
            'terminal_type_id' => ['required', 'integer', 'exists:terminal_types,id'],
            'bank_code'        => ['nullable', 'string', 'max:50'],
            'bank_mid'         => ['nullable', 'string', 'max:50'],
            'bank_tid'         => ['nullable', 'string', 'max:50'],
            'online'           => ['nullable', 'boolean'],
            'active'           => ['nullable', 'boolean'],
        ]);

        Terminal::create([
            'merchant_id'      => (int) $user->merchant_id,
            'terminal_type_id' => (int) $data['terminal_type_id'],
            'terminal_code'    => $data['terminal_code'],
            'name'             => $data['name'],
            'bank_code'        => $data['bank_code'] ?? null,
            'bank_mid'         => $data['bank_mid'] ?? null,
            'bank_tid'         => $data['bank_tid'] ?? null,
            'online'           => $request->boolean('online'),
            'active'           => $request->boolean('active'),
        ]);

        return back()->with('status', 'Terminal berhasil ditambahkan.');
    }

    /**
     * Ubah terminal.
     *
     * ⭐ 404 bila terminal bukan milik tenant ini (anti cross-tenant).
     */
    public function update(Request $request, int $terminal): RedirectResponse
    {
        $user = $request->user();

        $model = Terminal::query()
            ->where('merchant_id', (int) $user->merchant_id)
            ->findOrFail($terminal);

        $data = $request->validate([
            'name'             => ['required', 'string', 'max:150'],
            'terminal_type_id' => ['required', 'integer', 'exists:terminal_types,id'],
            'bank_code'        => ['nullable', 'string', 'max:50'],
            'bank_mid'         => ['nullable', 'string', 'max:50'],
            'bank_tid'         => ['nullable', 'string', 'max:50'],
            'online'           => ['nullable', 'boolean'],
            'active'           => ['nullable', 'boolean'],
            // ⭐⭐⭐ Profil I/O (28 Des 2026) — JSON bebas (reader & palang).
            //   Kosongkan = hapus profil (device pakai default/heuristik).
            'io_profile'       => ['nullable', 'string', 'max:4000'],
        ]);

        $model->update([
            'name'             => $data['name'],
            'terminal_type_id' => (int) $data['terminal_type_id'],
            'bank_code'        => $data['bank_code'] ?? null,
            'bank_mid'         => $data['bank_mid'] ?? null,
            'bank_tid'         => $data['bank_tid'] ?? null,
            'online'           => $request->boolean('online'),
            'active'           => $request->boolean('active'),
        ]);

        // ⭐⭐⭐ Simpan profil I/O (kalau ada isiannya).
        $rawProfile = trim((string) ($data['io_profile'] ?? ''));
        if ($rawProfile !== '') {
            $decoded = json_decode($rawProfile, true);
            if (! is_array($decoded)) {
                return back()
                    ->withInput()
                    ->withErrors(['io_profile' => 'Profil I/O harus berupa JSON yang valid.']);
            }
            \App\Models\TerminalIoProfile::saveForTerminal(
                (int) $model->id,
                (int) $model->merchant_id,
                $decoded,
                (int) $user->id,
            );
        } else {
            \App\Models\TerminalIoProfile::query()
                ->where('terminal_id', $model->id)
                ->delete();
        }

        return back()->with('status', 'Terminal berhasil diperbarui.');
    }

    /**
     * ⭐ FASE 5 — Writer mapping `gate_sectors` (terminal → wahana).
     *
     *Selama ini `gate_sectors` **hanya dibaca**. Tanpa writer, admin tak
     * punya cara memetakan gerbang ke wahana ⇒ `GateScopeResolver` selalu
     * fail-closed dan gate tak pernah bisa dipakai.
     *
     * ⭐ **R2 ditegakkan:** terminal bertipe `Gate` → **maks 1 wahana**.
     * Mapping kedua ke terminal Gate yang sama **ditolak** (bukan
     * ditimpa diam-diam) — supaya 1 terminal tak jadi milik 2 wahana.
     *
     * ⭐ **R1 ditegakkan** (tak di DB): `product_sectors` punya UNIQUE
     * `(merchant_id, kode_gate)` ⇒ 1 wahana = 1 `kode_gate` sudah dijamin
     * skema. Di sini cukup dijaga supaya penolakan R1 (di
     * `AdminWahanaController`) errornya jelas, bukan 500.
     *
     * Tenant dari SESI — terminal/sektor tenant lain ⇒ **404**.
     */
    public function storeGateSector(Request $request, int $terminal): RedirectResponse
    {
        $user = $request->user();
        $merchantId = (int) $user->merchant_id;

        $model = Terminal::query()
            ->where('merchant_id', $merchantId)
            ->findOrFail($terminal);

        $data = $request->validate([
            'product_sector_id' => ['required', 'integer', 'exists:product_sectors,id'],
            'quota_number'      => ['nullable', 'integer', 'min:0'],
        ]);

        // ⭐ Se sektor harus milik tenant yang sama.
        $sector = ProductSector::query()
            ->where('merchant_id', $merchantId)
            ->findOrFail((int) $data['product_sector_id']);

        // ⭐ R2 — terminal bertipe GATE hanya boleh punya SATU wahana.
        // ⭐ Gate ATAU Loket hanya boleh dipetakan ke SATU wahana.
        //   (Loket ikut aturan ini supaya `claim()` tak pernah ambigu ⇒ 409.)
        $isGate = $this->isGateOrLoket($model);

        if ($isGate) {
            $existing = GateSector::query()
                ->where('merchant_id', $merchantId)
                ->where('terminal_id', $model->id)
                ->where('product_sector_id', '!=', $sector->id)
                ->count();

            if ($existing > 0) {
                // ⭐ Gagal ⇒ pesan JELAS (R2), bukan diam-diam menimpa.
                return back()
                    ->withInput()
                    ->withErrors([
                        'product_sector_id' => 'Terminal tipe Gate atau Loket hanya boleh dipetakan ke SATU wahana '
                            .'(R2). Hapus mapping lama dulu kalau mau ganti wahana.',
                    ]);
            }
        }

        GateSector::updateOrCreate(
            [
                'merchant_id'       => $merchantId,
                'terminal_id'       => (int) $model->id,
                'product_sector_id' => (int) $sector->id,
            ],
            ['quota_number' => (int) ($data['quota_number'] ?? $sector->quota_number)],
        );

        return back()->with('status', 'Mapping gerbang → wahana tersimpan.');
    }

    /**
     * ⭐ FASE 4 (Opsi A) — Terbitkan KODE PAIRING untuk satu terminal Gate.
     *
     * Admin/teknisi klik "Kode pairing" di halaman Terminal ⇒ server membuat
     * kode 8 karakter yang berlaku 24 JAM & hanya bisa dipakai SEKALI.
     *
     * ⭐ Kode ditampilkan **SEKALI** (flash message) — setelah itu tidak bisa
     *   dibaca lagi, karena di DB hanya tersimpan HASH (bcrypt).
     *
     * ⭐ Panel admin TIDAK PERNAH menampilkan device token / shared key —
     *   itu hanya dikirim ke device lewat endpoint pairing.
     */
    public function pairingCode(Request $request, int $terminal): RedirectResponse
    {
        $user = $request->user();
        $merchantId = (int) $user->merchant_id;

        // ⭐ Tenant isolation — terminal tenant lain ⇒ 404 (bukan 403).
        $model = Terminal::query()
            ->where('merchant_id', $merchantId)
            ->findOrFail($terminal);

        // ⭐ 23 Des 2026 (Opsi B): Gate ATAU Loket (alat kasir).
        if (! $this->isGateOrLoket($model)) {
            return back()->withErrors([
                'terminal' => 'Kode pairing hanya untuk terminal bertipe Gate atau Loket.',
            ]);
        }

        // ⭐ `kode_gate` diambil dari mapping terminal (bukan dari input user)
        //   ⇒ tidak mungkin admin mengetik kode gate yang salah.
        $kodeGate = $this->gateCodeOf($model, $merchantId);

        if ($kodeGate === null) {
            return back()->withErrors([
                'terminal' => 'Terminal ini belum dipetakan ke wahana. '
                    .'Petakan dulu di kolom "Wahana (gate)" pada baris ini.',
            ]);
        }

        try {
            $issued = app(DevicePairingService::class)->issue(
                (int) $model->id,
                $merchantId,
                $kodeGate,
                (int) $user->id,
            );
        } catch (DevicePairingException $e) {
            return back()->withErrors(['terminal' => $e->getMessage()]);
        }

        app(CryptoAuditLogger::class)->log(
            CryptoAuditLogger::ACTION_PAIRING_ISSUED,
            [
                'reason'        => 'issued',
                'terminal_code' => (string) $model->terminal_code,
                'source'        => 'admin',
            ],
            $merchantId,
            (int) $user->id,
            'user',
            $request->ip(),
        );

        // ⭐ Kode hanya SEKALI di flash. Tidak ada token/shared key di sini.
        return back()
            ->with('status', 'Kode pairing untuk '.$model->terminal_code.' berhasil dibuat (berlaku 24 jam, sekali pakai).')
            ->with('pairing_code', $issued['code'])
            ->with('pairing_expires_at', $issued['expires_at']->format('Y-m-d H:i:s'));
    }

    /**
     * ⭐ `kode_gate` milik terminal (dari `gate_sectors` → `product_sectors`).
     *
     * @return int|null null = belum dipetakan
     */
    private function gateCodeOf(Terminal $terminal, int $merchantId): ?int
    {
        $gates = ProductSector::query()
            ->join('gate_sectors', 'gate_sectors.product_sector_id', '=', 'product_sectors.id')
            ->where('product_sectors.merchant_id', $merchantId)
            ->where('gate_sectors.merchant_id', $merchantId)
            ->where('gate_sectors.terminal_id', $terminal->id)
            ->distinct()
            ->pluck('product_sectors.kode_gate')
            ->map(fn ($g) => (int) $g)
            ->all();

        // ⭐ Ambigu (1 terminal → >1 gate) ⇒ fail-closed.
        if (count($gates) !== 1) {
            return null;
        }

        return $gates[0];
    }

    /**
     * ⭐ FASE 5 — Hapus satu mapping `gate_sectors` (perbaiki salah map).
     */
    public function destroyGateSector(Request $request, int $terminal, int $mapping): RedirectResponse
    {
        $user = $request->user();
        $merchantId = (int) $user->merchant_id;

        Terminal::query()
            ->where('merchant_id', $merchantId)
            ->findOrFail($terminal);

        $row = GateSector::query()
            ->where('merchant_id', $merchantId)
            ->where('terminal_id', $terminal)
            ->findOrFail($mapping);

        $row->delete();

        return back()->with('status', 'Mapping gerbang → wahana dihapus.');
    }

    /**
     * ⭐ Terminal ini bertipe `Gate`? (wire contract existing: `code` = ANGKA,
     * `Gate` = '2'; nama human-readable ada di kolom `name`.)
     */
    /**
     * ⭐ Terminal bertipe GATE atau LOKET (23 Des 2026, Opsi B).
     *
     * Gate = gerbang wahana · Loket = alat kasir.
     * Keduanya device Ticketing ⇒ boleh dapat kode pairing P-A, dan hanya boleh
     * dipetakan ke SATU wahana (mapping ambigu ⇒ `claim()` balas 409).
     */
    private function isGateOrLoket(Terminal $terminal): bool
    {
        $type = TerminalType::query()->find($terminal->terminal_type_id);

        if (! $type) {
            return false;
        }

        return TerminalType::isGateOrLoket($type->name, $type->code);
    }
}

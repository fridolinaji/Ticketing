<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\GateSector;
use App\Models\Terminal;
use App\Models\TerminalType;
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

        return view('admin.terminal', [
            'terminals'   => $terminals,
            'types'       => $types,
            'gateSectors' => $gateSectors,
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

        return back()->with('status', 'Terminal berhasil diperbarui.');
    }
}

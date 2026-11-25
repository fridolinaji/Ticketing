@extends('layouts.admin')

@section('title', 'Device · Ticketing Wahana')
@section('heading', 'Device')

@section('content')
{{--
    ⭐ F8.5 — Daftar device (tablet gate / loket / bridge).

    Padanan existing (Dolan): `/terminal/terminal-user` + `/user-management`.

    ⭐ **Read-only** — kredensial perangkat (token, device_key) SELALU
    di-provision lewat tablet.register / bridge.register, tidak pernah dari
    UI admin. Revoke dilakukan di panel Lisensi (ada alur revoke + riwayat).
--}}

<div class="space-y-6">

    <div class="rounded-lg border border-slate-200 bg-white p-5">
        <div class="flex flex-wrap items-start justify-between gap-4">
            <div>
                <h2 class="text-base font-semibold text-slate-800">Perangkat Terdaftar</h2>
                <p class="mt-1 text-sm text-slate-500">
                    Tablet gerbang, loket, dan bridge yang sudah mendaftarkan diri ke server.
                </p>
            </div>
            <span class="rounded-full bg-slate-100 px-3 py-1 text-xs font-semibold text-slate-600">
                {{ $devices->count() }} device
            </span>
        </div>

        <div class="mt-4 overflow-x-auto">
            <table class="w-full text-sm">
                <thead>
                    <tr class="border-b border-slate-200 text-left text-xs uppercase tracking-wider text-slate-400">
                        <th class="py-2 pr-3">Terminal</th>
                        <th class="py-2 pr-3">SN</th>
                        <th class="py-2 pr-3">IMEI</th>
                        <th class="py-2 pr-3">Mode Kartu</th>
                        <th class="py-2 pr-3">Device Key</th>
                        <th class="py-2 pr-3">Terakhir Seen</th>
                        <th class="py-2">Status</th>
                    </tr>
                </thead>
                <tbody class="divide-y divide-slate-100">
                    @forelse ($devices as $device)
                        @php $online = $device->last_seen_at && $device->last_seen_at->gte($onlineThreshold); @endphp
                        <tr class="hover:bg-slate-50">
                            <td class="py-2 pr-3">
                                <span class="font-mono text-xs font-semibold text-slate-800">
                                    {{ $device->terminal_code ?: '—' }}
                                </span>
                                <span class="block text-[11px] text-slate-500">
                                    {{ $device->terminal?->name ?? 'Tanpa terminal' }}
                                </span>
                            </td>
                            <td class="py-2 pr-3 font-mono text-[11px] text-slate-600">{{ $device->sn ?: '—' }}</td>
                            <td class="py-2 pr-3 font-mono text-[11px] text-slate-600">{{ $device->imei ?: '—' }}</td>
                            <td class="py-2 pr-3">
                                @if ($device->enable_mdd_card)
                                    <span class="rounded-full bg-sky-100 px-2 py-0.5 text-xs text-sky-700">Kartu aktif</span>
                                @else
                                    <span class="rounded-full bg-slate-100 px-2 py-0.5 text-xs text-slate-500">Non-kartu</span>
                                @endif
                            </td>
                            <td class="py-2 pr-3">
                                @if ($device->device_key_provisioned_at)
                                    <span class="rounded-full bg-emerald-100 px-2 py-0.5 text-xs text-emerald-700">
                                        v{{ $device->device_key_version ?? 1 }}
                                    </span>
                                @else
                                    <span class="rounded-full bg-amber-100 px-2 py-0.5 text-xs text-amber-700">Belum</span>
                                @endif
                            </td>
                            <td class="py-2 pr-3 text-xs text-slate-600">
                                @if ($device->last_seen_at)
                                    {{ $device->last_seen_at->format('d M Y H:i:s') }}
                                @else
                                    <span class="text-slate-400">Belum pernah</span>
                                @endif
                            </td>
                            <td class="py-2">
                                @if ($online)
                                    <span class="rounded-full bg-emerald-100 px-2 py-0.5 text-xs font-semibold text-emerald-700">Online</span>
                                @elseif ($device->last_seen_at)
                                    <span class="rounded-full bg-amber-100 px-2 py-0.5 text-xs font-semibold text-amber-700">Offline</span>
                                @else
                                    <span class="rounded-full bg-slate-200 px-2 py-0.5 text-xs font-semibold text-slate-600">Belum aktif</span>
                                @endif
                            </td>
                        </tr>
                    @empty
                        <tr>
                            <td colspan="7" class="py-6 text-center text-sm text-slate-500">
                                Belum ada device terdaftar. Tablet/bridge akan muncul setelah mendaftarkan diri.
                            </td>
                        </tr>
                    @endforelse
                </tbody>
            </table>
        </div>

        <p class="mt-3 text-xs text-slate-400">
            ⭐ Status <span class="font-semibold">Online</span> = heartbeat dalam 5 menit terakhir.
            Halaman ini read-only; hapus/revoke device dilakukan di menu <span class="font-semibold">Lisensi</span>.
        </p>
    </div>
</div>
@endsection

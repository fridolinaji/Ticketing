@extends('layouts.admin')

@section('title', 'Pengaturan · Ticketing Wahana')
@section('heading', 'Pengaturan')

@section('content')
<div class="max-w-2xl rounded-xl border border-slate-200 bg-white p-6">
    <p class="text-sm text-slate-500">
        Pengaturan tingkat tenant (site). Nilai disimpan sebagai JSONB pada tabel <code>settings</code>.
    </p>

    <form method="POST" action="{{ route('admin.settings.update') }}" class="mt-6 space-y-5">
        @csrf

        <div>
            <label for="grace_period_day" class="block text-sm font-medium text-slate-700">
                Masa tenggang (hari)
            </label>
            <p class="text-xs text-slate-500">Berapa hariOperator masih boleh masuk sebelum akun dinonaktifkan.</p>
            <input id="grace_period_day" name="grace_period_day" type="number" min="0" max="365"
                   value="{{ old('grace_period_day', $settings['grace_period_day']->value->v ?? 0) }}"
                   class="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
        </div>

        <div>
            <label for="purchase_time_limit" class="block text-sm font-medium text-slate-700">
                Batas waktu pembelian (menit)
            </label>
            <p class="text-xs text-slate-500">Batas durasi pembelian tiket yang masih bisa diproses.</p>
            <input id="purchase_time_limit" name="purchase_time_limit" type="number" min="0" max="1440"
                   value="{{ old('purchase_time_limit', $settings['purchase_time_limit']->value->v ?? 0) }}"
                   class="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
        </div>

        <div class="flex justify-end gap-2 border-t border-slate-100 pt-4">
            <a href="{{ route('dashboard') }}"
               class="rounded-lg border border-slate-300 px-4 py-2 text-sm text-slate-700 hover:bg-slate-50">Batal</a>
            <button type="submit"
                    class="rounded-lg bg-slate-900 px-4 py-2 text-sm font-semibold text-white hover:bg-slate-800">
                Simpan
            </button>
        </div>
    </form>
</div>
@endsection

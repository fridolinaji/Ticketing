@extends('layouts.admin')

@section('title', 'Import Produk')
@section('heading', 'Import Katalog Produk')

@section('content')
<div class="max-w-3xl space-y-6">

    {{-- Langkah --}}
    <div class="rounded-lg border border-slate-200 bg-white p-6 shadow-sm">
        <h2 class="text-base font-semibold text-slate-800">Langkah</h2>
        <ol class="mt-3 list-decimal space-y-1 pl-5 text-sm text-slate-600">
            <li>Unduh template CSV, isi data produk (nama kolom jangan diubah).</li>
            <li>Upload file CSV lalu tekan <strong>Periksa Dulu</strong> — dry-run, tidak menulis data.</li>
            <li>Kalau hasilnya benar, tekan <strong>Import</strong>.</li>
        </ol>

        <p class="mt-4">
            <a href="{{ $templateUrl }}"
               class="inline-block rounded-md border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50">
                Unduh Template CSV
            </a>
        </p>
    </div>

    {{-- Form --}}
    <div class="rounded-lg border border-slate-200 bg-white p-6 shadow-sm">
        <form method="post" action="{{ $importUrl }}" enctype="multipart/form-data" id="import-form">
            @csrf

            <div>
                <label for="file" class="block text-sm font-medium text-slate-700">File CSV <span class="text-rose-600">*</span></label>
                <input type="file" name="file" id="file" accept=".csv,text/csv,text/plain" required
                       class="mt-2 block w-full rounded-md border border-slate-300 bg-white text-sm text-slate-700 file:mr-3 file:rounded-l-md file:border-0 file:bg-slate-100 file:px-4 file:py-2 file:text-sm file:font-medium file:text-slate-700 hover:file:bg-slate-200">
                <p class="mt-2 text-xs text-slate-500">
                    Maks 2 MB. Kolom wajib: <code>code</code>, <code>name</code>, <code>category</code>, <code>price</code>.
                    Nilai uang ditulis rupiah bulat (contoh <code>10000</code> atau <code>10.000</code>).
                </p>
                @error('file')
                    <p class="mt-2 text-sm text-rose-600">{{ $message }}</p>
                @enderror
            </div>

            <div class="mt-6 flex gap-3">
                <button type="submit" id="btn-dry-run"
                        class="rounded-md border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 disabled:opacity-50">
                    Periksa Dulu (Dry-Run)
                </button>
                <button type="submit" id="btn-import"
                        class="rounded-md bg-slate-800 px-4 py-2 text-sm font-medium text-white hover:bg-slate-900 disabled:opacity-50">
                    Import
                </button>
            </div>
        </form>
    </div>

    {{-- Hasil --}}
    <div class="rounded-lg border border-slate-200 bg-white p-6 shadow-sm" id="result-card" hidden>
        <h2 class="text-base font-semibold text-slate-800">Hasil Import</h2>
        <div id="result-body" class="mt-3 text-sm"></div>
    </div>

</div>
@endsection

@push('scripts')
<script nonce="{{ $cspNonce ?? '' }}">
(function () {
    const form = document.getElementById('import-form');
    const card = document.getElementById('result-card');
    const body = document.getElementById('result-body');
    const dryBtn = document.getElementById('btn-dry-run');
    const importBtn = document.getElementById('btn-import');
    const url = form.getAttribute('action');

    function esc(s) {
        return String(s).replace(/[&<>"']/g, c => ({
            '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
        }[c]));
    }

    function render(data, meta) {
        const out = [];
        out.push('<p class="font-medium text-slate-700">' + esc(meta.message || '') + '</p>');
        out.push('<dl class="mt-3 grid grid-cols-2 gap-2 sm:grid-cols-4">');
        [['Total baris', data.total_rows], ['Dibuat', data.created],
         ['Diperbarui', data.updated], ['Diabaikan', data.skipped]].forEach(function (p) {
            out.push('<div class="rounded-md bg-slate-50 px-3 py-2">' +
                     '<dt class="text-xs text-slate-500">' + esc(p[0]) + '</dt>' +
                     '<dd class="text-lg font-semibold text-slate-800">' + esc(p[1]) + '</dd></div>');
        });
        out.push('</dl>');

        if (data.categories_created && data.categories_created.length) {
            out.push('<p class="mt-3 text-slate-600">Kategori baru dibuat: <em>' +
                     esc(data.categories_created.join(', ')) + '</em></p>');
        }

        if (data.errors && data.errors.length) {
            out.push('<h3 class="mt-4 font-semibold text-slate-700">Baris bermasalah</h3>');
            out.push('<table class="mt-2 w-full text-left text-sm">');
            out.push('<thead><tr class="border-b border-slate-200 text-xs uppercase text-slate-500">' +
                     '<th class="py-2 pr-3">Baris</th><th class="py-2">Pesan</th></tr></thead><tbody>');
            data.errors.forEach(function (e) {
                out.push('<tr class="border-b border-slate-100"><td class="py-2 pr-3 align-top text-slate-500">' +
                         esc(e.row) + '</td><td class="py-2 text-rose-700">' + esc(e.message) + '</td></tr>');
            });
            out.push('</tbody></table>');
        } else {
            out.push('<p class="mt-3 rounded-md bg-emerald-50 px-3 py-2 text-emerald-800">Tidak ada baris bermasalah.</p>');
        }

        body.innerHTML = out.join('');
        card.hidden = false;
    }

    function send(dryRun) {
        const fd = new FormData(form);
        const target = dryRun ? url + '?dry_run=1' : url;

        dryBtn.disabled = true;
        importBtn.disabled = true;

        fetch(target, {
            method: 'POST',
            body: fd,
            headers: { 'X-Requested-With': 'XMLHttpRequest' },
            credentials: 'same-origin'
        })
            .then(r => r.json().then(j => ({ ok: r.ok, body: j })))
            .then(res => {
                if (res.body && res.body.data) {
                    render(res.body.data, res.body.meta || {});
                } else {
                    body.innerHTML = '<p class="rounded-md bg-rose-50 px-3 py-2 text-rose-700">' +
                        esc((res.body && res.body.message) || 'Import gagal.') + '</p>';
                    card.hidden = false;
                }
            })
            .catch(err => {
                body.innerHTML = '<p class="rounded-md bg-rose-50 px-3 py-2 text-rose-700">' +
                    esc(err.message) + '</p>';
                card.hidden = false;
            })
            .finally(() => {
                dryBtn.disabled = false;
                importBtn.disabled = false;
            });
    }

    dryBtn.addEventListener('click', e => { e.preventDefault(); send(true); });
    importBtn.addEventListener('click', e => { e.preventDefault(); send(false); });
})();
</script>
@endpush

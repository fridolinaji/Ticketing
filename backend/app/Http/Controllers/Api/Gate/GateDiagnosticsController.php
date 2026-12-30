<?php

namespace App\Http\Controllers\Api\Gate;

use App\Http\Controllers\Controller;
use App\Models\Terminal;
use App\Services\Audit\CryptoAuditLogger;
use App\Support\Gate\DolanResponse;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * ⭐⭐⭐ LAPORAN DIAGNOSIS PERANGKAT GATE (30 Des 2026).
 *
 * ⭐⭐⭐ KENAPA ENDPOINT INI ADA:
 *
 * Gate asli Decard P18Q **tidak bisa dipakai ADB lewat USB** — port USB-nya
 * tertutup. Artinya teknisi **tidak bisa** menjalankan `adb shell` untuk
 * melihat apa yang sebenarnya terjadi di port serial palang.
 *
 * ⭐ Tapi device gate **sudah** bisa POST ke server (lewat WiFi) ⇒
 * **server = saluran telemetri**. App gate mendiagnosis dirinya sendiri
 * (node device, alasan gagal buka port, jumlah byte tertulis, respons
 * mentah board) lalu mengirim laporannya ke endpoint ini.
 *
 * Endpoint ini **HANYA mencatat**. Tidak ada hak akses apa pun yang
 * diberikan ke device, dan tidak ada jalur buka palang lewat sini.
 *
 * ⭐ Terminal & SN diambil dari **kredensial device** (middleware
 * `device.auth`), bukan dari payload (anti cross-tenant).
 */
class GateDiagnosticsController extends Controller
{
    /** ⭐ Batas panjang laporan (agar audit_logs tidak meledak). */
    private const MAX_REPORT = 60000;

    public function __construct(private readonly CryptoAuditLogger $audit) {}

    /**
     * Simpan laporan diagnosa perangkat.
     *
     * Body: `{ "terminal": "...", "sn": "...", "report": "..." }`
     */
    public function store(Request $request): JsonResponse
    {
        /** @var Terminal|null $terminal */
        $terminal = $request->attributes->get('gate_terminal');
        if (! $terminal instanceof Terminal || ! $terminal->active) {
            return DolanResponse::protocol(401, 'Unknown or inactive terminal');
        }

        $report = (string) $request->input('report', '');
        if (trim($report) === '') {
            return DolanResponse::business(
                DolanResponse::RC_GENERAL_ERROR,
                'Laporan diagnosa kosong.',
            );
        }

        // ⭐ Batas panjang — laporan bisa berisi banyak baris probe.
        $report = mb_substr($report, 0, self::MAX_REPORT);

        $merchant = $terminal->merchant()->first();

        $this->audit->log(
            'gate.diagnostics',
            [
                'state' => 'REPORT',
                // ⭐ `kind` dari device (diagnostics / adb_tcp / reader) ⇒
                // server bisa menyaring jenis laporan.
                'reason' => (string) ($request->input('kind') ?: 'device_diagnostics'),
                'terminal_code' => (string) $terminal->terminal_code,
                'sn' => (string) ($request->attributes->get('gate_credential')?->sn ?? ''),
                'source' => 'device_gate',
                'report' => $report,
            ],
            merchantId: $merchant ? (int) $merchant->id : null,
            actorType: 'device',
            ip: $request->ip(),
            entityType: 'gate',
        );

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', [
            'recorded' => true,
            'bytes' => strlen($report),
        ]);
    }
}

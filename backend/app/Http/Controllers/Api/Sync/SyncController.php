<?php

namespace App\Http\Controllers\Api\Sync;

use App\Exceptions\PrepaidBusinessException;
use App\Http\Controllers\Controller;
use App\Models\DeviceSyncBatch;
use App\Models\Merchant;
use App\Models\Terminal;
use App\Services\Sync\MasterDataService;
use App\Services\Sync\SyncBatchService;
use App\Support\Prepaid\PrepaidResponse;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * ⭐ API sinkronisasi device (F3).
 *
 * 1. `POST /api/v1/sync/master` → master data untuk device offline
 *    (gate 100% offline ⇒ semua data wajib di-sync sebelum dipakai).
 * 2. `POST /api/v1/sync/batch`  → device mengirim antrean offline
 *    (topup / sale / refund / close_cashier).
 * 3. `POST /api/v1/sync/status`  → status sinkron terakhir sebuah device.
 */
class SyncController extends Controller
{
    public function __construct(
        private readonly MasterDataService $master,
        private readonly SyncBatchService $batches,
    ) {}

    /** Master data untuk device offline. */
    public function master(Request $request): JsonResponse
    {
        [$merchant, $terminal] = $this->context($request);

        $data = $this->master->forMerchant($merchant->id, $terminal?->id);

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, $data);
    }

    /** Terima & proses antrean offline. */
    public function batch(Request $request): JsonResponse
    {
        [$merchant, $terminal] = $this->context($request);

        $data = $this->batches->apply(
            $request->all(),
            $merchant->id,
            $terminal?->id,
            (string) ($request->input('device_id') ?? ''),
        );

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, $data);
    }

    /** Status sinkron terakhir. */
    public function status(Request $request): JsonResponse
    {
        [$merchant] = $this->context($request);

        $deviceId = (string) ($request->input('device_id') ?? '');

        $batches = DeviceSyncBatch::query()
            ->where('merchant_id', $merchant->id)
            ->when($deviceId !== '', fn ($q) => $q->where('device_id', $deviceId))
            ->orderByDesc('id')
            ->limit(20)
            ->get();

        return PrepaidResponse::make(TicketingCode::NO_ERROR, null, [
            'device_id' => $deviceId,
            'batches'   => $batches->map(fn ($b) => [
                'batch_ref'   => (string) $b->batch_ref,
                'status'      => (string) $b->status,
                'item_count'  => (int) $b->item_count,
                'received_at' => $b->received_at?->format('Y-m-d H:i:s') ?? '',
                'applied_at'  => $b->applied_at?->format('Y-m-d H:i:s') ?? '',
            ])->all(),
        ]);
    }

    /**
     * @return array{0:Merchant,1:?Terminal}
     */
    private function context(Request $request): array
    {
        $mid = $request->input('mid');
        $tid = $request->input('tid');

        $merchant = is_string($mid) && $mid !== ''
            ? Merchant::query()->where('code', $mid)->first()
            : null;

        if (! $merchant && is_numeric($mid)) {
            $merchant = Merchant::query()->find($mid);
        }
        $merchant ??= Merchant::query()->orderBy('id')->first();

        if (! $merchant) {
            throw new PrepaidBusinessException(TicketingCode::ERROR_HOST_VALIDATION_FAILED, 'Merchant not configured');
        }

        $terminal = null;
        if (is_string($tid) && $tid !== '') {
            $terminal = Terminal::query()
                ->where('merchant_id', $merchant->id)
                ->where('terminal_code', $tid)
                ->first();
        }
        if (! $terminal && is_numeric($tid)) {
            $terminal = Terminal::query()->where('merchant_id', $merchant->id)->find($tid);
        }

        return [$merchant, $terminal];
    }
}

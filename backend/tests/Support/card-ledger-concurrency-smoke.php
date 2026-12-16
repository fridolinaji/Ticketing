<?php

declare(strict_types=1);

use App\Exceptions\PrepaidBusinessException;
use App\Models\Card;
use App\Models\CardGateBalance;
use App\Models\Merchant;
use App\Services\Prepaid\CardLedger;
use App\Support\Prepaid\TicketingCode;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Schema;

$root = dirname(__DIR__, 2);
foreach ([
    'APP_ENV' => 'testing',
    'DB_CONNECTION' => 'pgsql',
    'DB_DATABASE' => 'ticketing_test',
] as $key => $value) {
    putenv($key.'='.$value);
    $_ENV[$key] = $value;
    $_SERVER[$key] = $value;
}

require $root.'/vendor/autoload.php';
$app = require $root.'/bootstrap/app.php';
$app->make(Illuminate\Contracts\Console\Kernel::class)->bootstrap();

if (app()->environment() !== 'testing'
    || config('database.connections.pgsql.database') !== 'ticketing_test') {
    throw new RuntimeException('Concurrency smoke test refuses a non-test database.');
}
if (! function_exists('pcntl_fork')) {
    throw new RuntimeException('pcntl is unavailable.');
}
if (! Schema::hasTable('card_gate_balances')) {
    throw new RuntimeException('card_gate_balances is missing from ticketing_test.');
}

$suffix = bin2hex(random_bytes(6));
$merchantId = null;
$cardId = null;
$isParent = true;

try {
    $merchant = Merchant::create(['code' => 'MC'.$suffix, 'name' => 'Parallel Ledger Smoke']);
    $merchantId = (int) $merchant->id;
    $card = Card::create([
        'merchant_id' => $merchantId,
        'card_uid' => 'UID'.$suffix,
        'card_number' => 'CARD'.$suffix,
    ]);
    $cardId = (int) $card->id;

    app(CardLedger::class)->credit(
        card: $card,
        amount: 100000,
        kodeGate: 1,
        idempotencyKey: 'parallel-seed-'.$suffix,
    );

    $pairs = [
        stream_socket_pair(STREAM_PF_UNIX, STREAM_SOCK_STREAM, STREAM_IPPROTO_IP),
        stream_socket_pair(STREAM_PF_UNIX, STREAM_SOCK_STREAM, STREAM_IPPROTO_IP),
    ];
    if ($pairs[0] === false || $pairs[1] === false) {
        throw new RuntimeException('Could not create worker synchronization sockets.');
    }

    $pids = [];
    foreach ([0, 1] as $worker) {
        $pid = pcntl_fork();
        if ($pid === -1) {
            throw new RuntimeException('Could not fork ledger worker.');
        }
        if ($pid === 0) {
            $isParent = false;
            foreach ($pairs as $index => $pair) {
                if ($index === $worker) {
                    fclose($pair[0]);
                } else {
                    fclose($pair[0]);
                    fclose($pair[1]);
                }
            }

            fwrite($pairs[$worker][1], "READY\n");
            fflush($pairs[$worker][1]);
            if (fgets($pairs[$worker][1]) !== "GO\n") {
                exit(20);
            }

            try {
                DB::purge();
                $workerCard = Card::query()->findOrFail($cardId);
                app(CardLedger::class)->debit(
                    card: $workerCard,
                    amount: 60000,
                    kodeGate: 1,
                    idempotencyKey: 'parallel-deduct-'.$suffix.'-'.$worker,
                );
                exit(0);
            } catch (PrepaidBusinessException $exception) {
                exit($exception->ticketingCode === TicketingCode::ERROR_INSUFFICIENT_FUND ? 10 : 11);
            } catch (Throwable $exception) {
                fwrite(STDERR, get_class($exception).': '.$exception->getMessage().PHP_EOL);
                exit(12);
            }
        }
        $pids[$worker] = $pid;
    }

    foreach ($pairs as $pair) {
        fclose($pair[1]);
    }
    foreach ($pairs as $pair) {
        if (fgets($pair[0]) !== "READY\n") {
            throw new RuntimeException('A worker did not reach the synchronization barrier.');
        }
    }
    foreach ($pairs as $pair) {
        fwrite($pair[0], "GO\n");
        fflush($pair[0]);
        fclose($pair[0]);
    }

    $exitCodes = [];
    foreach ($pids as $pid) {
        pcntl_waitpid($pid, $status);
        $exitCodes[] = pcntl_wifexited($status) ? pcntl_wexitstatus($status) : 99;
    }
    sort($exitCodes);

    $finalBalance = CardGateBalance::balanceOf($cardId, 1);
    if ($exitCodes !== [0, 10] || $finalBalance !== 40000) {
        throw new RuntimeException(
            'Unexpected race result: exits='.json_encode($exitCodes).', balance='.$finalBalance
        );
    }

    echo 'parallel_successes=1; insufficient_rejections=1; gate_balance='.$finalBalance.PHP_EOL;
} finally {
    if ($isParent && $cardId !== null) {
        DB::table('card_histories')->where('card_id', $cardId)->delete();
        DB::table('card_transactions')->where('card_id', $cardId)->delete();
        DB::table('card_gate_balances')->where('card_id', $cardId)->delete();
        DB::table('card_balances')->where('card_id', $cardId)->delete();
        DB::table('cards')->where('id', $cardId)->delete();

        $remainingCardRows = DB::table('cards')->where('id', $cardId)->count()
            + DB::table('card_gate_balances')->where('card_id', $cardId)->count()
            + DB::table('card_balances')->where('card_id', $cardId)->count()
            + DB::table('card_transactions')->where('card_id', $cardId)->count()
            + DB::table('card_histories')->where('card_id', $cardId)->count();
        if ($remainingCardRows !== 0) {
            throw new RuntimeException('Temporary card rows were not fully cleaned up.');
        }
        echo 'cleanup_card_related_rows=0'.PHP_EOL;
    }

    if ($isParent && $merchantId !== null) {
        DB::table('merchants')->where('id', $merchantId)->delete();
        if (DB::table('merchants')->where('id', $merchantId)->exists()) {
            throw new RuntimeException('Temporary merchant was not cleaned up.');
        }
        echo 'cleanup_merchant_rows=0'.PHP_EOL;
    }
}

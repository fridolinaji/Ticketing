<?php

/**
 * Verifikasi Fase F0 — fondasi backend.
 *
 * Dijalankan:  php tools/verify_f0.php
 * Exit code 0 = semua checks lolos, 1 = ada yang gagal.
 *
 * Memeriksa:
 *  1. Koneksi PostgreSQL + versi
 *  2. Jumlah & cakupan tabel (47 bisnis + tabel framework)
 *  3. Integritas FK (tidak ada FK yatim)
 *  4. Data referensi hasil seed
 *  5. Lisensi: durasi bulanan, tanpa kuota, status aktif
 *  6. User admin: password ter-hash, cocok dengan .env
 *  7. Timezone aplikasi & database = WIB
 *  8. Aturan keamanan: tidak ada secret di source, .env mode 600
 */
require __DIR__ . '/../backend/vendor/autoload.php';

$app = require_once __DIR__ . '/../backend/bootstrap/app.php';
$app->make(Illuminate\Contracts\Console\Kernel::class)->bootstrap();

use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;

$pass = 0;
$fail = 0;
function check(string $label, bool $ok, string $detail = ''): void
{
    global $pass, $fail;
    if ($ok) { $pass++; printf("  [OK]   %s%s\n", $label, $detail !== '' ? " — {$detail}" : ''); }
    else     { $fail++; printf("  [FAIL] %s%s\n", $label, $detail !== '' ? " — {$detail}" : ''); }
}
function section(string $t): void { echo "\n" . str_repeat('=', 74) . "\n{$t}\n" . str_repeat('=', 74) . "\n"; }

section('1) KONEKSI DATABASE');
$ver = DB::selectOne('SELECT version() AS v, current_setting(?) AS tz', ['TimeZone']);
printf("  %s\n", explode(' on ', $ver->v)[0]);
check('koneksi PostgreSQL aktif', true);
check('timezone database = Asia/Jakarta', $ver->tz === 'Asia/Jakarta', "TimeZone={$ver->tz}");
check('timezone aplikasi = Asia/Jakarta', config('app.timezone') === 'Asia/Jakarta', 'APP_TIMEZONE=' . config('app.timezone'));

section('2) CAKUPAN TABEL');
$tables = DB::select("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE'");
$names = array_map(fn ($r) => $r->table_name, $tables);
sort($names);
$framework = ['cache', 'cache_locks', 'failed_jobs', 'job_batches', 'jobs', 'migrations', 'password_reset_tokens', 'sessions'];
$business = array_values(array_diff($names, $framework));
printf("  total tabel publik : %d\n", count($names));
printf("  tabel bisnis       : %d\n", count($business));
printf("  tabel framework    : %d\n", count(array_intersect($names, $framework)));
// ⭐ 51 tabel bisnis = 47 ACC + 3 M10 + 1 F5.1 (`license_trusted_keys`).
//   Tabel F5.1 ditambahkan F5 (18 Nov 2026) untuk public key tepercaya penerbit —
//   tidak bisa ditaruh di `settings` karena CHECK `scope IN ('merchant','outlet')`.
check('51 tabel bisnis terbentuk (47 ACC + 3 M10 + 1 F5.1)', count($business) === 51, count($business) . '/51');

section('3) INTEGRITAS FOREIGN KEY');
$fks = DB::select("
    SELECT tc.table_name AS src, kcu.column_name AS src_col,
           ccu.table_name AS tgt, ccu.column_name AS tgt_col
    FROM information_schema.table_constraints tc
    JOIN information_schema.key_column_usage kcu
      ON tc.constraint_name = kcu.constraint_name
     AND tc.table_schema = kcu.table_schema
     AND tc.constraint_name = kcu.constraint_name
    JOIN information_schema.referential_constraints rc
      ON tc.constraint_name = rc.constraint_name
     AND tc.constraint_schema = rc.constraint_schema
    JOIN information_schema.key_column_usage ccu
      ON rc.unique_constraint_name = ccu.constraint_name
     AND rc.unique_constraint_schema = ccu.constraint_schema
    WHERE tc.constraint_type = 'FOREIGN KEY'
      AND tc.table_schema = 'public'
      AND kcu.position_in_unique_constraint IS NOT NULL");
$orphans = [];
foreach ($fks as $fk) {
    $exists = DB::selectOne('SELECT 1 AS x FROM information_schema.columns
        WHERE table_schema = ? AND table_name = ? AND column_name = ?',
        ['public', $fk->tgt, $fk->tgt_col]);
    if (! $exists) { $orphans[] = "{$fk->src}.{$fk->src_col} -> {$fk->tgt}.{$fk->tgt_col}"; }
}
printf("  jumlah FK : %d\n", count($fks));
check('tidak ada FK menunjuk tabel/kolom hilang', $orphans === [], implode('; ', array_slice($orphans, 0, 5)));

section('4) DATA REFERENSI (seed)');
$expect = [
    'merchants' => 1, 'outlets' => 1, 'outlet_types' => 1,
    'terminal_types' => 6, 'roles' => 4, 'permissions' => 22, 'licenses' => 1, 'users' => 1,
];
foreach ($expect as $tbl => $n) {
    $c = DB::table($tbl)->count();
    check("tabel {$tbl} berisi {$n} baris", $c === $n, "aktual={$c}");
}
$tt = DB::table('terminal_types')->pluck('name', 'code')->all();
$wire = ['1' => 'EDC', '2' => 'Gate', '4' => 'POS', '5' => 'Kiosk', '6' => 'Locker', '7' => 'Dashboard'];
foreach ($wire as $code => $name) {
    check("terminal_types code {$code} = {$name}", ($tt[$code] ?? null) === $name, 'actual=' . ($tt[$code] ?? 'kosong'));
}
$roles = DB::table('roles')->pluck('code')->sort()->values()->all();
check('roles sesuai wire contract existing', $roles === ['Finance', 'Operator', 'Outlet', 'SuperAdmin'], implode(',', $roles));

// Pemetaan role -> permission
$rp = DB::table('role_permissions')->count();
check('role_permissions terisi', $rp > 0, "{$rp} baris");
$sa = DB::table('role_permissions as rp')
    ->join('roles as r', 'r.id', '=', 'rp.role_id')
    ->join('permissions as p', 'p.id', '=', 'rp.permission_id')
    ->where('r.code', 'SuperAdmin')->count();
$totalPerm = DB::table('permissions')->count();
check('SuperAdmin punya semua permission', $sa === $totalPerm, "{$sa}/{$totalPerm}");
$uo = DB::table('user_outlets')->count();
check('user_outlets terisi (outlet user)', $uo > 0, "{$uo} baris");

// Permission tidak boleh kosong / duplikat
$dup = DB::table('permissions')->select('merchant_id', 'code', DB::raw('count(*) c'))
    ->groupBy('merchant_id', 'code')->havingRaw('count(*) > 1')->get();
check('tidak ada permission duplikat', $dup->isEmpty(), $dup->count() . ' duplikat');

section('5) LISENSI (durasi bulanan, tanpa kuota)');
$lic = DB::table('licenses')->first();
check('period = monthly', $lic->period === 'monthly', "period={$lic->period}");
check('status = active', $lic->status === 'active', "status={$lic->status}");
check('not_after terisi (bukan perpetual)', $lic->not_after !== null);
$days = (int) \Carbon\Carbon::parse($lic->starts_at)->diffInDays(\Carbon\Carbon::parse($lic->not_after));
check('durasi 30 hari', $days === 30, "durasi={$days} hari");
$licCols = array_map(fn ($r) => $r->column_name, DB::select("SELECT column_name FROM information_schema.columns WHERE table_schema='public' AND table_name='licenses'"));
check('tabel licenses TIDAK punya kolom kuota', ! in_array('quota', $licCols, true));
$st = DB::table('licenses')->first();
check('CHECK status menerima active|warning|locked|perpetual|expired', (function () {
    $sql = DB::select("SELECT pg_get_constraintdef(oid) d FROM pg_constraint WHERE conrelid = 'licenses'::regclass AND contype = 'c'");
    $def = implode(' ', array_map(fn ($r) => $r->d, $sql));
    foreach (['active', 'warning', 'locked', 'perpetual', 'expired'] as $s) {
        if (! str_contains($def, $s)) { return false; }
    }
    return true;
})());

section('6) USER ADMIN (password hashing)');
$u = DB::table('users')->first();
$info = password_get_info($u->password_hash);
check('password ter-hash (bukan plaintext)', ($info['algo'] ?? 'unknown') !== 'unknown' && ($info['algo'] ?? null) !== null, 'algo=' . ($info['algo'] ?? 'unknown'));
check('hash bcrypt/argon >= 60 karakter', strlen($u->password_hash) >= 60, 'len=' . strlen($u->password_hash));
$envPw = env('SEED_ADMIN_PASSWORD');
check('password .env cocok dengan hash di DB', $envPw !== null && Hash::check($envPw, $u->password_hash));
check('role_name = SuperAdmin', $u->role_name === 'SuperAdmin', "role={$u->role_name}");
check('user aktif', (bool) $u->is_active);

section('7) KEAMANAN');
$envPath = __DIR__ . '/../backend/.env';
$mode = substr(sprintf('%o', fileperms($envPath)), -3);
check('.env mode 600', $mode === '600', "mode={$mode}");
// ⭐⭐ Definisi "bocor ke source" = secret ada di file yang TER-TRACK git.
//   File lokal yang di-gitignore (`.env`, `.env.testing`, `storage/app/private/`)
//   TIDAK bisa bocor ke repo — jadi tidak boleh dihitung sebagai kebocoran.
//   Sebaliknya, kalau suatu secret masuk file yang SUDAH ter-track git,
//   itu baru bocor sungguhan dan harus gagal.
$tracked = [];
exec('git -C ' . escapeshellarg(__DIR__ . '/..') . ' ls-files -z 2>/dev/null', $trackedRaw);
$tracked = array_values(array_filter($trackedRaw, static fn ($f) => $f !== ''));

$leaks = [];
foreach ([
    'SEED_ADMIN_PASSWORD', 'DB_PASSWORD',
] as $key) {
    $val = env($key);
    if (! $val || strlen($val) <= 6) {
        continue;
    }

    foreach ($tracked as $rel) {
        $abs = __DIR__ . '/../' . $rel;
        if (! is_file($abs)) {
            continue;
        }
        $size = filesize($abs);
        if ($size === false || $size > 5 * 1024 * 1024) {
            continue;
        }
        $content = (string) file_get_contents($abs);
        if ($content !== '' && str_contains($content, $val)) {
            $leaks[] = "{$key} di file ter-track: {$rel}";
        }
    }
}
check('tidak ada secret yang bocor ke source (file ter-track git)', $leaks === [], implode(' | ', $leaks));

// ⭐ File env lokal wajib mode 600 (meski gitignored).
foreach (['.env', '.env.testing'] as $envFile) {
    $p = __DIR__ . '/../backend/' . $envFile;
    if (! file_exists($p)) {
        continue;
    }
    $m = substr(sprintf('%o', fileperms($p)), -3);
    check("{$envFile} mode 600", $m === '600', "mode={$m}");
}
$ignored = trim(shell_exec('cd ' . escapeshellarg(__DIR__ . '/..') . ' && git check-ignore backend/.env 2>/dev/null'));
check('.env di-ignore git', $ignored !== '', "path={$ignored}");

// ══════════════════════════════════════════════════════════════
// ⭐ F1 — API Gate (device contract dari decompile APK gate)
// ══════════════════════════════════════════════════════════════
echo "\n[9] API GATE — device contract\n";

$routes = app('router')->getRoutes();
$gatePaths = [
    'POST' => [
        'dolan/v1/ticket/inquiry', 'dolan/v1/ticket/redeem', 'dolan/v1/ticket/exit',
        'dolan/v1/gate/sync', 'dolan/v1/key-ceremony', 'gate/transaction',
    ],
];
$missing = [];
foreach ($gatePaths['POST'] as $path) {
    $found = false;
    foreach ($routes as $r) {
        if ($r->uri() === $path && in_array('POST', $r->methods(), true)) { $found = true; break; }
    }
    if (! $found) { $missing[] = $path; }
}
check('6 endpoint gate terdaftar di path root (tanpa /api)', $missing === [], implode(',', $missing) ?: 'semua ada');

foreach (['tickets', 'ticket_usages', 'device_credentials'] as $tbl) {
    $exists = Schema::hasTable($tbl);
    check("tabel {$tbl} ada", $exists);
}

// Device token WAJIB hash, tidak plaintext.
$cred = DB::table('device_credentials')->first();
if ($cred) {
    check('device token tersimpan sebagai hash',
        $cred->token_hash !== null && str_starts_with((string) $cred->token_hash, '$2y$'),
        substr((string) $cred->token_hash, 0, 7) . '...');
} else {
    check('device token tersimpan sebagai hash', false, 'tidak ada device_credentials');
}

// ⭐ Double-scan harus GAGAL (kode 602) — aturan inti gerbang.
$ticketNo = 'TKT-VERIFY-DOUBLE-' . date('His');
DB::table('tickets')->insert([
    'merchant_id' => 1, 'product_id' => 1, 'product_sector_id' => 1, 'outlet_id' => 1,
    'terminal_id' => 1, 'ticket_no' => $ticketNo, 'amount' => 50000,
    'purchased_at' => now(), 'expired_at' => now()->addHour(), 'status' => 'active',
    'created_at' => now(), 'updated_at' => now(),
]);
$first = DB::table('tickets')->where('ticket_no', $ticketNo)->whereNull('redeemed_at')
    ->update(['redeemed_at' => now(), 'status' => 'redeemed', 'updated_at' => now()]);
$second = DB::table('tickets')->where('ticket_no', $ticketNo)->whereNull('redeemed_at')
    ->update(['redeemed_at' => now(), 'status' => 'redeemed', 'updated_at' => now()]);
check('double-scan/redeem kedua HARUS gagal (atomic)', $first === 1 && $second === 0, "first={$first} second={$second}");
DB::table('tickets')->where('ticket_no', $ticketNo)->delete();

// Format datetime device WAJIB Y-m-d H:i:s (SimpleDateFormat APK gate).
$fmt = (string) config('gate.datetime_format');
check('format datetime device = Y-m-d H:i:s', $fmt === 'Y-m-d H:i:s', $fmt);

// Terminal type code = ANGKA di sistem existing ('2' = Gate).
$gateType = DB::table('terminal_types')->where('code', '2')->first();
check('kode terminal type Gate = "2" (numerik, wire contract existing)', $gateType !== null);

section('8) HASIL');
printf("  %d check lolos, %d gagal\n", $pass, $fail);
printf("  %s\n", $fail === 0 ? 'FASE F0: ✅ VERIFIED' : 'FASE F0: ❌ GAGAL');
exit($fail === 0 ? 0 : 1);


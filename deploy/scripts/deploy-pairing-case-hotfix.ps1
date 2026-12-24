# DEPLOY HOTFIX "PAIRING HURUF BESAR" (24 Des 2026)
# Jalankan: powershell -NoProfile -ExecutionPolicy Bypass -File C:\Users\xr\deploy_pairing_case.ps1
# Cakupan: 2 file (app/app/Services/Device + app/app/Http/Controllers/Api/Device)
$ErrorActionPreference = "Stop"

$root   = "D:\Aplikasi\Ticketing"
$app    = "$root\app"
$stg    = "$root\_staging_pairing"
$stamp  = (Get-Date -Format "yyyyMMdd-HHmmss")
$backup = "$root\backup\deploy-$stamp-pairing-case"

$map = @(
  @{ live = "$app\app\Services\Device\DevicePairingService.php";           stg = "$stg\Services\Device\DevicePairingService.php" },
  @{ live = "$app\app\Http\Controllers\Api\Device\DeviceClaimController.php"; stg = "$stg\Http\Controllers\Api\Device\DeviceClaimController.php" }
)

"=== 1. BACKUP ==="
New-Item -ItemType Directory -Force -Path $backup | Out-Null
$manifest = @()
foreach ($m in $map) {
  if (-not (Test-Path $m.live)) { throw "FILE LIVE TIDAK ADA: $($m.live)" }
  $rel = $m.live.Replace("$app\", "").Replace("\", "_")
  $dest = "$backup\$rel"
  Copy-Item $m.live $dest -Force
  $sha = (Get-FileHash $m.live -Algorithm SHA256).Hash.ToLower()
  $manifest += "$sha  $($m.live)"
  "  backup: $dest"
}
$manifest | Out-File -FilePath "$backup\rollback-manifest.txt" -Encoding ASCII -Force
"  manifest: $backup\rollback-manifest.txt"

# Backup DB (perubahan kode, bukan skema - tapi tetap diamankan)
$envContent = Get-Content "$app\.env"
foreach ($line in $envContent) {
  if ($line -match "^DB_USERNAME=(.*)$") { $dbUser=$Matches[1].Trim() }
  if ($line -match "^DB_PASSWORD=(.*)$") { $dbPass=$Matches[1].Trim().Trim('"').Trim("'") }
  if ($line -match "^DB_DATABASE=(.*)$") { $dbName=$Matches[1].Trim() }
  if ($line -match "^DB_HOST=(.*)$") { $dbHost=$Matches[1].Trim() }
  if ($line -match "^DB_PORT=(.*)$") { $dbPort=$Matches[1].Trim() }
}
$env:PGPASSWORD = $dbPass
$dump = "$backup\db.dump"
try {
  & "$root\pgsql\bin\pg_dump.exe" -Fc -h $dbHost -p $dbPort -U $dbUser -d $dbName -f $dump 2>&1 | Out-Null
} catch {
  "  (pg_dump menulis warning: " + $_.Exception.Message + ")"
}
if ((Test-Path $dump) -and ((Get-Item $dump).Length -gt 0)) {
  "  db dump: $dump (" + (Get-Item $dump).Length + " B)"
} else {
  throw "BACKUP DB GAGAL (dump kosong/tidak ada)"
}

"=== 2. COPY STAGING -> LIVE ==="
foreach ($m in $map) {
  Copy-Item $m.stg $m.live -Force
  "  copied -> $($m.live)"
}

"=== 3. GERBANG SHA ==="
foreach ($m in $map) {
  $hs = (Get-FileHash $m.stg -Algorithm SHA256).Hash.ToLower()
  $hl = (Get-FileHash $m.live -Algorithm SHA256).Hash.ToLower()
  if ($hs -ne $hl) { throw "SHA TIDAK COCOK: $($m.live)" }
  "  SHA OK: $hl  $($m.live)"
}

"=== 4. CLEAR CACHE + RESET OPCACHE ==="
Push-Location $app
& "$root\php\php.exe" artisan optimize:clear 2>&1 | ForEach-Object { "  " + $_ }
Pop-Location

# ⭐⭐⭐ WAJIB: recycle app pool. OPcache server ini punya
# validate_timestamps=0 + enable_cli=0 => file PHP yang BARU di-upload TIDAK
# pernah dipakai oleh worker FastCGI (CLI bypass OPcache, jadi verifikasi CLI
# bisa hijau padahal web masih jalan kode LAMA).
& "$env:windir\System32\inetsrv\appcmd.exe" recycle apppool /apppool.name:TicketingAppPool
Start-Sleep -Seconds 3
"  app pool recycled (OPcache reset)"

"=== 5. VERIFIKASI ==="
& "$root\php\php.exe" "$app\verify_pairing_case.php"
$verif = $LASTEXITCODE
if ($verif -ne 0) {
  "  !! VERIFIKASI GAGAL -> ROLLBACK FILE LANGSUNG"
  foreach ($m in $map) {
    Copy-Item "$backup\$($m.bak)" $m.live -Force
    $hr = (Get-FileHash $m.live -Algorithm SHA256).Hash.ToLower()
    "  rollback: $($m.live)  sha=$hr"
  }
  throw "DEPLOY GAGAL, sudah di-rollback"
}

"=== 6. CLEANUP ==="
Remove-Item "$stg" -Recurse -Force -ErrorAction SilentlyContinue
Remove-Item "$app\verify_pairing_case.php" -Force -ErrorAction SilentlyContinue
"  staging & skrip verifikasi dibersihkan"

"=== DEPLOY HOTFIX PAIRING SELESAI ==="

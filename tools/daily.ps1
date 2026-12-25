# 매일 통계를 모아 새 주소(와 예비 주소)에 올립니다. GitHub 없이 이 PC에서 실행합니다.
# 사용법: powershell -NoProfile -ExecutionPolicy Bypass -File tools\daily.ps1 [-DryRun]
#   -DryRun : 수집·정리·검사까지만 하고 올리지 않음
# 작업은 tools\daily\work 안에서만 하므로 저장소의 데이터·아이콘·번역 파일은 바뀌지 않습니다.
# 기록: tools\daily\log.txt, 날짜별 보관: tools\daily\archive\data-<날짜>.zip (최근 30개)
param([switch]$DryRun)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$base = Join-Path $PSScriptRoot "daily"
$work = Join-Path $base "work"
$out = Join-Path $work "out"
$arc = Join-Path $base "archive"
$log = Join-Path $base "log.txt"
New-Item -ItemType Directory -Force "$work\tools", "$work\app\src\main\assets", $arc | Out-Null

$source = ""
function Write-Log([string]$m) {
    if ($script:source) { $m = $m -ireplace [regex]::Escape($script:source.Split(".")[0]), "<출처>" }  # 데이터 출처 이름은 기록에 남기지 않음
    $line = "{0}  {1}" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"), $m
    Write-Host $line
    Add-Content -Path $log -Value $line -Encoding UTF8
}
# 프로그램을 작업 폴더에서 실행하고, 실패하면 마지막 출력 몇 줄을 기록
function Invoke-Step([string]$name, [string]$command) {
    $tmp = Join-Path $base "step.txt"
    $sw = [Diagnostics.Stopwatch]::StartNew()
    Push-Location $work
    try { cmd /c "$command > `"$tmp`" 2>&1"; $code = $LASTEXITCODE } finally { Pop-Location }
    $tail = (Get-Content $tmp -Encoding UTF8 -Tail 5) -join " | "
    Remove-Item $tmp -ErrorAction SilentlyContinue
    if ($code -ne 0) { throw "$name 실패 (코드 $code): $tail" }
    Write-Log ("{0} 완료 ({1}초)" -f $name, [int]$sw.Elapsed.TotalSeconds)
}
# 올린 주소에서 다시 받아 날짜가 맞는지 확인
function Test-Site([string]$name, [string]$url, $ver) {
    if (-not $url) { Write-Log "$name 주소가 비어 있어 확인은 건너뜀"; return }
    for ($i = 1; $i -le 6; $i++) {
        try {
            $r = Invoke-RestMethod -Uri ($url + "version.json?t=" + [DateTime]::Now.Ticks) -TimeoutSec 15
            if ($r.date -eq $ver.date -and $r.time -eq $ver.time) { Write-Log "$name 확인: $($r.date) $($r.time)"; return }
        } catch { }
        Start-Sleep -Seconds 5
    }
    throw "$name 확인 실패: 올린 날짜가 보이지 않음"
}

$mutex = New-Object Threading.Mutex($false, "FreeWorldDailyData")
if (-not $mutex.WaitOne(0)) { Write-Host "이미 실행 중입니다"; exit 0 }
try {
    # ---- 설정 ----
    $srcFile = Join-Path $PSScriptRoot "source.local"
    if ($env:FW_SOURCE) { $source = $env:FW_SOURCE.Trim() } elseif (Test-Path $srcFile) { $source = (Get-Content $srcFile -Raw).Trim() }
    if (-not $source) { throw "데이터 도메인이 없습니다 (환경 변수 FW_SOURCE 또는 tools\source.local)" }
    $env:FW_SOURCE = $source
    $cfg = @{}
    $cfgFile = Join-Path $PSScriptRoot "hosting.local"
    if (Test-Path $cfgFile) {
        foreach ($l in Get-Content $cfgFile -Encoding UTF8) { if ($l -match '^\s*([A-Z_]+)\s*=\s*(\S.*?)\s*$') { $cfg[$matches[1]] = $matches[2] } }
    }
    # 토큰이 있으면 토큰으로, 없으면 이 PC의 wrangler 로그인(CLOUDFLARE_LOGIN=1)으로 올림
    $useToken = $cfg.CLOUDFLARE_API_TOKEN -and $cfg.CLOUDFLARE_ACCOUNT_ID
    $useCf = $useToken -or $cfg.CLOUDFLARE_LOGIN -eq "1"
    $useFb = $cfg.FIREBASE_PROJECT -and $cfg.GOOGLE_APPLICATION_CREDENTIALS
    if (-not $DryRun -and -not $useCf -and -not $useFb) { throw "올릴 곳이 없습니다. tools\hosting.example을 hosting.local로 복사해 채우세요" }

    # ---- 수집 (작업 폴더) ----
    Write-Log ("시작" + $(if ($DryRun) { " (올리지 않는 시험)" } else { "" }))
    foreach ($f in "collect.mjs", "publish.mjs", "rewards.json") { Copy-Item (Join-Path $PSScriptRoot $f) "$work\tools\" -Force }
    if (-not (Test-Path "$work\tools\translations.json")) { Copy-Item (Join-Path $PSScriptRoot "translations.json") "$work\tools\" }
    if (-not (Test-Path "$work\app\src\main\assets\icons")) { Copy-Item (Join-Path $root "app\src\main\assets\icons") "$work\app\src\main\assets\icons" -Recurse }
    foreach ($f in "app.json", "notice.json", "creator.json") {
        Remove-Item "$work\$f" -ErrorAction SilentlyContinue
        if (Test-Path (Join-Path $root $f)) { Copy-Item (Join-Path $root $f) $work }
    }
    Invoke-Step "수집" "node tools\collect.mjs"
    Invoke-Step "정리" "node tools\publish.mjs"

    # ---- 검사: 이상한 데이터는 올리지 않음 ----
    $ver = Get-Content "$out\version.json" -Raw -Encoding UTF8 | ConvertFrom-Json
    $size = (Get-Item "$out\data.json").Length
    if ($ver.date -ne (Get-Date -Format "yyyy-MM-dd") -and $ver.date -ne (Get-Date).AddMinutes(-30).ToString("yyyy-MM-dd")) { throw "데이터 날짜가 오늘이 아님: $($ver.date)" }
    if ($ver.comps -lt 20) { throw "조합 수가 너무 적음: $($ver.comps)" }
    if ($ver.icons.Count -lt 300) { throw "아이콘 수가 너무 적음: $($ver.icons.Count)" }
    if ($size -lt 500KB -or $size -gt 10MB) { throw "data.json 크기가 이상함: $size" }
    if ((Get-Content "$out\data.json" -Raw -Encoding UTF8) -match [regex]::Escape($source)) { throw "data.json에 데이터 출처 주소가 들어 있음" }
    Write-Log "검사 통과: $($ver.date) $($ver.time) · $($ver.patch) 패치 · 조합 $($ver.comps)개 · 아이콘 $($ver.icons.Count)개 · data.json $([int]($size/1KB))KB"

    # ---- 보관 ----
    $zip = Join-Path $arc "data-$($ver.date).zip"
    Compress-Archive -Path "$out\*" -DestinationPath $zip -Force
    Get-ChildItem $arc -Filter "data-*.zip" | Sort-Object Name -Descending | Select-Object -Skip 30 | Remove-Item

    # ---- 올릴 설정 파일 (PC 웹 통계가 다른 주소에서 읽을 수 있게 CORS 허용) ----
    $utf8 = New-Object Text.UTF8Encoding $false
    $name = if ($cfg.WORKER_NAME) { $cfg.WORKER_NAME } else { "tft-data" }
    [IO.File]::WriteAllText("$out\_headers", "/*`n  Access-Control-Allow-Origin: *`n  X-Robots-Tag: noindex`n", $utf8)
    [IO.File]::WriteAllText("$work\wrangler.json", (@{ name = $name; compatibility_date = "2026-12-01"; workers_dev = $true; assets = @{ directory = "./out" } } | ConvertTo-Json -Depth 5), $utf8)
    [IO.File]::WriteAllText("$work\firebase.json", (@{ hosting = @{ public = "out"; ignore = @("_headers"); headers = @(@{ source = "**"; headers = @(@{ key = "Access-Control-Allow-Origin"; value = "*" }, @{ key = "X-Robots-Tag"; value = "noindex" }, @{ key = "Cache-Control"; value = "no-cache" }) }) } } | ConvertTo-Json -Depth 8), $utf8)
    if ($DryRun) { Write-Log "시험 끝: 올리지 않음"; exit 0 }

    # ---- 올리기: 한 곳이 실패해도 다른 곳은 계속 ----
    $failed = @()
    if ($useCf) {
        try {
            if ($cfg.CLOUDFLARE_ACCOUNT_ID) { $env:CLOUDFLARE_ACCOUNT_ID = $cfg.CLOUDFLARE_ACCOUNT_ID }
            if ($useToken) { $env:CLOUDFLARE_API_TOKEN = $cfg.CLOUDFLARE_API_TOKEN }
            $env:WRANGLER_SEND_METRICS = "false"
            $env:WRANGLER_OUTPUT_FILE_PATH = "$base\deploy.jsonl"   # 올린 주소가 적히는 파일
            Remove-Item $env:WRANGLER_OUTPUT_FILE_PATH -ErrorAction SilentlyContinue
            Invoke-Step "새 주소 올리기" "npx --yes wrangler@4 deploy --config wrangler.json"
            Test-Site "새 주소" $cfg.PRIMARY_URL $ver
        } catch { $failed += "새 주소"; Write-Log "오류: $($_.Exception.Message)" }
    }
    if ($useFb) {
        try {
            $env:GOOGLE_APPLICATION_CREDENTIALS = $cfg.GOOGLE_APPLICATION_CREDENTIALS
            Invoke-Step "예비 주소 올리기" "npx --yes firebase-tools deploy --only hosting --project $($cfg.FIREBASE_PROJECT) --non-interactive"
            Test-Site "예비 주소" $cfg.BACKUP_URL $ver
        } catch { $failed += "예비 주소"; Write-Log "오류: $($_.Exception.Message)" }
    }
    if ($failed) { throw ("올리지 못한 곳: " + ($failed -join ", ")) }
    Write-Log "모두 끝"
} catch {
    Write-Log "실패: $($_.Exception.Message)"
    exit 1
} finally {
    $mutex.ReleaseMutex()
}

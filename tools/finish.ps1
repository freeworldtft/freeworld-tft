# Cloudflare 가입 뒤 남은 일을 한 번에 이어서 합니다.
#   로그인(코드 입력) → 첫 업로드 → 앱과 같은 방식으로 받아 보기 → 앱에 주소 넣기 → 빌드 → 에뮬레이터 시험
# 사용법: powershell -NoProfile -ExecutionPolicy Bypass -File tools\finish.ps1
# 로그인 화면의 로그인과 허용 단추는 사람이 직접 누릅니다. 플레이 업로드와 스케줄러 등록은 하지 않습니다.
#   -SkipUpload : 이미 올렸으면 업로드를 건너뛰고 확인부터
#   -Rehearse   : 로그인·업로드 없이 이 PC의 가짜 주소(포트 번호)로 연습. 저장소가 아닌 임시 사본에서만 쓸 것
param([switch]$SkipUpload, [int]$Rehearse = 0, [string]$OldApk = "FreeWorldTFT-2026-12-22.apk")
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$utf8 = New-Object Text.UTF8Encoding $false
$cfgFile = Join-Path $PSScriptRoot "hosting.local"
$out = Join-Path $PSScriptRoot "daily\work\out"
$app = Join-Path $root "app"
$pkg = "com.freeworld.tft"
function Say([string]$m) { Write-Host ("[{0}] {1}" -f (Get-Date -Format "HH:mm:ss"), $m) }
function Get-Cfg([string]$k) { if (Test-Path $cfgFile) { foreach ($l in [IO.File]::ReadAllLines($cfgFile)) { if ($l -match "^\s*$k\s*=\s*(\S.*?)\s*$") { return $matches[1] } } }; return "" }
function Set-Cfg([string]$k, [string]$v) {
    if (-not (Test-Path $cfgFile)) { Copy-Item (Join-Path $PSScriptRoot "hosting.example") $cfgFile }
    $lines = [IO.File]::ReadAllLines($cfgFile); $hit = $false
    $lines = @($lines | ForEach-Object { if ($_ -match "^\s*$k\s*=") { $hit = $true; "$k=$v" } else { $_ } })
    if (-not $hit) { $lines += "$k=$v" }
    [IO.File]::WriteAllLines($cfgFile, $lines, $utf8)
}
function Invoke-Build([string]$dir) {
    $r = & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $dir "tools\build.ps1")
    if ($LASTEXITCODE) { throw ("빌드 실패: " + (($r | Select-Object -Last 5) -join " | ")) }
}

# ---- 1. 로그인과 업로드 ----
if ($Rehearse) {
    if (Test-Path (Join-Path $root ".git")) { throw "연습은 임시 사본에서만 합니다" }
    $url = "http://127.0.0.1:$Rehearse/"; $appUrl = "http://10.0.2.2:$Rehearse/"
} else {
    if (-not $SkipUpload) {
        if (-not (Get-Cfg "CLOUDFLARE_API_TOKEN")) {
            $env:WRANGLER_SEND_METRICS = "false"
            Say "Cloudflare 로그인 확인 (처음이면 공식 도구 wrangler를 내려받아 1~2분 걸림)"
            $who = (cmd /c "npx --yes wrangler@4 whoami 2>&1") -join "`n"
            if ($who -notmatch "logged in") {
                Say "아래 주소를 FreeWorld 크롬에서 열고 코드를 넣은 뒤 허용(Allow)을 눌러 주세요 (5분 안에)"
                cmd /c "npx --yes wrangler@4 login --device --browser=false --scopes account:read user:read workers_scripts:write"
                $who = (cmd /c "npx --yes wrangler@4 whoami 2>&1") -join "`n"
                if ($who -notmatch "logged in") { throw "로그인이 확인되지 않았습니다. 다시 실행하거나 토큰 방식을 쓰세요 (store\github-없이-운영.md 3번)" }
            }
            Set-Cfg "CLOUDFLARE_LOGIN" "1"
        }
        Say "통계 수집과 첫 업로드"
        & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot "daily.ps1")
        if ($LASTEXITCODE) { throw "업로드 실패. tools\daily\log.txt를 확인하세요" }
        $dep = Join-Path $PSScriptRoot "daily\deploy.jsonl"
        if ((Test-Path $dep) -and ([IO.File]::ReadAllText($dep) -match '([a-z0-9-]+\.[a-z0-9-]+\.workers\.dev)')) { Set-Cfg "PRIMARY_URL" "https://$($matches[1])/" }
    }
    $url = Get-Cfg "PRIMARY_URL"; $appUrl = $url
    if ($url -notmatch '^https://[^\s"]+/$') { throw "올린 주소를 찾지 못했습니다. Cloudflare의 Workers 화면에 나온 주소를 hosting.local의 PRIMARY_URL에 적고 -SkipUpload로 다시 실행하세요" }
}
Say "주소: $url"

# ---- 2. 앱과 같은 방식(주소 뒤 ?t=, gzip, 안드로이드 이름)으로 받아서 올린 파일과 비교 ----
$ver = [IO.File]::ReadAllText("$out\version.json") | ConvertFrom-Json
$tmp = Join-Path $env:TEMP ("fw-" + [Guid]::NewGuid().ToString("N")); New-Item -ItemType Directory $tmp | Out-Null
foreach ($f in @("version.json", "data.json", "icons/$($ver.icons[0]).webp", "icons/$($ver.icons[-1]).webp")) {
    $ok = $false; $info = ""
    for ($i = 1; $i -le 30 -and -not $ok; $i++) {   # 새 주소는 열리는 데 몇 분 걸릴 수 있음
        $info = & curl.exe -s -m 20 --compressed -H "Accept-Encoding: gzip" -H "Cache-Control: no-cache" -A "Dalvik/2.1.0 (Linux; U; Android 14; SM-S921N)" -o "$tmp\f" -w "%{http_code}, %{size_download}B" "$url$f`?t=$([DateTime]::Now.Ticks)"
        $ok = $info -like "200*" -and (Get-FileHash "$tmp\f").Hash -eq (Get-FileHash (Join-Path $out $f)).Hash
        if (-not $ok) { Start-Sleep -Seconds 10 }
    }
    if (-not $ok) { throw "받은 파일이 올린 파일과 다르거나 열리지 않음: $f ($info)" }
    Say "받기 확인: $f ($info)"
}
$code = & curl.exe -s -m 20 -o NUL -w "%{http_code}" "$url`icons/none.webp"
if ($code -ne "404") { throw "없는 파일에 404가 아니라 $code 를 돌려줌" }

# ---- 3. 앱에 주소와 최신 통계를 넣고 빌드 ----
$upd = Join-Path $app "src\main\java\com\freeworld\tft\Updater.java"
$s = [IO.File]::ReadAllText($upd)
$rx = [regex]'"[^"\r\n]*"(, // 1\) 새 주소)'
if ($rx.Matches($s).Count -ne 1) { throw "Updater.java에서 새 주소 칸을 찾지 못함" }
$s = $rx.Replace($s, { param($m) '"' + $appUrl + '"' + $m.Groups[1].Value })
[IO.File]::WriteAllText($upd, $s, $utf8)
if ($Rehearse) {
    $mf = Join-Path $app "src\main\AndroidManifest.xml"; $x = [IO.File]::ReadAllText($mf)
    if ($x -notmatch "usesCleartextTraffic") { [IO.File]::WriteAllText($mf, $x.Replace("<application", '<application android:usesCleartextTraffic="true"'), $utf8) }
}
Copy-Item "$out\data.json" (Join-Path $app "src\main\assets\data.json") -Force
[IO.File]::WriteAllText((Join-Path $app "data.properties"), "dataDate=$($ver.date)`n", $utf8)
foreach ($p in $ver.icons) { $d = Join-Path $app "src\main\assets\icons\$p.webp"; if (-not (Test-Path $d)) { Copy-Item "$out\icons\$p.webp" $d } }
Say "빌드"
Invoke-Build $root
$apk = Join-Path $root "FreeWorldTFT-$($ver.date).apk"

# 시험용 사본: 통계 날짜를 옛날로 바꾸고 아이콘 하나를 뺀 앱 (임시 키로 서명, 배포하지 않음)
$t = Join-Path $tmp "app-test"; New-Item -ItemType Directory -Force "$t\tools" | Out-Null
Copy-Item $app "$t\app" -Recurse; Copy-Item (Join-Path $PSScriptRoot "build.ps1") "$t\tools\"
$dj = "$t\app\src\main\assets\data.json"
[IO.File]::WriteAllText($dj, [IO.File]::ReadAllText($dj).Replace('"date":"' + $ver.date + '"', '"date":"2026-01-01"'), $utf8)
[IO.File]::WriteAllText("$t\app\data.properties", "dataDate=2026-01-01`n", $utf8)
Remove-Item "$t\app\src\main\assets\icons\$($ver.icons[0]).webp"
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { (Get-ChildItem "C:\Program Files\Microsoft" -Directory -Filter "jdk-17*" | Select-Object -First 1).FullName }
cmd /c "`"$jdk\bin\keytool.exe`" -genkeypair -keystore `"$t\tools\freeworld.keystore`" -storepass testtest -keypass testtest -alias t -keyalg RSA -validity 30 -dname CN=test 2>nul"
[IO.File]::WriteAllText("$t\tools\keystore.local", "testtest", $utf8)
Invoke-Build $t

# ---- 4. 에뮬레이터 시험 (읽기 전용으로 켜서 가상 기기는 바뀌지 않음) ----
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$adb = Join-Path $sdk "platform-tools\adb.exe"; $dev = "emulator-5554"; $started = $false
if (-not ((& $adb devices) -match $dev)) {
    Say "에뮬레이터 켜는 중"
    Start-Process (Join-Path $sdk "emulator\emulator.exe") "-avd fwtest -port 5554 -read-only -no-snapshot-save -no-audio -no-boot-anim -no-window" -WindowStyle Hidden; $started = $true
}
for ($i = 0; $i -lt 120; $i++) { if (((& $adb devices) -match "$dev\s+device") -and ("" + (& $adb -s $dev shell getprop sys.boot_completed)).Trim() -eq "1") { break }; Start-Sleep 1 }
$h = ([Uri]$appUrl).Host   # 막 켠 에뮬레이터는 인터넷 연결이 늦으므로 기다림
for ($i = 0; $i -lt 60; $i++) { if (((& $adb -s $dev shell "ping -c 1 -W 2 $h 2>&1") -join " ") -match "bytes from") { break }; Start-Sleep 1 }
function Install-App([string]$file) { $r = (& $adb -s $dev install -r $file) -join " "; if ($r -notmatch "Success") { throw "설치 실패: $file $r" } }
function Start-App {
    $l = ""
    foreach ($try in 1, 2) {   # 막 켠 에뮬레이터가 바쁘면 앱이 안 뜰 때가 있어 한 번 더 켬
        & $adb -s $dev shell appops set $pkg SYSTEM_ALERT_WINDOW allow
        & $adb -s $dev shell am force-stop $pkg; & $adb -s $dev logcat -c
        $st = (& $adb -s $dev shell am start -W -n "$pkg/.MainActivity") -join " "
        for ($i = 0; $i -lt 40; $i++) { Start-Sleep 1; $l = (& $adb -s $dev logcat -d -v raw -s FWUpdate AndroidRuntime) -join "`n"; if ($l -match "done changed") { return $l } }
        Say "앱이 확인을 끝내지 못함 ($try 번째): $st / $l"
    }
    throw "앱이 새 통계 확인을 끝내지 못함"
}
$console = [Console]::OutputEncoding; [Console]::OutputEncoding = $utf8
try {
    $have = (& $adb -s $dev shell pm list packages $pkg) -join ""
    if ($have -match $pkg) { & $adb -s $dev uninstall $pkg | Out-Null }
    Install-App (Join-Path $root $OldApk); Install-App $apk
    $l = Start-App
    if ($l -match [regex]::Escape("fail $appUrl") -or $l -notmatch "remote=$($ver.date)") { throw "새 버전이 새 주소에서 확인하지 못함: $l" }
    Say "덮어쓰기 뒤 새 주소에서 확인됨 ($OldApk 위에 설치)"
    & $adb -s $dev uninstall $pkg | Out-Null
    Install-App "$t\FreeWorldTFT-2026-01-01.apk"
    $l = Start-App
    if ($l -match [regex]::Escape("fail $appUrl") -or $l -notmatch "done changed=true") { throw "옛 통계 앱이 새 통계를 받지 못함: $l" }
    Say ("새 통계 받기 확인: " + (($l -split "`n") | Where-Object { $_ -match "done changed" } | Select-Object -Last 1))
    & $adb -s $dev uninstall $pkg | Out-Null
} finally {
    [Console]::OutputEncoding = $console
    if ($started) { & $adb -s $dev emu kill | Out-Null }
}

# ---- 5. 나눠 줄 apk zip ----
$name = "롤체버블_$($ver.date)"
Copy-Item $apk "$tmp\$name.apk"
Compress-Archive -Path "$tmp\$name.apk" -DestinationPath (Join-Path $root "$name.zip") -Force
Remove-Item $tmp -Recurse -Force
Say "끝. 플레이에 올릴 파일: FreeWorldTFT-$($ver.date).aab / 티스토리용: $name.zip"

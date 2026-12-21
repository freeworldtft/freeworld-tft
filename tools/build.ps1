# FreeWorld TFT 빌드 (Gradle 없이 Android SDK 도구만 사용)
# 사용법: powershell -ExecutionPolicy Bypass -File tools\build.ps1
# 결과: FreeWorldTFT-<날짜>.apk (직접 배포용) + FreeWorldTFT-<날짜>.aab (플레이스토어 업로드용)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$app = Join-Path $root "app"
$out = Join-Path $root "build"

# ---- 도구 위치 ----
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$bt = Get-ChildItem (Join-Path $sdk "build-tools") -Directory | Sort-Object Name -Descending | Select-Object -First 1
$platform = Get-ChildItem (Join-Path $sdk "platforms") -Directory | Sort-Object Name -Descending | Select-Object -First 1
if (-not $bt -or -not $platform) { throw "Android SDK(build-tools, platforms)를 찾지 못했습니다: $sdk" }
$androidJar = Join-Path $platform.FullName "android.jar"
$aapt2 = Join-Path $bt.FullName "aapt2.exe"
$d8 = Join-Path $bt.FullName "d8.bat"
$zipalign = Join-Path $bt.FullName "zipalign.exe"
$apksigner = Join-Path $bt.FullName "apksigner.bat"
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { (Get-ChildItem "C:\Program Files\Microsoft" -Directory -Filter "jdk-17*" | Select-Object -First 1).FullName }
if (-not $jdk) { throw "JDK 17을 찾지 못했습니다" }
$env:JAVA_HOME = $jdk
$env:Path = "$jdk\bin;$env:Path"
$javac = Join-Path $jdk "bin\javac.exe"
$jar = Join-Path $jdk "bin\jar.exe"
$keytool = Join-Path $jdk "bin\keytool.exe"
$jarsigner = Join-Path $jdk "bin\jarsigner.exe"
$java = Join-Path $jdk "bin\java.exe"
$bundletool = Join-Path $root "tools\bundletool.jar"   # github.com/google/bundletool 공식 릴리스

# ---- 앱 이름 (데이터 날짜는 앱 안에 표시. 데이터는 매일 자동 갱신) ----
$date = (Get-Content (Join-Path $app "data.properties") | Where-Object { $_ -like "dataDate=*" }) -replace "dataDate=", ""
$valuesDir = Join-Path $app "src\main\res\values"
$buildTime = Get-Date -Format "yyMMdd_HHmm"   # 앱 안 설정에 보이는 빌드 시각 (예: 261217_1301)
$strings = "<?xml version=`"1.0`" encoding=`"utf-8`"?>`n<resources>`n    <string name=`"app_name`">FreeWorld TFT</string>`n    <string name=`"build_time`">$buildTime</string>`n</resources>`n"
[IO.File]::WriteAllText((Join-Path $valuesDir "strings.xml"), $strings, (New-Object Text.UTF8Encoding $false))
$versionCode = [int](Get-Date -Format "yyMMddHH")   # 앱 버전 번호 (예: 26121715). 배포할 때마다 커져야 함

Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "$out\classes", "$out\dex" | Out-Null
$targetSdk = 36   # 플레이스토어: 2026-08-31부터 새 앱·업데이트는 Android 16(API 36) 이상 대상

Write-Host "[1/6] 리소스 컴파일"
& $aapt2 compile --dir (Join-Path $app "src\main\res") -o "$out\res.zip"
if ($LASTEXITCODE) { throw "aapt2 compile 실패" }
& $aapt2 link -o "$out\base.apk" -I $androidJar --manifest (Join-Path $app "src\main\AndroidManifest.xml") `
    --min-sdk-version 26 --target-sdk-version $targetSdk `
    --version-code $versionCode --version-name $date "$out\res.zip"
if ($LASTEXITCODE) { throw "aapt2 link 실패" }
# AAB용 (리소스를 protobuf 형식으로)
& $aapt2 link --proto-format -o "$out\proto.apk" -I $androidJar --manifest (Join-Path $app "src\main\AndroidManifest.xml") `
    --min-sdk-version 26 --target-sdk-version $targetSdk `
    --version-code $versionCode --version-name $date "$out\res.zip"
if ($LASTEXITCODE) { throw "aapt2 link(proto) 실패" }

Write-Host "[2/6] 자바 컴파일"
$srcs = Get-ChildItem (Join-Path $app "src\main\java") -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& $javac --release 11 -encoding UTF-8 -nowarn -classpath $androidJar -d "$out\classes" @srcs
if ($LASTEXITCODE) { throw "javac 실패" }

Write-Host "[3/6] DEX 변환"
& $jar cf "$out\classes.jar" -C "$out\classes" .
& $d8 --release --min-api 26 --lib $androidJar --output "$out\dex" "$out\classes.jar"
if ($LASTEXITCODE) { throw "d8 실패" }

Write-Host "[4/6] APK 묶기"
Copy-Item "$out\base.apk" "$out\unsigned.apk"
Push-Location "$out\dex"; & $jar uf "$out\unsigned.apk" classes.dex; Pop-Location
# 에셋은 jar로 넣어야 경로 구분자가 '/'로 들어갑니다 (aapt2 -A 는 Windows에서 '\'를 씀)
& $jar uf "$out\unsigned.apk" -C (Join-Path $app "src\main") assets
& $zipalign -p -f 4 "$out\unsigned.apk" "$out\aligned.apk"
if ($LASTEXITCODE) { throw "zipalign 실패" }

Write-Host "[5/6] 서명"
# 서명 키와 비밀번호는 git에 올리지 않음 (둘 다 .gitignore)
#  - tools\freeworld.keystore : 서명 키. 잃어버리면 기존 앱 위에 업데이트할 수 없으니 백업 필수
#  - tools\keystore.local     : 서명 비밀번호 한 줄 (tools\change-key-password.ps1 로 바꿈)
# 키가 없을 때 새 키를 만들지 않음: 다른 키로 서명한 APK는 기존 사용자 앱 위에 설치되지 않음
$ks = Join-Path $root "tools\freeworld.keystore"
if (-not (Test-Path $ks)) { throw "서명 키(tools\freeworld.keystore)가 없습니다. 백업해 둔 키를 이 위치에 복사하세요." }
$pwFile = Join-Path $root "tools\keystore.local"
if (-not (Test-Path $pwFile)) { throw "서명 비밀번호 파일(tools\keystore.local)이 없습니다." }
$final = Join-Path $root "FreeWorldTFT-$date.apk"
& $apksigner sign --ks $ks --ks-pass "file:$pwFile" --out $final "$out\aligned.apk"
if ($LASTEXITCODE) { throw "apksigner 실패" }
$size = [math]::Round((Get-Item $final).Length / 1MB, 2)
Write-Host "완료: $final ($size MB)"

Write-Host "[6/6] 플레이스토어용 AAB"
if (-not (Test-Path $bundletool)) { Write-Host "  tools\bundletool.jar 가 없어 AAB는 건너뜁니다"; return }
# 모듈 구조: manifest/AndroidManifest.xml, resources.pb, res/, dex/, assets/
$mod = "$out\module"
New-Item -ItemType Directory -Force $mod | Out-Null
Push-Location $mod
& $jar xf "$out\proto.apk"
New-Item -ItemType Directory -Force "manifest", "dex" | Out-Null
Move-Item AndroidManifest.xml manifest\
Copy-Item "$out\dex\classes.dex" dex\
Copy-Item -Recurse (Join-Path $app "src\main\assets") assets
& $jar cfM "$out\base.zip" .
Pop-Location
$aab = Join-Path $root "FreeWorldTFT-$date.aab"
Remove-Item $aab -ErrorAction SilentlyContinue
& $java -jar $bundletool build-bundle --modules="$out\base.zip" --output=$aab
if ($LASTEXITCODE) { throw "bundletool 실패" }
# 같은 키로 서명 (플레이 앱 서명에서 '기존 키 사용'을 고르면 이 키가 업로드 키도 됨)
$alias = ((& $keytool -list -keystore $ks -storepass:file $pwFile) | Select-String "PrivateKeyEntry" | Select-Object -First 1).ToString().Split(",")[0].Trim()
& $jarsigner -keystore $ks -storepass:file $pwFile -keypass:file $pwFile -sigalg SHA256withRSA -digestalg SHA-256 $aab $alias | Out-Null
if ($LASTEXITCODE) { throw "AAB 서명 실패" }
$size = [math]::Round((Get-Item $aab).Length / 1MB, 2)
Write-Host "완료: $aab ($size MB)"

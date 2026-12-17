# 앱(APK) 다운로드 수를 버전별로 보여줍니다.  사용: powershell -File tools\downloads.ps1
$rels = Invoke-RestMethod -Uri "https://api.github.com/repos/freeworldtft/freeworld-tft/releases?per_page=100" -Headers @{ "User-Agent" = "freeworld-tft" }
$total = 0
foreach ($r in $rels) {
    if (-not $r.tag_name.StartsWith("app-")) { continue }
    $n = 0
    foreach ($a in $r.assets) { if ($a.name.EndsWith(".apk")) { $n += $a.download_count } }
    $total += $n
    Write-Output ("{0}  {1}회" -f $r.tag_name, $n)
}
Write-Output ("합계  {0}회" -f $total)

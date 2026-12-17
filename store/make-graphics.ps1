# 스토어용 아이콘(512x512)과 대표 이미지(1024x500)를 만듭니다.  사용: powershell -File store\make-graphics.ps1
Add-Type -AssemblyName PresentationCore, PresentationFramework, WindowsBase
$root = Split-Path $PSScriptRoot -Parent
$src = Join-Path $root "app\src\main\res\drawable-nodpi\dog.webp"
$fs = [IO.File]::OpenRead($src)
$dog = [Windows.Media.Imaging.BitmapDecoder]::Create($fs, 'None', 'OnLoad').Frames[0]
$fs.Close()
# 스티커 테두리를 잘라 얼굴 중심으로
$w = $dog.PixelWidth; $h = $dog.PixelHeight
$crop = New-Object Windows.Media.Imaging.CroppedBitmap($dog, (New-Object Windows.Int32Rect([int]($w*0.09), [int]($h*0.08), [int]($w*0.82), [int]($h*0.82))))

function Save-Png($visual, $pw, $ph, $path) {
    $rtb = New-Object Windows.Media.Imaging.RenderTargetBitmap($pw, $ph, 96, 96, [Windows.Media.PixelFormats]::Pbgra32)
    $rtb.Render($visual)
    $enc = New-Object Windows.Media.Imaging.PngBitmapEncoder
    $enc.Frames.Add([Windows.Media.Imaging.BitmapFrame]::Create($rtb))
    $out = [IO.File]::Create($path); $enc.Save($out); $out.Close()
    Write-Output "만듦: $path"
}
function Brush($hex) { New-Object Windows.Media.SolidColorBrush([Windows.Media.ColorConverter]::ConvertFromString($hex)) }

# ---- 아이콘 512x512: 흰 바탕 + 강아지 (구글이 모서리를 둥글게 잘라 줌) ----
$v = New-Object Windows.Media.DrawingVisual
$dc = $v.RenderOpen()
$dc.DrawRectangle((Brush "#FFFFFF"), $null, (New-Object Windows.Rect(0, 0, 512, 512)))
$dc.DrawImage($crop, (New-Object Windows.Rect(36, 36, 440, 440)))
$dc.Close()
Save-Png $v 512 512 (Join-Path $PSScriptRoot "icon-512.png")

# ---- 대표 이미지 1024x500 ----
$v = New-Object Windows.Media.DrawingVisual
$dc = $v.RenderOpen()
$bg = New-Object Windows.Media.LinearGradientBrush(([Windows.Media.ColorConverter]::ConvertFromString("#111318")), ([Windows.Media.ColorConverter]::ConvertFromString("#1F2A44")), 0)
$dc.DrawRectangle($bg, $null, (New-Object Windows.Rect(0, 0, 1024, 500)))
# 강아지 원형
$cx = 250; $cy = 250; $r = 165
$dc.DrawEllipse((Brush "#FFFFFF"), $null, (New-Object Windows.Point($cx, $cy)), ($r + 8), ($r + 8))
$dc.PushClip((New-Object Windows.Media.EllipseGeometry((New-Object Windows.Point($cx, $cy)), $r, $r)))
$dc.DrawImage($crop, (New-Object Windows.Rect(($cx - $r), ($cy - $r), ($r * 2), ($r * 2))))
$dc.Pop()
$dc.DrawEllipse($null, (New-Object Windows.Media.Pen((Brush "#5B9BFF"), 7)), (New-Object Windows.Point($cx, $cy)), ($r + 4), ($r + 4))
# 글자
$culture = [Globalization.CultureInfo]::GetCultureInfo("ko-KR")
function Text($s, $size, $hex, $bold) {
    $tf = New-Object Windows.Media.Typeface((New-Object Windows.Media.FontFamily("Malgun Gothic")), [Windows.FontStyles]::Normal, $(if ($bold) { [Windows.FontWeights]::Bold } else { [Windows.FontWeights]::Normal }), [Windows.FontStretches]::Normal)
    New-Object Windows.Media.FormattedText($s, $culture, [Windows.FlowDirection]::LeftToRight, $tf, $size, (Brush $hex), 1.0)
}
$dc.DrawText((Text "FreeWorld TFT" 66 "#FFFFFF" $true), (New-Object Windows.Point(470, 135)))
$dc.DrawText((Text "롤체 모바일 메타 오버레이" 38 "#C9D6F2" $true), (New-Object Windows.Point(474, 232)))
$dc.DrawText((Text "덱 · 배치 · 아이템 · 증강 티어를 게임 위에서" 24 "#A4A9B4" $false), (New-Object Windows.Point(476, 300)))
$dc.DrawText((Text "광고 없음  ·  매일 자동 갱신  ·  가벼움" 25 "#6FD66B" $true), (New-Object Windows.Point(476, 344)))
$dc.Close()
Save-Png $v 1024 500 (Join-Path $PSScriptRoot "feature-1024x500.png")

#Requires -Version 5.1
<#
  render.ps1 -- 河工大小助手图标资源包：把 src 下的 SVG 栅格化成全部 PNG。

  用法（本机没有 magick / sharp，用的是工程里既有的那条路：headless Chrome/Edge）：
    pwsh -File "D:\DeepSeek Works\haut-assistant\design\launcher\gen\render.ps1"

  渲染器探测顺序（谁在就用谁）：
    1. C:\Program Files\Google\Chrome\Application\chrome.exe          headless 截图
    2. C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe   headless 截图
    3. C:\Program Files\Microsoft\Edge\Application\msedge.exe         headless 截图
    4. C:\Program Files\Inkscape\bin\inkscape.exe                     inkscape 导出
  一个都找不到时打印「本机没有可用的 SVG 渲染器」并以退出码 1 结束，不会假装成功。

  产物：
    png\            各尺寸与各裁切的 PNG、Play 512、Splash 288、通知 24/48、favicon 16/32/48、apple-touch 180、PWA 192/512
    android\mipmap-<密度>\ic_launcher.png / ic_launcher_round.png / ic_launcher_roundrect.png
  最后调用 gen\post.py（Pillow）：合成 favicon.ico、拼预览图、核对尺寸与透明通道。

  一个坑（沿用 design\render.ps1 的结论）：Chrome/Edge 打开独立 SVG 文件时按 SVG 自己的固有宽高排版、
  不会缩放到视口 —— 视口给小了只会被裁掉一角。所以窗口尺寸给 SVG 的固有尺寸（512 或 24），
  缩放交给 --force-device-scale-factor，出来的位图 = 固有尺寸 x 缩放 = 目标尺寸。
#>

$ErrorActionPreference = 'Stop'
try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch { }

$gen = Split-Path -Parent $MyInvocation.MyCommand.Definition
if ([string]::IsNullOrEmpty($gen)) { $gen = $PSScriptRoot }
$root = Split-Path -Parent $gen            # design\launcher
$srcDir = Join-Path $root 'src'
$pngDir = Join-Path $root 'png'
$androidDir = Join-Path $root 'android'

foreach ($d in @($pngDir, $androidDir)) {
    if (-not (Test-Path -LiteralPath $d)) { New-Item -ItemType Directory -Path $d -Force | Out-Null }
}

# ---------- 1. 探测渲染器 ----------
$candidates = @(
    [pscustomobject]@{ Name = 'Chrome';   Kind = 'chromium'; Path = 'C:\Program Files\Google\Chrome\Application\chrome.exe' },
    [pscustomobject]@{ Name = 'Edge';     Kind = 'chromium'; Path = 'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe' },
    [pscustomobject]@{ Name = 'Edge';     Kind = 'chromium'; Path = 'C:\Program Files\Microsoft\Edge\Application\msedge.exe' },
    [pscustomobject]@{ Name = 'Inkscape'; Kind = 'inkscape'; Path = 'C:\Program Files\Inkscape\bin\inkscape.exe' }
)
$engine = $null
foreach ($c in $candidates) {
    if (Test-Path -LiteralPath $c.Path -PathType Leaf) { $engine = $c; break }
}
if ($null -eq $engine) {
    Write-Host '本机没有可用的 SVG 渲染器'
    foreach ($c in $candidates) { Write-Host ('  [' + $c.Name + '] ' + $c.Path) }
    exit 1
}
Write-Host ('渲染器：' + $engine.Name + '  ' + $engine.Path)

$profileDir = Join-Path $env:TEMP 'haut-launcher-svg-profile'
if (-not (Test-Path -LiteralPath $profileDir)) { New-Item -ItemType Directory -Path $profileDir -Force | Out-Null }

function Get-SvgIntrinsic([string]$path) {
    $text = [System.IO.File]::ReadAllText($path, [System.Text.Encoding]::UTF8)
    $tag = [regex]::Match($text, '<svg\b[^>]*>').Value
    $w = [regex]::Match($tag, 'width="([0-9.]+)"')
    $h = [regex]::Match($tag, 'height="([0-9.]+)"')
    if (-not $w.Success -or -not $h.Success) { throw ("读不出固有尺寸：" + $path) }
    return @([double]$w.Groups[1].Value, [double]$h.Groups[1].Value)
}

$script:failed = 0

function Render([string]$svgName, [string]$outPath, [int]$size, [bool]$alpha) {
    $svgPath = Join-Path $srcDir $svgName
    if (-not (Test-Path -LiteralPath $svgPath -PathType Leaf)) {
        Write-Host ('  ' + $svgName + ' -> 源文件不存在，跳过'); $script:failed++; return
    }
    $intr = Get-SvgIntrinsic $svgPath
    $scale = $size / $intr[0]
    $scaleText = $scale.ToString([System.Globalization.CultureInfo]::InvariantCulture)
    if (Test-Path -LiteralPath $outPath) { Remove-Item -LiteralPath $outPath -Force }

    if ($engine.Kind -eq 'chromium') {
        $fileUri = ([System.Uri](Get-Item -LiteralPath $svgPath).FullName).AbsoluteUri
        $parts = @(
            '--headless=new', '--disable-gpu', '--hide-scrollbars', '--no-first-run',
            '--no-default-browser-check',
            ('--force-device-scale-factor=' + $scaleText),
            '--virtual-time-budget=3000',
            ('--user-data-dir="' + $profileDir + '"'),
            ('--window-size=' + [int]$intr[0] + ',' + [int]$intr[1])
        )
        if ($alpha) { $parts += '--default-background-color=00000000' }
        $parts += ('--screenshot="' + $outPath + '"')
        $parts += ('"' + $fileUri + '"')
        $proc = Start-Process -FilePath $engine.Path -ArgumentList ([string]::Join(' ', $parts)) -Wait -PassThru -NoNewWindow
        if ($proc.ExitCode -ne 0) { Write-Host ('  ' + $svgName + ' -> 渲染器退出码 ' + $proc.ExitCode); $script:failed++ }
    } else {
        $parts = @(
            ('"' + $svgPath + '"'), '--export-type=png',
            ('--export-filename="' + $outPath + '"'),
            ('--export-width=' + $size), ('--export-height=' + $size),
            '--export-background-opacity=0'
        )
        $proc = Start-Process -FilePath $engine.Path -ArgumentList ([string]::Join(' ', $parts)) -Wait -PassThru -NoNewWindow
        if ($proc.ExitCode -ne 0) { Write-Host ('  ' + $svgName + ' -> inkscape 退出码 ' + $proc.ExitCode); $script:failed++ }
    }

    if (-not (Test-Path -LiteralPath $outPath -PathType Leaf)) {
        Write-Host ('  ' + $svgName + ' -> ' + $outPath + ' 渲染失败：没有生成文件'); $script:failed++; return
    }
    $head = [System.IO.File]::ReadAllBytes($outPath)
    if ($head.Length -lt 24) { Write-Host ('  ' + $outPath + ' 渲染失败：文件太小'); $script:failed++; return }
    $gotW = [int]$head[16] * 16777216 + [int]$head[17] * 65536 + [int]$head[18] * 256 + [int]$head[19]
    $gotH = [int]$head[20] * 16777216 + [int]$head[21] * 65536 + [int]$head[22] * 256 + [int]$head[23]
    $mark = ''
    if ($gotW -ne $size -or $gotH -ne $size) { $mark = '  <-- 实际像素尺寸与目标不符'; $script:failed++ }
    Write-Host ('  {0,-34} {1,7} 字节  {2}x{3}{4}' -f (Split-Path -Leaf $outPath), $head.Length, $gotW, $gotH, $mark)
}

# ---------- 2. 各密度 + 三种裁切 ----------
$dpis = @(
    [pscustomobject]@{ Name = 'mdpi';    Size = 48 },
    [pscustomobject]@{ Name = 'hdpi';    Size = 72 },
    [pscustomobject]@{ Name = 'xhdpi';   Size = 96 },
    [pscustomobject]@{ Name = 'xxhdpi';  Size = 144 },
    [pscustomobject]@{ Name = 'xxxhdpi'; Size = 192 }
)

Write-Host ''
Write-Host '== 各密度 PNG（方形 / 圆形 / 圆角方形） =='
foreach ($d in $dpis) {
    $s = $d.Size
    Render 'logo-full.svg'        (Join-Path $pngDir ('icon-{0}-square.png'    -f $s))    $s $false
    Render 'crop-circle.svg'      (Join-Path $pngDir ('icon-{0}-circle.png'    -f $s))    $s $true
    Render 'crop-roundrect.svg'   (Join-Path $pngDir ('icon-{0}-roundrect.png' -f $s))    $s $true

    $mip = Join-Path $androidDir ('mipmap-' + $d.Name)
    if (-not (Test-Path -LiteralPath $mip)) { New-Item -ItemType Directory -Path $mip -Force | Out-Null }
    Copy-Item -LiteralPath (Join-Path $pngDir ('icon-{0}-square.png'    -f $s)) -Destination (Join-Path $mip 'ic_launcher.png')          -Force
    Copy-Item -LiteralPath (Join-Path $pngDir ('icon-{0}-circle.png'    -f $s)) -Destination (Join-Path $mip 'ic_launcher_round.png')    -Force
    Copy-Item -LiteralPath (Join-Path $pngDir ('icon-{0}-roundrect.png' -f $s)) -Destination (Join-Path $mip 'ic_launcher_roundrect.png') -Force
}

# ---------- 3. Play / Splash / 通知 / Web / PWA ----------
Write-Host ''
Write-Host '== Play Store、启动页、通知栏、Web、PWA =='
Render 'logo-full.svg'          (Join-Path $pngDir 'play-store-512.png')        512 $false
Render 'logo-full-reference.svg' (Join-Path $pngDir 'play-store-512-reference.png') 512 $false
Render 'logo-foreground.svg'    (Join-Path $pngDir 'foreground-safe-512.png')    512 $true
Render 'logo-foreground-bold.svg' (Join-Path $pngDir 'foreground-bold-512.png')  512 $true
Render 'logo-foreground.svg'    (Join-Path $pngDir 'splash-288.png')            288 $true
Render 'logo-foreground.svg'    (Join-Path $pngDir 'splash-512.png')            512 $true
Render 'logo-mono.svg'          (Join-Path $pngDir 'splash-288-light.png')      288 $true
Render 'notify-h.svg'           (Join-Path $pngDir 'notify-24.png')              24 $true
Render 'notify-h.svg'           (Join-Path $pngDir 'notify-48.png')              48 $true
Render 'notify-h.svg'           (Join-Path $pngDir 'notify-96.png')              96 $true
Render 'logo-maskable.svg'      (Join-Path $pngDir 'apple-touch-icon-180.png')  180 $false
Render 'logo-maskable.svg'      (Join-Path $pngDir 'pwa-icon-192.png')          192 $false
Render 'logo-maskable.svg'      (Join-Path $pngDir 'pwa-icon-512.png')          512 $false
Render 'logo-full.svg'          (Join-Path $pngDir 'favicon-16.png')             16 $false
Render 'logo-full.svg'          (Join-Path $pngDir 'favicon-32.png')             32 $false
Render 'logo-full.svg'          (Join-Path $pngDir 'favicon-48.png')             48 $false
Render 'logo-mono.svg'          (Join-Path $pngDir 'logo-mono-512.png')         512 $true
Render 'logo-mono-white.svg'    (Join-Path $pngDir 'logo-mono-white-512.png')   512 $true

# ---------- 4. 交给 Pillow：favicon.ico + 预览图 + 核对 ----------
Write-Host ''
Write-Host '== post.py（favicon.ico / 预览图 / 核对） =='
$py = 'C:\Users\xxxgb\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe'
if (-not (Test-Path -LiteralPath $py)) { $py = 'python' }
& $py (Join-Path $gen 'post.py')
if ($LASTEXITCODE -ne 0) { $script:failed++ }

Write-Host ''
if ($script:failed -gt 0) { Write-Host ('有 ' + $script:failed + ' 项没成功。'); exit 1 }
Write-Host '图标资源包全部导出完成。'
exit 0

#Requires -Version 5.1
<#
  render.ps1 -- 用本机已经装好的东西，把 design 目录下的 3 个 SVG 导成 PNG。

  用法：
    powershell -ExecutionPolicy Bypass -File "D:\DeepSeek Works\haut-assistant\design\render.ps1"

  渲染器探测顺序（谁在就用谁，后面的不试）：
    1. C:\Program Files\Google\Chrome\Application\chrome.exe          headless 截图
    2. C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe   headless 截图
    3. C:\Program Files\Microsoft\Edge\Application\msedge.exe         headless 截图
    4. C:\Program Files\Inkscape\bin\inkscape.exe                     inkscape 导出

  一个都找不到时，打印「本机没有可用的 SVG 渲染器」并以退出码 1 结束，不会假装成功。

  输出尺寸：
    icon-mark.svg -> out\icon-mark.png  1024 x 1024
    icon-mono.svg -> out\icon-mono.png   432 x 432   （透明背景）
    promo.svg     -> out\promo.png      1600 x 900

  一个坑（已经处理）：Chrome/Edge 打开独立 SVG 文件时，是按 SVG 自己的固有宽高排版、
  不会自动缩放到视口 —— 视口给小了只会被裁掉一角。所以脚本把 --window-size 设成
  SVG 的固有尺寸，把缩放交给 --force-device-scale-factor，
  最终位图尺寸 = 固有尺寸 x 缩放 = 目标尺寸（icon-mono 就是 1024 视口 x 0.421875 = 432）。
#>

$ErrorActionPreference = 'Stop'

# 让中文在 PS 5.1 的控制台里也是中文（失败也无所谓，不影响导出）
try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch { }

$design = $PSScriptRoot
if ([string]::IsNullOrEmpty($design)) {
    $design = Split-Path -Parent $MyInvocation.MyCommand.Definition
}

$outDir = Join-Path $design 'out'
if (-not (Test-Path -LiteralPath $outDir)) {
    New-Item -ItemType Directory -Path $outDir -Force | Out-Null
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
    Write-Host '已逐个探测下面这些路径，一个都不存在：'
    foreach ($c in $candidates) { Write-Host ('  [' + $c.Name + '] ' + $c.Path) }
    exit 1
}

Write-Host ('渲染器：' + $engine.Name + '  ' + $engine.Path)
Write-Host ('输出目录：' + $outDir)
Write-Host ''

# ---------- 2. 要导的三个文件 ----------
$jobs = @(
    [pscustomobject]@{ Svg = 'icon-mark.svg'; Png = 'icon-mark.png'; W = 1024; H = 1024; Alpha = $false },
    [pscustomobject]@{ Svg = 'icon-mono.svg'; Png = 'icon-mono.png'; W = 432;  H = 432;  Alpha = $true  },
    [pscustomobject]@{ Svg = 'promo.svg';     Png = 'promo.png';     W = 1600; H = 900;  Alpha = $false }
)

# Chromium 的临时用户目录：避免和已经开着的 Chrome 抢 profile
$profileDir = Join-Path $env:TEMP 'haut-svg-render-profile'
if (-not (Test-Path -LiteralPath $profileDir)) {
    New-Item -ItemType Directory -Path $profileDir -Force | Out-Null
}

$failed = 0

foreach ($job in $jobs) {

    $svgPath = Join-Path $design $job.Svg
    $pngPath = Join-Path $outDir $job.Png

    if (-not (Test-Path -LiteralPath $svgPath -PathType Leaf)) {
        Write-Host ($job.Svg + ' -> 源文件不存在，跳过')
        $failed = $failed + 1
        continue
    }
    if (Test-Path -LiteralPath $pngPath) { Remove-Item -LiteralPath $pngPath -Force }

    # 源文件转成 file:/// 地址，空格会被转义成 %20，正好躲开命令行引号问题
    $fileUri = ([System.Uri](Get-Item -LiteralPath $svgPath).FullName).AbsoluteUri

    # Chromium 打开独立 SVG 文件时是按 SVG 自己的固有宽高排版、不会自动缩放到视口。
    # 所以：视口一律给「SVG 的固有尺寸」（给小了会被裁掉），把缩放交给 --force-device-scale-factor，
    # 出来的位图就是 固有尺寸 x 缩放 = 目标尺寸。
    $svgText = [System.IO.File]::ReadAllText($svgPath, [System.Text.Encoding]::UTF8)
    $rootTag = [regex]::Match($svgText, '<svg\b[^>]*>').Value
    $mw = [regex]::Match($rootTag, 'width="(\d+)"')
    $mh = [regex]::Match($rootTag, 'height="(\d+)"')
    if ($mw.Success -and $mh.Success) {
        $srcW = [int]$mw.Groups[1].Value
        $srcH = [int]$mh.Groups[1].Value
    } else {
        $srcW = $job.W
        $srcH = $job.H
    }
    $scale = [double]$job.W / [double]$srcW
    $scaleText = $scale.ToString([System.Globalization.CultureInfo]::InvariantCulture)

    if ($engine.Kind -eq 'chromium') {

        $parts = @(
            '--headless=new',
            '--disable-gpu',
            '--hide-scrollbars',
            '--no-first-run',
            '--no-default-browser-check',
            ('--force-device-scale-factor=' + $scaleText),
            '--virtual-time-budget=4000',
            ('--user-data-dir="' + $profileDir + '"'),
            ('--window-size=' + $srcW + ',' + $srcH)
        )
        if ($job.Alpha) { $parts += '--default-background-color=00000000' }
        $parts += ('--screenshot="' + $pngPath + '"')
        $parts += ('"' + $fileUri + '"')

        $argText = [string]::Join(' ', $parts)
        $proc = Start-Process -FilePath $engine.Path -ArgumentList $argText -Wait -PassThru -NoNewWindow

        if ($proc.ExitCode -ne 0) {
            Write-Host ($job.Svg + ' -> 渲染器退出码 ' + $proc.ExitCode)
        }

    } else {

        $parts = @(
            ('"' + $svgPath + '"'),
            '--export-type=png',
            ('--export-filename="' + $pngPath + '"'),
            ('--export-width=' + $job.W),
            ('--export-height=' + $job.H),
            '--export-background-opacity=0'
        )

        $argText = [string]::Join(' ', $parts)
        $proc = Start-Process -FilePath $engine.Path -ArgumentList $argText -Wait -PassThru -NoNewWindow

        if ($proc.ExitCode -ne 0) {
            Write-Host ($job.Svg + ' -> 渲染器退出码 ' + $proc.ExitCode)
        }
    }

    if (Test-Path -LiteralPath $pngPath -PathType Leaf) {
        $bytes = (Get-Item -LiteralPath $pngPath).Length
        if ($bytes -le 0) {
            Write-Host ($job.Svg + ' -> ' + $job.Png + '  渲染失败：文件是 0 字节')
            $failed = $failed + 1
        } else {
            # 顺手读一下 PNG 文件头（IHDR），核对真实像素尺寸
            $head = [System.IO.File]::ReadAllBytes($pngPath)
            $gotW = 0
            $gotH = 0
            if ($head.Length -ge 24) {
                $gotW = [int]$head[16] * 16777216 + [int]$head[17] * 65536 + [int]$head[18] * 256 + [int]$head[19]
                $gotH = [int]$head[20] * 16777216 + [int]$head[21] * 65536 + [int]$head[22] * 256 + [int]$head[23]
            }
            $mark = ''
            if ($gotW -ne $job.W -or $gotH -ne $job.H) {
                $mark = '  <-- 注意：实际像素尺寸与目标不符'
                $failed = $failed + 1
            }
            Write-Host ($job.Svg + ' -> ' + $job.Png + '  ' + $bytes + ' 字节  ' + $gotW + 'x' + $gotH + $mark)
        }
    } else {
        Write-Host ($job.Svg + ' -> ' + $job.Png + '  渲染失败：没有生成文件')
        $failed = $failed + 1
    }
}

Write-Host ''
if ($failed -gt 0) {
    Write-Host ('有 ' + $failed + ' 个文件没有导出成功。')
    exit 1
}
Write-Host '三个 PNG 全部导出完成。'
exit 0

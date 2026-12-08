# -*- coding: utf-8 -*-
"""
河工大小助手 · 图标资源包 —— 源文件生成器（SVG + Android VectorDrawable）

这一个脚本是**全部几何尺寸的唯一真相源**：SVG 源文件、VectorDrawable、以及 render.ps1 要栅格化的
那些文件，坐标全部从这里出来；改一个数字（比如 H 的竖条宽度）三个地方一起变，
不会出现「SVG 和安卓矢量图长得不一样」。

设计坐标系 512 x 512（与需求里那份参考 SVG 同一套数字）。

两种构图（需求同时给了「参考代码」和「正文描述」，两者对星星/弧线并不一致，所以两种都出）：
  reference  完全按需求给的参考代码：五角星在右上、弧线从 (140,344) 经 (256,412) 到 (372,320)
  clean      按需求正文：H 居中原位、右上角一颗**四角星**（离 H 有一段空隙）、弧线落在 H 下方当轨道
  → 工程里默认用 clean（正文口径 + 不压住 H），reference 作为对照一并保留。

自适应图标的缩放有两套（需求要 60%~66%，Android 官方要「关键内容落在 66dp 安全圆内」，两者冲突）：
  safe  把前景包围盒内接进 66dp 安全圆 —— 圆形/圆角遮罩下不会被切，默认用这套
  bold  包围盒最长边 = 画布 64%（需求正文口径）—— 圆形遮罩会削掉 H 的外角，作为备选一并给出

用法：
  python make_sources.py            # 写文件（覆盖）
  python make_sources.py --check    # 只打印会写哪些文件，不落盘
"""

import argparse
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)

# ---------------------------------------------------------------- 设计尺寸
CANVAS = 512.0

BG_FROM = "#1e40af"
BG_TO = "#3b82f6"
BG_FROM_ARGB = "#FF1E40AF"
BG_TO_ARGB = "#FF3B82F6"
FG = "#ffffff"
MONO_ON_LIGHT = "#1e40af"
ARC_OPACITY = 0.72

# H 形：两竖一横（呼应「工」字）。H 水平方向在这套坐标里本来就是居中的：
# (186 + 326) / 2 = 256 = 画布中心。
H_LEFT = (186.0, 156.0, 34.0, 200.0)     # x, y, w, h
H_RIGHT = (292.0, 156.0, 34.0, 200.0)
H_BAR = (220.0, 238.0, 72.0, 36.0)

# 参考代码里那颗星（10 个顶点 = 五角星）
STAR_REF_POINTS = [
    (340, 140), (348, 164), (372, 168), (354, 186), (358, 210),
    (340, 196), (322, 210), (326, 186), (308, 168), (332, 164),
]
# 正文口径的四角星：右上角，与 H 留 26 的空隙（H 右沿 326，星最左 352）
STAR_CX, STAR_CY = 382.0, 128.0
STAR_OUTER_R = 30.0
STAR_INNER_R = 10.5

# 弧线：参考代码那条 / clean 那条（落在 H 下方 44，不压住笔划）
ARC_REF = dict(x1=140.0, y1=344.0, cx=256.0, cy=412.0, x2=372.0, y2=320.0, width=14.0)
ARC_CLEAN = dict(x1=140.0, y1=400.0, cx=256.0, cy=468.0, x2=372.0, y2=376.0, width=14.0)

# 缩放口径
SAFE_CIRCLE_RATIO = 66.0 / 108.0     # Android：关键内容落在 66dp 安全圆内
SAFE_FIT = 0.98                      # safe 版再留 2% 余量，保证抗锯齿的边也不超出安全圆
BOLD_FILL = 0.64                     # 需求正文：前景占画布中心 60%~66%

ADAPTIVE_SIZE = 108.0
NOTIFY_SIZE = 24.0
NOTIFY_PAD = 1.5


def num(v):
    f = float(v)
    if abs(f - round(f)) < 1e-9:
        return str(int(round(f)))
    return ("%.3f" % f).rstrip("0").rstrip(".")


def star_fourpoint(cx, cy, outer, inner):
    out = []
    for i in range(8):
        ang = -90.0 + i * 45.0
        r = outer if i % 2 == 0 else inner
        rad = ang * math.pi / 180.0
        out.append((round(cx + r * math.cos(rad), 3), round(cy + r * math.sin(rad), 3)))
    return out


def star_points(clean):
    return star_fourpoint(STAR_CX, STAR_CY, STAR_OUTER_R, STAR_INNER_R) if clean else STAR_REF_POINTS


def arc_geom(clean):
    return ARC_CLEAN if clean else ARC_REF


def fg_bbox(clean):
    xs, ys = [], []
    for (x, y, w, h) in (H_LEFT, H_RIGHT, H_BAR):
        xs += [x, x + w]
        ys += [y, y + h]
    for (px, py) in star_points(clean):
        xs.append(px)
        ys.append(py)
    return min(xs), min(ys), max(xs), max(ys)


def fg_transform(clean, mode="safe", canvas=CANVAS):
    """返回 (scale, dx, dy)：p' = scale * p + (dx, dy)。"""
    x0, y0, x1, y1 = fg_bbox(clean)
    bw, bh = x1 - x0, y1 - y0
    if mode == "safe":
        scale = (SAFE_CIRCLE_RATIO * SAFE_FIT * canvas) / math.hypot(bw, bh)
    elif mode == "bold":
        scale = BOLD_FILL * canvas / max(bw, bh)
    elif mode == "full":
        return 1.0, 0.0, 0.0
    else:
        raise ValueError(mode)
    bcx, bcy = (x0 + x1) / 2.0, (y0 + y1) / 2.0
    return scale, canvas / 2.0 - scale * bcx, canvas / 2.0 - scale * bcy


# ---------------------------------------------------------------- SVG 片段
def svg_head(w, h, view):
    return ('<svg xmlns="http://www.w3.org/2000/svg" width="{}" height="{}" '
            'viewBox="{} {} {} {}" role="img">\n').format(
        num(w), num(h), num(view[0]), num(view[1]), num(view[2]), num(view[3]))


def gradient_defs():
    return ('  <defs>\n'
            '    <!-- 135 度线性渐变：左上 {} -> 右下 {} -->\n'
            '    <linearGradient id="bg" x1="0%" y1="0%" x2="100%" y2="100%">\n'
            '      <stop offset="0%" stop-color="{}"/>\n'
            '      <stop offset="100%" stop-color="{}"/>\n'
            '    </linearGradient>\n'
            '  </defs>\n').format(BG_FROM, BG_TO, BG_FROM, BG_TO)


def bg_rect(indent="  "):
    return '{}<rect x="0" y="0" width="{}" height="{}" fill="url(#bg)"/>\n'.format(
        indent, num(CANVAS), num(CANVAS))


def h_group(fill=FG, indent="    "):
    return "".join(
        '{}<rect x="{}" y="{}" width="{}" height="{}" fill="{}"/>\n'.format(
            indent, num(x), num(y), num(w), num(h), fill)
        for (x, y, w, h) in (H_LEFT, H_RIGHT, H_BAR))


def star_svg(clean, fill=FG, indent="    "):
    pts = star_points(clean)
    flat = " ".join("{},{}".format(num(px), num(py)) for (px, py) in pts)
    return '{}<polygon points="{}" fill="{}"/>\n'.format(indent, flat, fill)


def fg_group_svg(clean, fill=FG, indent="  ", transform=None):
    tr = ' transform="{}"'.format(transform) if transform else ""
    return ('{i}<g id="fg"{tr}>\n{h}{s}{i}</g>\n').format(
        i=indent, tr=tr, h=h_group(fill=fill, indent=indent + "  "),
        s=star_svg(clean, fill=fill, indent=indent + "  "))


def arc_svg(clean, indent="    ", opacity=ARC_OPACITY, stroke=FG):
    a = arc_geom(clean)
    return ('{}<path d="M{} {} Q{} {} {} {}" stroke="{}" stroke-width="{}" '
            'fill="none" stroke-linecap="round" opacity="{}"/>\n').format(
        indent, num(a["x1"]), num(a["y1"]), num(a["cx"]), num(a["cy"]),
        num(a["x2"]), num(a["y2"]), stroke, num(a["width"]), num(opacity))


def rect_path(x, y, w, h):
    return "M{},{} h{} v{} h-{} z".format(num(x), num(y), num(w), num(h), num(w))


def poly_path(points):
    d = "M{},{}".format(num(points[0][0]), num(points[0][1]))
    for (px, py) in points[1:]:
        d += " L{},{}".format(num(px), num(py))
    return d + " z"


def transform_attr(scale, dx, dy):
    return "translate({},{}) scale({})".format(num(dx), num(dy), num(scale))


# ---------------------------------------------------------------- 各个 SVG 文件
def file_background():
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!-- 河工大小助手 · 图标背景层：一整块 135 度蓝色渐变（{} -> {}）。\n'
        '     做 Android 自适应图标的 background 层时用它；不裁圆角，裁切交给系统。 -->\n'
        .format(BG_FROM, BG_TO)
        + svg_head(CANVAS, CANVAS, (0, 0, CANVAS, CANVAS))
        + gradient_defs()
        + '  <rect x="0" y="0" width="{}" height="{}" fill="url(#bg)"/>\n'.format(num(CANVAS), num(CANVAS))
        + '</svg>\n')


def file_foreground(mode="safe", clean=True):
    scale, dx, dy = fg_transform(clean, mode)
    x0, y0, x1, y1 = fg_bbox(clean)
    if mode == "safe":
        why = ('包围盒 {:.0f}x{:.0f} 内接进 66dp 安全圆（Android 官方口径，圆形遮罩不会切到角）'
               .format(x1 - x0, y1 - y0))
    else:
        why = '包围盒最长边 = 画布 {:.0f}%（需求正文口径，圆形遮罩会削掉 H 的外角）'.format(BOLD_FILL * 100)
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!-- 河工大小助手 · 图标前景层：透明背景上只有 H 形与星星，无渐变、无弧线。\n'
        '     缩放口径：{}\n'
        '     transform="{}"\n'
        '     工程里对应 app/src/main/res/drawable/ic_launcher_foreground.xml。 -->\n'
        .format(why, transform_attr(scale, dx, dy))
        + svg_head(CANVAS, CANVAS, (0, 0, CANVAS, CANVAS))
        + '  <g transform="{}">\n'.format(transform_attr(scale, dx, dy))
        + h_group(indent="    ")
        + star_svg(clean, indent="    ")
        + '  </g>\n'
        + '</svg>\n')


def file_full(clean):
    note = ('按需求正文：右上角四角星（与 H 留空隙）、弧线落在 H 下方当轨道' if clean
            else '按需求给的参考代码原样：五角星与 H 右沿相接、弧线穿过 H 下部')
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!-- 河工大小助手 · 合成图标（背景渐变 + H 形 + 星星 + 底部弧线）。\n'
        '     本图{}。\n'
        '     用途：Play Store 512、Web favicon、apple-touch-icon、PWA 图标、预览图。\n'
        '     除蓝色渐变与白色之外没有第三种颜色，也没有描边、阴影与立体效果。 -->\n'
        .format(note)
        + svg_head(CANVAS, CANVAS, (0, 0, CANVAS, CANVAS))
        + gradient_defs()
        + bg_rect()
        + fg_group_svg(clean, indent="  ")
        + arc_svg(clean, indent="  ")
        + '</svg>\n')


def file_maskable(clean=True, art_scale=0.90):
    """给 PWA「any maskable」与 apple-touch 用：整块渐变铺满 + 内容再缩一点，
       保证任何形状的遮罩（最坏是圆形，只保证中间 80%）都切不到东西。"""
    scale, dx, dy = fg_transform(clean, "safe")
    # 再绕画布中心缩 art_scale：p'' = art_scale * p' + (1 - art_scale) * center
    cx = CANVAS / 2.0
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!-- 河工大小助手 · maskable 图标（PWA「any maskable」/ apple-touch 用）。\n'
        '     整块渐变铺满画布，内容按安全圆缩放后再绕中心缩 {}%，任何遮罩形状都切不到。 -->\n'
        .format(num(art_scale * 100))
        + svg_head(CANVAS, CANVAS, (0, 0, CANVAS, CANVAS))
        + gradient_defs()
        + bg_rect()
        + '  <g transform="translate({cx},{cy}) scale({k}) translate({nx},{ny})">\n'.format(
            cx=num(cx), cy=num(cx), k=num(art_scale), nx=num(-cx), ny=num(-cx))
        + '    <g transform="{}">\n'.format(transform_attr(scale, dx, dy))
        + h_group(indent="      ")
        + star_svg(clean, indent="      ")
        + '    </g>\n'
        + '  </g>\n'
        + '</svg>\n')


def file_mono(fill, clean=True):
    """单色版（只有 H 形与星星，透明背景，无渐变）。
       缩放口径与前景层一致（内接 66dp 安全圆）——启动页图标的可见圆正好是这个圆，
       所以单色版不能放大，否则会被系统的启动图标圆形裁掉。
       白底用 deep 蓝那一版（logo-mono*），蓝底用纯白那一版（logo-mono-white*）。"""
    scale, dx, dy = fg_transform(clean, "safe")
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!-- 河工大小助手 · 单色版（只有 H 形与星星，透明背景，无渐变），填充 {}。\n'
        '     包围盒内接 66dp 安全圆，scale={:.3f}。 -->\n'.format(fill, scale)
        + svg_head(CANVAS, CANVAS, (0, 0, CANVAS, CANVAS))
        + fg_group_svg(clean, fill=fill, indent="  ", transform=transform_attr(scale, dx, dy))
        + '</svg>\n')


def manifest_webmanifest():
    """给将来的官网 / PWA 用：需求正文点名要的 purpose: "any maskable" 落在这里。
       图标就是 png/icon-192.png 与 png/icon-512.png（与 pwa-icon-*.png 同字节）。"""
    return (
        '{\n'
        '  "name": "河工大小助手",\n'
        '  "short_name": "工大小助手",\n'
        '  "lang": "zh-CN",\n'
        '  "start_url": "/",\n'
        '  "display": "standalone",\n'
        '  "background_color": "#1e40af",\n'
        '  "theme_color": "#1e40af",\n'
        '  "icons": [\n'
        '    { "src": "/icon-192.png", "sizes": "192x192", "type": "image/png", "purpose": "any maskable" },\n'
        '    { "src": "/icon-512.png", "sizes": "512x512", "type": "image/png", "purpose": "any maskable" }\n'
        '  ]\n'
        '}\n')


def notify_geometry():
    """24 x 24 通知栏图标：H 缩到左边，右上角一颗小四角星。"""
    s = NOTIFY_SIZE
    pad = NOTIFY_PAD
    inner = s - pad * 2.0
    k = (inner * 0.62) / 140.0
    bar_w = 34.0 * k
    bar_h = 200.0 * k
    x0 = pad
    y0 = s / 2.0 - bar_h / 2.0
    left = (x0, y0, bar_w, bar_h)
    right = (x0 + (140.0 - 34.0) * k, y0, bar_w, bar_h)
    bar = (x0 + bar_w, y0 + bar_h / 2.0 - 36.0 * k / 2.0, 72.0 * k, 36.0 * k)
    star = star_fourpoint(pad + inner * 0.86, pad + inner * 0.20, inner * 0.15, inner * 0.15 * 0.35)
    return [left, right, bar], star


def file_notify():
    rects, star = notify_geometry()
    s = NOTIFY_SIZE
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!-- 河工大小助手 · 通知栏小图标（24 x 24，单色白，透明背景，无渐变）。\n'
        '     通知栏图标由系统着色，所以这里只给形状；工程里对应 drawable/ic_notify_h.xml。 -->\n'
        + svg_head(s, s, (0, 0, s, s))
        + "".join('  <rect x="{}" y="{}" width="{}" height="{}" fill="#ffffff"/>\n'.format(
            num(px), num(py), num(pw), num(ph)) for (px, py, pw, ph) in rects)
        + '  <polygon points="{}" fill="#ffffff"/>\n'.format(
            " ".join("{},{}".format(num(px), num(py)) for (px, py) in star))
        + '</svg>\n')


def file_crop(kind, clean=True):
    if kind == "circle":
        shape = '      <circle cx="{}" cy="{}" r="{}"/>'.format(
            num(CANVAS / 2), num(CANVAS / 2), num(CANVAS / 2))
        label = "圆形"
    else:
        r = CANVAS * 0.2246
        shape = ('      <rect x="0" y="0" width="{}" height="{}" rx="{}" ry="{}"/>'
                 .format(num(CANVAS), num(CANVAS), num(r), num(r)))
        label = "圆角方形"
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!-- 河工大小助手 · {}裁切（导出各尺寸 PNG 用）。 -->\n'.format(label)
        + svg_head(CANVAS, CANVAS, (0, 0, CANVAS, CANVAS))
        + '  <defs>\n'
        + '    <linearGradient id="bg" x1="0%" y1="0%" x2="100%" y2="100%">\n'
        + '      <stop offset="0%" stop-color="{}"/>\n'.format(BG_FROM)
        + '      <stop offset="100%" stop-color="{}"/>\n'.format(BG_TO)
        + '    </linearGradient>\n'
        + '    <clipPath id="crop">\n' + shape + '\n    </clipPath>\n'
        + '  </defs>\n'
        + '  <g clip-path="url(#crop)">\n'
        + bg_rect(indent="    ")
        + fg_group_svg(clean, indent="    ")
        + arc_svg(clean, indent="    ")
        + '  </g>\n'
        + '</svg>\n')


# ---------------------------------------------------------------- VectorDrawable
def vd_header(size_dp, view):
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="{w}dp"\n'
            '    android:height="{w}dp"\n'
            '    android:viewportWidth="{v}"\n'
            '    android:viewportHeight="{v}">\n').format(w=num(size_dp), v=num(view))


def vd_fg_paths(clean, scale, dx, dy, indent="        "):
    view = ADAPTIVE_SIZE
    k = view / CANVAS
    out = ['    <group android:scaleX="{s}" android:scaleY="{s}"\n'
           '        android:translateX="{tx}" android:translateY="{ty}">\n'.format(
               s=num(scale * k), tx=num(dx * k), ty=num(dy * k))]
    for (x, y, w, h) in (H_LEFT, H_RIGHT, H_BAR):
        out.append('{}<path android:fillColor="#FFFFFFFF" android:pathData="{}"/>\n'.format(
            indent, rect_path(x, y, w, h)))
    out.append('{}<path android:fillColor="#FFFFFFFF" android:pathData="{}"/>\n'.format(
        indent, poly_path(star_points(clean))))
    out.append('    </group>\n')
    return "".join(out)


def vd_foreground(mode="safe", clean=True):
    scale, dx, dy = fg_transform(clean, mode)
    why = ('包围盒内接进 66dp 安全圆（圆形遮罩不会切到角）' if mode == "safe"
           else '包围盒最长边 = 画布 {:.0f}%（需求正文口径）'.format(BOLD_FILL * 100))
    return (vd_header(ADAPTIVE_SIZE, ADAPTIVE_SIZE)
            + '    <!-- 前景层：只有 H 形与星星，透明背景。{}。 -->\n'.format(why)
            + vd_fg_paths(clean, scale, dx, dy)
            + '</vector>\n')


def vd_background():
    view = ADAPTIVE_SIZE
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    xmlns:aapt="http://schemas.android.com/aapt"\n'
        '    android:width="{w}dp"\n'
        '    android:height="{w}dp"\n'
        '    android:viewportWidth="{w}"\n'
        '    android:viewportHeight="{w}">\n'
        '    <!-- 背景层：135 度线性渐变 {a} -> {b}，铺满整块画布（不裁圆角，裁切交给系统）。 -->\n'
        '    <path android:pathData="M0,0 h{w} v{w} h-{w} z">\n'
        '        <aapt:attr name="android:fillColor">\n'
        '            <gradient\n'
        '                android:type="linear"\n'
        '                android:startX="0" android:startY="0"\n'
        '                android:endX="{w}" android:endY="{w}"\n'
        '                android:startColor="{a}"\n'
        '                android:endColor="{b}" />\n'
        '        </aapt:attr>\n'
        '    </path>\n'
        '</vector>\n'
    ).format(w=num(view), a=BG_FROM_ARGB, b=BG_TO_ARGB)


def vd_monochrome(clean=True):
    scale, dx, dy = fg_transform(clean, "safe")
    return (vd_header(ADAPTIVE_SIZE, ADAPTIVE_SIZE)
            + '    <!-- 单色层（Android 13+ 主题图标）：系统整体着色，所以这里只给形状。 -->\n'
            + vd_fg_paths(clean, scale, dx, dy)
            + '</vector>\n')


def vd_notify():
    rects, star = notify_geometry()
    s = NOTIFY_SIZE
    out = [vd_header(s, s)]
    out.append('    <!-- 通知栏小图标：单色白 H 形 + 四角星，透明背景，无渐变。 -->\n')
    for (x, y, w, h) in rects:
        out.append('    <path android:fillColor="#FFFFFFFF" android:pathData="{}"/>\n'.format(
            rect_path(x, y, w, h)))
    out.append('    <path android:fillColor="#FFFFFFFF" android:pathData="{}"/>\n'.format(
        poly_path(star)))
    out.append('</vector>\n')
    return "".join(out)


def adaptive_icon_xml():
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- 河工大小助手 · 自适应图标（Android 8.0+ 全部走这一张）。\n'
            '     背景层是渐变矢量图，前景层只有 H 形与星星，单色层给 Android 13+ 主题图标。 -->\n'
            '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
            '    <background android:drawable="@drawable/ic_launcher_background" />\n'
            '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
            '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
            '</adaptive-icon>\n')


FILES = {
    "src/logo-background.svg": file_background,
    "src/logo-foreground.svg": lambda: file_foreground("safe", True),
    "src/logo-foreground-bold.svg": lambda: file_foreground("bold", True),
    "src/logo-foreground-reference.svg": lambda: file_foreground("safe", False),
    "src/logo-full.svg": lambda: file_full(True),
    "src/logo-full-reference.svg": lambda: file_full(False),
    "src/logo-maskable.svg": lambda: file_maskable(True, 0.90),
    "src/logo-mono.svg": lambda: file_mono(MONO_ON_LIGHT, True),
    "src/logo-mono-white.svg": lambda: file_mono(FG, True),
    "src/notify-h.svg": file_notify,
    "src/crop-circle.svg": lambda: file_crop("circle", True),
    "src/crop-roundrect.svg": lambda: file_crop("roundrect", True),
    "web/manifest.webmanifest": manifest_webmanifest,
    "android/drawable/ic_launcher_foreground.xml": lambda: vd_foreground("safe", True),
    "android/drawable/ic_launcher_background.xml": vd_background,
    "android/drawable/ic_launcher_monochrome.xml": lambda: vd_monochrome(True),
    "android/drawable/ic_notify_h.xml": vd_notify,
    "android/mipmap-anydpi-v26/ic_launcher.xml": adaptive_icon_xml,
    "android/mipmap-anydpi-v26/ic_launcher_round.xml": adaptive_icon_xml,
}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true")
    args = ap.parse_args()

    for clean in (True, False):
        x0, y0, x1, y1 = fg_bbox(clean)
        bw, bh = x1 - x0, y1 - y0
        diag = math.hypot(bw, bh)
        s_safe, _, _ = fg_transform(clean, "safe")
        s_bold, _, _ = fg_transform(clean, "bold")
        tag = "clean" if clean else "reference"
        print("[{}] 前景包围盒 {:.0f}x{:.0f}（对角 {:.1f}）".format(tag, bw, bh, diag))
        print("        safe：scale={:.3f} -> {:.0f}% x {:.0f}%（内接 66dp 安全圆）".format(
            s_safe, s_safe * bw / CANVAS * 100, s_safe * bh / CANVAS * 100))
        print("        bold：scale={:.3f} -> {:.0f}% x {:.0f}%（最长边 64%）".format(
            s_bold, s_bold * bw / CANVAS * 100, s_bold * bh / CANVAS * 100))

    for rel, fn in FILES.items():
        text = fn()
        path = os.path.join(ROOT, rel.replace("/", os.sep))
        if args.check:
            print("会写：{}  {} 字节".format(rel, len(text.encode("utf-8"))))
            continue
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
        print("写好：{}  {} 字节".format(rel, len(text.encode("utf-8"))))
    return 0


if __name__ == "__main__":
    sys.exit(main())

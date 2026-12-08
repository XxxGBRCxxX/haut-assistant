# -*- coding: utf-8 -*-
"""
生成两张桌面小组件的「添加小组件」静态预览图（`android:previewImage`）。

为什么必须有这两张图：`android:previewLayout` 是 Android 12 起才认的属性，
Android 11 及以下的选择器、以及小米那类国产桌面**只认 previewImage 这张静态图**。
只写 previewLayout 时，在那些桌面的「添加小组件」列表里会是没图的空条目，严重的整条不列出来。

画出来的东西必须与真实布局一致（改布局就要跟着改这里），文字取 `values/widget_strings.xml`
里 `widget_preview_*` 的样例值，颜色取 `values/widget_colors.xml`：

    res/layout/widget_timetable_small.xml  ->  res/drawable-nodpi/widget_preview_small.png   (2x2)
    res/layout/widget_timetable.xml        ->  res/drawable-nodpi/widget_preview_now.png     (4x2)

用法：

    python design/widget/make_widget_preview.py

像素尺寸按声明的最小格子算：2 格 = 70*2-30 = 110dp、4 格 = 70*4-30 = 250dp，
再乘以 2.16（约 440dpi 的三倍屏密度）。行距按布局里各行的 marginTop 近似取值，
这张图只是选择器里的缩略图，不参与任何运行时渲染。
"""

import os
import sys

from PIL import Image, ImageDraw, ImageFont

# ---- 与资源文件逐一对应的常量（改名要同时改两边）----
BG = (247, 249, 252)          # widget_bg_light              #F7F9FC
ACCENT = (11, 76, 140)        # widget_accent_light          #0B4C8C
PRIMARY = (16, 32, 46)        # widget_text_primary_light    #10202E
SECONDARY = (90, 107, 123)    # widget_text_secondary_light  #5A6B7B

DENSITY = 2.16                # dp -> px
SS = 3                        # 超采样倍数：圆角与文字边缘靠它变干净
LINE = 1.25                   # 行高倍数（Android 的 includeFontPadding=false 大致就是这个量级）

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))          # 工程根（haut-assistant/）
OUT_DIR = os.path.join(ROOT, "app", "src", "main", "res", "drawable-nodpi")

FONT_CANDIDATES = [
    (r"C:\Windows\Fonts\msyh.ttc", r"C:\Windows\Fonts\msyhbd.ttc"),
    (r"C:\Windows\Fonts\simhei.ttf", r"C:\Windows\Fonts\simhei.ttf"),
    ("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",) * 2,
]


def font_paths():
    for pair in FONT_CANDIDATES:
        if all(os.path.exists(p) for p in pair):
            return pair[0], pair[1]
    raise SystemExit("找不到可用的中文字体，请在 FONT_CANDIDATES 里补一条本机路径")


REGULAR, BOLD = font_paths()


def load(size_sp, bold=False):
    """sp -> 实际字号的字体对象（含超采样倍数）。"""
    return ImageFont.truetype(BOLD if bold else REGULAR, int(round(size_sp * DENSITY * SS)))


def row_height(left, right=None):
    size = max([x[1] for x in (left, right) if x is not None])
    return int(size * DENSITY * SS * LINE)


def draw_card(width_dp, height_dp, pad_dp, rows, path):
    """
    画一张卡并落盘。

    rows: [left, right, bottom] 三段
      - left  = (文字, 字号sp, 颜色, 是否加粗)
      - right = 同一行的右侧文字，或 None（布局里 room + time 就是一行两列）
      - bottom= True 表示这一行贴卡片底边（2x2 那张的 title 有 weight=1，会把 remain 顶到底部）
    """
    w = int(width_dp * DENSITY) * SS
    h = int(height_dp * DENSITY) * SS
    pad = int(pad_dp * DENSITY * SS)
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([(0, 0), (w - 1, h - 1)], radius=int(20 * DENSITY * SS), fill=BG)

    flow = [r for r in rows if not r[2]]
    anchored = [r for r in rows if r[2]]

    y = pad
    for left, right, _ in flow:
        rh = row_height(left, right)
        fl = load(left[1], left[3])
        d.text((pad, y), left[0], font=fl, fill=left[2])
        if right is not None:
            fr = load(right[1], right[3])
            tw = d.textlength(right[0], font=fr)
            d.text((w - pad - tw, y), right[0], font=fr, fill=right[2])
        y += rh + int(2 * DENSITY * SS)      # 布局里各行之间是 2dp 的 marginTop

    for left, right, _ in anchored:
        rh = row_height(left, right)
        fl = load(left[1], left[3])
        d.text((pad, h - pad - rh), left[0], font=fl, fill=left[2])
        if right is not None:
            fr = load(right[1], right[3])
            tw = d.textlength(right[0], font=fr)
            d.text((w - pad - tw, h - pad - rh), right[0], font=fr, fill=right[2])

    img = img.resize((w // SS, h // SS), Image.LANCZOS)
    img.save(path)
    print("%s  %dx%d" % (os.path.basename(path), img.width, img.height))


def main():
    if not os.path.isdir(OUT_DIR):
        os.makedirs(OUT_DIR)
    # ---- 2x2：widget_timetable_small.xml（status / title(weight=1) / remain 贴底）----
    draw_card(
        110, 110, 10,
        [
            [("下一节课", 11, ACCENT, False), None, False],
            [("高等数学", 15, PRIMARY, True), None, False],
            [("还有 25 分钟", 11, ACCENT, False), None, True],
        ],
        os.path.join(OUT_DIR, "widget_preview_small.png"),
    )
    # ---- 4x2：widget_timetable.xml（status / title / room+time / remain / next）----
    draw_card(
        250, 110, 12,
        [
            [("下一节课", 11, ACCENT, False), None, False],
            [("高等数学", 16, PRIMARY, True), None, False],
            [("西区 3 号楼 B203", 11, SECONDARY, False), ("上课 08:30", 11, SECONDARY, False), False],
            [("还有 25 分钟", 13, ACCENT, False), None, False],
            [("下一节 大学物理 10:25", 10, SECONDARY, False), None, False],
        ],
        os.path.join(OUT_DIR, "widget_preview_now.png"),
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())

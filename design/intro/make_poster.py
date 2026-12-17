# -*- coding: utf-8 -*-
"""生成「工大小助手」软件介绍图的母版：design/intro/intro-poster.png（1080x1620）。

版式与 App 内那张图（app/src/main/java/com/haut/assistant/export/PromoImage.kt）
**逐个数字对齐**，改版时要两边一起改：

  画布 1080x1620，页边距 M=84
  品牌方块 (84, 96, 252, 264)，圆角 40，135 度渐变 #1E40AF -> #3B82F6
  标题基线 y=184（字号 78），副标题基线 y=238（字号 34），左边起点 x=292
  分隔线 y=348（2px，只有 M 到 W-M 那一段）
  功能格子：3 列 x 4 行，格宽 (1080-168-48)/3 = 288，格高 216，格间距 24，从 y=400 起
    格内：emoji 基线 +66（字号 44）、标题基线 +116（字号 34）、说明基线 +158 与 +190（字号 24）
  页脚分隔线 y=1388，页脚三行从 y=1404 起、每行 +38（字号 26）

段落一律走 fit_lines：先按宽度折行，折不下就缩字号（每次 2px，到下限为止），
缩到下限还放不下就截断并加省略号 —— 与 App 内的 fitLines 同一套规则。

重新生成（PowerShell；本机那套带 Pillow 的 Python）：

    $py = "$env:USERPROFILE\\.dsh\\dsh-runtimes\\dsh-primary-runtime\\dependencies\\python\\python.exe"
    & $py "D:\\DeepSeek Works\\haut-assistant\\design\\intro\\make_poster.py"

不需要任何参数：输出固定写在本脚本旁边，版本号自动从 app/build.gradle 里读。
字体：微软雅黑（C:\\Windows\\Fonts\\msyh.ttc / msyhbd.ttc），emoji 用 Segoe UI Emoji。
"""

import os
import re
import sys
from datetime import date

from PIL import Image, ImageDraw, ImageFont

# --------------------------------------------------------------------- 版式常量

W, H = 1080, 1620
M = 84
TILE_TOP = 96
TILE = 168
TILE_RADIUS = 40
TITLE_LEFT = 292
DIVIDER_Y = 348
GRID_TOP = 400
COLS = 3
CELL_GAP = 24
CELL_H = 216
CELL_RADIUS = 24
CELL_PAD = 24
EMOJI_BASELINE = 66
CELL_TITLE_BASELINE = 116
CELL_DESC_BASELINE = 158
CELL_DESC_LINE_H = 32
FOOTER_DIVIDER_Y = 1388
FOOTER_TOP = 1404
FOOTER_LINE_H = 38
CELL_W = (W - M * 2 - CELL_GAP * (COLS - 1)) // COLS

TITLE_SIZE, TITLE_MIN = 78, 48
SUB_SIZE, SUB_MIN = 34, 22
EMOJI_SIZE = 44
CELL_TITLE_SIZE, CELL_TITLE_MIN = 34, 24
CELL_DESC_SIZE, CELL_DESC_MIN = 24, 18
FOOTER_SIZE, FOOTER_MIN = 26, 18

WHITE = (255, 255, 255)
INK = (15, 23, 42)
SUB_INK = (71, 85, 105)
CELL_BG = (241, 245, 249)
LINE = (226, 232, 240)
BRAND_DEEP = (30, 64, 175)
BRAND_BRIGHT = (59, 130, 246)

TITLE = "工大小助手"
SUBTITLE = "河南工业大学 · 教务辅助工具"
PRIVACY_LINE = "数据只在你自己的手机和学校教务系统之间流动，不经过第三方服务器"
UNOFFICIAL_LINE = "不是学校官方软件，与河南工业大学没有隶属关系"

# 与 PromoImage.features() 一字不差（改这里就得同步改那个 Kotlin 文件）
FEATURES = [
    ("📅", "课表", "从教务拉课表，点「本周」跳到当前周"),
    ("🧩", "桌面小组件", "两张卡片：当前课与下一节，不打开应用也能看"),
    ("⚡", "一键抢课", "后台按时间规则轮询，抢到会通知你"),
    ("📊", "成绩与学分", "按学期筛选，算平均绩点"),
    ("📋", "教务信息", "16 个常用页面，学籍、预警、公告都在"),
    ("📚", "全部课程", "列出这学期选的每一门课"),
    ("📆", "校历", "教务校历事件，课表网格表头有角标"),
    ("📈", "学习统计", "上课时长与各学期绩点折线图"),
    ("⏰", "上课提醒", "课前按你设的分钟数排系统闹钟"),
    ("📤", "导出图片与 PDF", "课表、成绩、教务信息都能导出图片"),
    ("👥", "多账号", "多个账号的课表与登录凭据各自分开"),
    ("📖", "图书馆查书", "馆藏、借阅趋势与电子版二维码"),
    ("🪑", "约座位", "按楼层区域挑座位，研讨间也能约"),
    ("🤖", "预约助手", "按周几或某天到点自动约与续约"),
    ("🔐", "校外也能查", "校外自动走学校 WebVPN，校内直连"),
    ("📡", "局域网传文件", "同一个局域网里两台设备互传，不用数据线"),
]

# --------------------------------------------------------------------- 版面高度按格子数推
# 2026-10-16：功能条目从 11 条加到 15 条（多了图书馆那一整条线），而 H 与 FOOTER_DIVIDER_Y
# 原来是写死的（1620 / 1388）—— 第 5 行会**压在页脚上**（第一版真压上了）。
# 所以这两项改成按行数算：格子区从 GRID_TOP 起、每行 CELL_H + CELL_GAP，行后再留 48 给分隔线，
# 页脚三行各 FOOTER_LINE_H。想加更多功能只管往 FEATURES 里加，版自己会长高。
ROWS = (len(FEATURES) + COLS - 1) // COLS
FOOTER_DIVIDER_Y = GRID_TOP + ROWS * CELL_H + (ROWS - 1) * CELL_GAP + 48
# 页脚**正文**的起点也得跟着分隔线走（原来写死 1404）：只挪分隔线不挪文字的话，
# 文字会留在原位压在最后一行格子上 —— 第一版就是这么错的（截图里看得见）。
FOOTER_TOP = FOOTER_DIVIDER_Y + 16
H = FOOTER_DIVIDER_Y + 3 * FOOTER_LINE_H + 40

# --------------------------------------------------------------------- 字体

FONT_DIR = os.path.join(os.environ.get("WINDIR", r"C:\Windows"), "Fonts")
REGULAR = os.path.join(FONT_DIR, "msyh.ttc")
BOLD = os.path.join(FONT_DIR, "msyhbd.ttc")
EMOJI_FONT = os.path.join(FONT_DIR, "seguiemj.ttf")

_cache = {}


def font(path, size):
    key = (path, size)
    if key not in _cache:
        _cache[key] = ImageFont.truetype(path, size)
    return _cache[key]


# --------------------------------------------------------------------- 折行与缩字号


def wrap_by_measure(text, max_width, measure):
    """按测出来的宽度折行。规则与 PromoImage.wrapByMeasure 完全一致。"""
    if not text:
        return [""]
    out = []
    for hard in text.split("\n"):
        if not hard:
            out.append("")
            continue
        i = 0
        while i < len(hard):
            end = i + 1
            while end < len(hard) and measure(hard[i:end + 1]) <= max_width:
                end += 1
            if end < len(hard):
                window = end - i
                floor = i + (window * 2) // 3
                cut = -1
                for k in range(end - 1, floor - 1, -1):
                    if hard[k] == " ":
                        cut = k
                        break
                if cut > i:
                    end = cut
            out.append(hard[i:end].rstrip())
            i = end
            while i < len(hard) and hard[i] == " ":
                i += 1
    return out or [""]


def fit_lines(text, max_width, start, lo, max_lines, path):
    """先折行，折不下就缩字号（每次 2px），缩到下限还放不下就截断加省略号。"""
    body = text.strip()
    if max_lines <= 0:
        return start, []
    if not body:
        return start, [""]
    size = max(start, lo)
    while True:
        f = font(path, size)
        lines = wrap_by_measure(body, max_width, f.getlength)
        if len(lines) <= max_lines:
            return size, lines
        if size <= lo:
            head = lines[:max_lines - 1]
            tail = lines[max_lines - 1] if len(lines) > max_lines - 1 else ""
            cut = len(tail)
            while cut > 0 and f.getlength(tail[:cut] + "…") > max_width:
                cut -= 1
            head.append(("…" if cut <= 0 else tail[:cut] + "…"))
            return size, head
        size = max(size - 2, lo)


def draw_fitted(draw, text, x, baseline, max_width, start, lo, max_lines, line_h, path, color):
    """画一段会自动缩字号 / 折行 / 截断的字（[baseline] 是第一行的基线）。"""
    size, lines = fit_lines(text, max_width, start, lo, max_lines, path)
    f = font(path, size)
    for i, line in enumerate(lines):
        draw.text((x, baseline + i * line_h), line, font=f, fill=color, anchor="ls")


# --------------------------------------------------------------------- 品牌标记

MARK_GROUP_SCALE = 0.189
MARK_GROUP_DX = -2.385
MARK_GROUP_DY = 11.193
MARK_CENTER_X = 54.126
MARK_CENTER_Y = 54.096
MARK_CONTENT_H = 48.762
MARK_FILL = 0.62

H_BARS = [
    (186, 156, 220, 356),
    (292, 156, 326, 356),
    (220, 238, 292, 274),
]
STAR = [
    (382, 98), (389.425, 120.575), (412, 128), (389.425, 135.425),
    (382, 158), (374.575, 135.425), (352, 128), (374.575, 120.575),
]


def mark_point(x, y):
    """把 ic_launcher_foreground.xml 里的原始坐标映射到画布上（与 Canvas 那套矩阵等价）。"""
    k = TILE * MARK_FILL / MARK_CONTENT_H
    vx = x * MARK_GROUP_SCALE + MARK_GROUP_DX
    vy = y * MARK_GROUP_SCALE + MARK_GROUP_DY
    return (
        M + TILE / 2.0 + k * (vx - MARK_CENTER_X),
        TILE_TOP + TILE / 2.0 + k * (vy - MARK_CENTER_Y),
    )


def gradient_tile():
    """蓝底圆角方块：从左上 #1E40AF 到右下 #3B82F6 的线性渐变。"""
    tile = Image.new("RGB", (TILE, TILE))
    px = tile.load()
    span = float(TILE * TILE * 2)
    for y in range(TILE):
        for x in range(TILE):
            t = ((x + 0.5) * TILE + (y + 0.5) * TILE) / span
            t = 0.0 if t < 0.0 else (1.0 if t > 1.0 else t)
            px[x, y] = tuple(
                int(round(BRAND_DEEP[c] + (BRAND_BRIGHT[c] - BRAND_DEEP[c]) * t)) for c in range(3)
            )
    mask = Image.new("L", (TILE, TILE), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, TILE - 1, TILE - 1], radius=TILE_RADIUS, fill=255
    )
    return tile, mask


# --------------------------------------------------------------------- 版本号


def version_name():
    """从 app/build.gradle 里读 versionName（读不到就写「未知版本」，不硬写一个假的）。"""
    here = os.path.dirname(os.path.abspath(__file__))
    gradle = os.path.normpath(os.path.join(here, "..", "..", "app", "build.gradle"))
    try:
        with open(gradle, "r", encoding="utf-8") as fp:
            text = fp.read()
    except OSError:
        return "未知版本"
    m = re.search(r'versionName\s+[\'"]([^\'"]+)[\'"]', text)
    return m.group(1) if m else "未知版本"


# --------------------------------------------------------------------- 画


def build(path):
    img = Image.new("RGB", (W, H), WHITE)
    draw = ImageDraw.Draw(img)

    # 品牌方块 + 白 H + 右上四角星
    tile, mask = gradient_tile()
    img.paste(tile, (M, TILE_TOP), mask)
    for (l, t, r, b) in H_BARS:
        draw.polygon(
            [mark_point(l, t), mark_point(r, t), mark_point(r, b), mark_point(l, b)], fill=WHITE
        )
    draw.polygon([mark_point(x, y) for (x, y) in STAR], fill=WHITE)

    # 标题与副标题
    draw_fitted(
        draw, TITLE, TITLE_LEFT, TILE_TOP + 88, W - M - TITLE_LEFT,
        TITLE_SIZE, TITLE_MIN, 1, 0, BOLD, INK
    )
    draw_fitted(
        draw, SUBTITLE, TITLE_LEFT, TILE_TOP + 142, W - M - TITLE_LEFT,
        SUB_SIZE, SUB_MIN, 1, 0, REGULAR, SUB_INK
    )

    # 分隔线
    draw.rectangle([M, DIVIDER_Y, W - M, DIVIDER_Y + 2], fill=LINE)

    # 功能格子：每行居中
    emoji_font = font(EMOJI_FONT, EMOJI_SIZE)
    total = len(FEATURES)
    for i, (emoji, name, desc) in enumerate(FEATURES):
        row, col = divmod(i, COLS)
        in_row = min(COLS, total - row * COLS)
        row_w = in_row * CELL_W + (in_row - 1) * CELL_GAP
        left = (W - row_w) / 2.0 + col * (CELL_W + CELL_GAP)
        top = GRID_TOP + row * (CELL_H + CELL_GAP)
        draw.rounded_rectangle(
            [left, top, left + CELL_W, top + CELL_H], radius=CELL_RADIUS, fill=CELL_BG
        )
        try:
            draw.text(
                (left + CELL_PAD, top + EMOJI_BASELINE), emoji,
                font=emoji_font, fill=INK, anchor="ls", embedded_color=True
            )
        except Exception as exc:  # 彩色 emoji 画不出来时不能整张图没了
            print("emoji 没画出来（" + emoji + "）：" + str(exc), file=sys.stderr)
        draw_fitted(
            draw, name, left + CELL_PAD, top + CELL_TITLE_BASELINE,
            CELL_W - CELL_PAD * 2, CELL_TITLE_SIZE, CELL_TITLE_MIN, 1, 0, BOLD, INK
        )
        draw_fitted(
            draw, desc, left + CELL_PAD, top + CELL_DESC_BASELINE,
            CELL_W - CELL_PAD * 2, CELL_DESC_SIZE, CELL_DESC_MIN, 2, CELL_DESC_LINE_H,
            REGULAR, SUB_INK
        )

    # 页脚：三行小字，逐行往下累加
    draw.rectangle([M, FOOTER_DIVIDER_Y, W - M, FOOTER_DIVIDER_Y + 2], fill=LINE)
    version = version_name()
    stamp = date.today().strftime("%Y-%m-%d")
    footer = [PRIVACY_LINE, UNOFFICIAL_LINE, "版本 " + version + " · 生成于 " + stamp]
    y = FOOTER_TOP
    for line in footer:
        size, lines = fit_lines(line, W - M * 2, FOOTER_SIZE, FOOTER_MIN, 2, REGULAR)
        f = font(REGULAR, size)
        for one in lines:
            y += FOOTER_LINE_H
            draw.text((M, y), one, font=f, fill=SUB_INK, anchor="ls")

    img.save(path, "PNG")
    print("已生成 " + path + "  " + str(W) + "x" + str(H))
    print("版本 " + version + "，生成日期 " + stamp)


if __name__ == "__main__":
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "intro-poster.png")
    build(out)

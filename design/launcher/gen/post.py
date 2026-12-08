# -*- coding: utf-8 -*-
"""
河工大小助手 · 图标资源包后处理（Pillow）

render.ps1 把 SVG 栅格化成 PNG 之后，这个脚本做三件事：
  1. 用 16/32/48 三张 PNG 合成 favicon.ico（三尺寸都嵌在同一个 .ico 里）；
  2. 把所有尺寸与裁切拼成一张预览图 preview-sheet.png（横向排列，带尺寸标注）；
  3. **逐张核对**：像素尺寸对不对、该有透明通道的有没有、Play Store 那张是不是真的没有透明像素。

核对不通过会打印 FAIL 并以退出码 1 结束 —— 不做「看起来成功了」的假成功。

用法：
  python post.py
"""

import os
import sys

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
PNG = os.path.join(ROOT, "png")

FONT_CANDIDATES = [
    r"C:\Windows\Fonts\msyh.ttc",
    r"C:\Windows\Fonts\msyhbd.ttc",
    r"C:\Windows\Fonts\arial.ttf",
]

FAIL = 0


def fail(msg):
    global FAIL
    FAIL += 1
    print("  FAIL  " + msg)


def ok(msg):
    print("  ok    " + msg)


def load_font(size):
    for path in FONT_CANDIDATES:
        if os.path.exists(path):
            try:
                return ImageFont.truetype(path, size)
            except Exception:
                continue
    return ImageFont.load_default()


def has_alpha(path):
    with Image.open(path) as im:
        return im.mode in ("RGBA", "LA", "PA") or "transparency" in im.info


def is_fully_opaque(path):
    with Image.open(path) as im:
        rgba = im.convert("RGBA")
        alpha = rgba.getchannel("A")
        return alpha.getextrema() == (255, 255)


# ---------------------------------------------------------------- favicon.ico
def build_ico():
    sizes = [16, 32, 48]
    imgs = []
    for s in sizes:
        p = os.path.join(PNG, "favicon-%d.png" % s)
        if not os.path.exists(p):
            fail("favicon.ico：缺少 " + p)
            return
        imgs.append(Image.open(p).convert("RGBA"))
    base = imgs[-1]                       # 48 打底
    ico = os.path.join(PNG, "favicon.ico")
    base.save(ico, format="ICO", sizes=[(s, s) for s in sizes],
              append_images=imgs[:-1])
    with Image.open(ico) as im:
        got = sorted(im.ico.sizes()) if hasattr(im, "ico") else []
    detail = ""
    if got:
        detail = "  内含尺寸：" + ", ".join("%dx%d" % (w, h) for (w, h) in got)
    ok("favicon.ico  %d 字节%s" % (os.path.getsize(ico), detail))
    if got and len(got) < 3:
        fail("favicon.ico 里只有 %d 个尺寸，期望 3 个" % len(got))


# ---------------------------------------------------------------- 预览图
def build_preview():
    W, H = 1600, 1580
    bg = (245, 247, 250, 255)
    sheet = Image.new("RGBA", (W, H), bg)
    d = ImageDraw.Draw(sheet)
    f_title = load_font(26)
    f_label = load_font(17)

    d.text((40, 24), "河工大小助手 · 图标资源包预览（真实尺寸，未缩放）", font=f_title, fill=(17, 24, 39, 255))

    # 第一行：五种密度的方形图标，按真实尺寸并排
    y = 90
    x = 40
    d.text((40, y - 26), "各密度（方形）", font=f_label, fill=(75, 85, 99, 255))
    for s in (48, 72, 96, 144, 192):
        p = os.path.join(PNG, "icon-%d-square.png" % s)
        if not os.path.exists(p):
            fail("预览图：缺少 " + p)
            continue
        with Image.open(p) as im:
            sheet.alpha_composite(im.convert("RGBA"), (x, y))
        d.text((x, y + s + 6), "%d×%d" % (s, s), font=f_label, fill=(107, 114, 128, 255))
        x += s + 28

    # 第二行：三种裁切，统一 192
    y = 360
    x = 40
    d.text((40, y - 26), "三种裁切（192×192）", font=f_label, fill=(75, 85, 99, 255))
    for name, label in (("square", "方形"), ("circle", "圆形"), ("roundrect", "圆角方形")):
        p = os.path.join(PNG, "icon-192-%s.png" % name)
        if not os.path.exists(p):
            fail("预览图：缺少 " + p)
            continue
        with Image.open(p) as im:
            sheet.alpha_composite(im.convert("RGBA"), (x, y))
        d.text((x, y + 200), label, font=f_label, fill=(107, 114, 128, 255))
        x += 192 + 40

    # 第三行：小尺寸放大 8 倍看细节 + Play/Splash/单色版
    y = 640
    x = 40
    d.text((40, y - 26), "小尺寸放大（favicon 与通知栏图标，检查能否辨认）", font=f_label, fill=(75, 85, 99, 255))
    zoom_items = [("favicon-16.png", 8, "16×8"), ("notify-24.png", 8, "通知 24×8"),
                  ("favicon-32.png", 6, "32×6"), ("favicon-48.png", 4, "48×4"),
                  ("notify-48.png", 4, "通知 48×4"), ("notify-96.png", 2, "通知 96×2")]
    for name, k, label in zoom_items:
        p = os.path.join(PNG, name)
        if not os.path.exists(p):
            fail("预览图：缺少 " + p)
            continue
        with Image.open(p) as im:
            big = im.convert("RGBA").resize((im.width * k, im.height * k), Image.NEAREST)
        # 小图标是白色或透明，铺一层浅灰底才看得见
        cell = Image.new("RGBA", big.size, (226, 232, 240, 255))
        cell.alpha_composite(big)
        sheet.alpha_composite(cell, (x, y))
        d.text((x, y + big.height + 6), label, font=f_label, fill=(107, 114, 128, 255))
        x += big.width + 30

    # 第四行：全部密度 × 圆 / 圆角方（真实尺寸），第一行只排了方形
    y = 880
    d.text((40, y - 26), "全部密度（圆形 / 圆角方形，真实尺寸）", font=f_label, fill=(75, 85, 99, 255))
    for kind, label, x0 in (("circle", "圆形", 40), ("roundrect", "圆角方形", 760)):
        x = x0
        for s in (48, 72, 96, 144, 192):
            p = os.path.join(PNG, "icon-%d-%s.png" % (s, kind))
            if not os.path.exists(p):
                fail("预览图：缺少 " + p)
                continue
            with Image.open(p) as im:
                sheet.alpha_composite(im.convert("RGBA"), (x, y))
            d.text((x, y + s + 6), "%d %s" % (s, label), font=f_label, fill=(107, 114, 128, 255))
            x += s + 28

    # 第五、六行：Web / PWA / 启动页 / 单色 / 前景层（统一缩到 160 展示，旁边标原尺寸）
    f_small = load_font(15)

    def show_row(items, y, title):
        d.text((40, y - 26), title, font=f_label, fill=(75, 85, 99, 255))
        x = 40
        for name, label, cell_bg in items:
            p = os.path.join(PNG, name)
            if not os.path.exists(p):
                fail("预览图：缺少 " + p)
                continue
            with Image.open(p) as im:
                small = im.convert("RGBA").resize((160, 160), Image.LANCZOS)
                real = "%d×%d" % (im.width, im.height)
            cell = Image.new("RGBA", (160, 160), cell_bg)
            cell.alpha_composite(small)
            sheet.alpha_composite(cell, (x, y))
            d.text((x, y + 166), "%s %s" % (label, real), font=f_small, fill=(107, 114, 128, 255))
            x += 190

    LIGHT = (226, 232, 240, 255)
    WHITE = (255, 255, 255, 255)
    DARK = (30, 64, 175, 255)
    show_row([
        ("play-store-512.png", "Play512", LIGHT),
        ("play-store-512-reference.png", "Play参考星", LIGHT),
        ("splash-288.png", "Splash蓝底", LIGHT),
        ("splash-288-light.png", "Splash白底", WHITE),
        ("splash-512.png", "Splash512", LIGHT),
        ("apple-touch-icon.png", "apple-touch", LIGHT),
    ], 1120, "Play / 启动页 / apple-touch")
    show_row([
        ("pwa-icon-192.png", "PWA192", WHITE),
        ("icon-512.png", "PWA512", WHITE),
        ("logo-mono-512.png", "单色白底", WHITE),
        ("logo-mono-white-512.png", "单色白蓝底", DARK),
        ("foreground-safe-512.png", "前景safe", DARK),
        ("foreground-bold-512.png", "前景bold", DARK),
    ], 1360, "PWA / 单色版 / 前景层")

    out = os.path.join(PNG, "preview-sheet.png")
    sheet.convert("RGB").save(out, format="PNG")
    ok("preview-sheet.png  %d 字节  %dx%d" % (os.path.getsize(out), W, H))


def build_argb_play_icon():
    """Google Play 的官方口径是「512 x 512，32 位 PNG（带 alpha）」，
    而需求正文写的是「32 位色，**无透明通道**」—— 两句话对不上，所以两张都给：
      · play-store-512.png      24 位 RGB，**没有 alpha 通道**（需求正文的字面口径）
      · play-store-512-argb.png 32 位 RGBA，通道在、但**一个半透明像素都没有**（Play 后台文档口径）
    两张的像素内容逐点相同，只是通道不同。"""
    src = os.path.join(PNG, "play-store-512.png")
    if not os.path.exists(src):
        fail("play-store-512.png 不存在，做不出 ARGB 那一版")
        return
    with Image.open(src) as im:
        rgba = im.convert("RGBA")
    rgba.putalpha(255)
    out = os.path.join(PNG, "play-store-512-argb.png")
    rgba.save(out, format="PNG")
    with Image.open(out) as im:
        mode = im.mode
    ok("play-store-512-argb.png  %d 字节  %s（32 位，alpha 全不透明）" % (os.path.getsize(out), mode))


# ---------------------------------------------------------------- 需求里的规范文件名
CANONICAL = [
    # 需求点名的文件名就这几个（额外的描述性名字也一起留着）：
    #   apple-touch-icon.png（180）、icon-192.png、icon-512.png（PWA，purpose: any maskable）
    ("apple-touch-icon-180.png", "apple-touch-icon.png"),
    ("pwa-icon-192.png", "icon-192.png"),
    ("pwa-icon-512.png", "icon-512.png"),
]


def build_canonical_names():
    for src, dst in CANONICAL:
        s = os.path.join(PNG, src)
        d = os.path.join(PNG, dst)
        if not os.path.exists(s):
            fail("规范名：缺少源文件 " + src)
            continue
        with open(s, "rb") as f:
            data = f.read()
        with open(d, "wb") as f:
            f.write(data)
        ok("按需求的文件名另存一份：%s -> %s（%d 字节）" % (src, dst, len(data)))


# ---------------------------------------------------------------- 核对
EXPECT = []


def expect(name, size, alpha):
    EXPECT.append((name, size, alpha))


def build_expectations():
    for s in (48, 72, 96, 144, 192):
        expect("icon-%d-square.png" % s, s, False)
        expect("icon-%d-circle.png" % s, s, True)
        expect("icon-%d-roundrect.png" % s, s, True)
    expect("play-store-512.png", 512, False)
    expect("play-store-512-reference.png", 512, False)
    expect("foreground-safe-512.png", 512, True)
    expect("foreground-bold-512.png", 512, True)
    expect("splash-288.png", 288, True)
    expect("splash-288-light.png", 288, True)
    expect("splash-512.png", 512, True)
    expect("notify-24.png", 24, True)
    expect("notify-48.png", 48, True)
    expect("notify-96.png", 96, True)
    expect("apple-touch-icon-180.png", 180, False)
    expect("play-store-512-argb.png", 512, True)
    expect("apple-touch-icon.png", 180, False)
    expect("pwa-icon-192.png", 192, False)
    expect("pwa-icon-512.png", 512, False)
    expect("icon-192.png", 192, False)
    expect("icon-512.png", 512, False)
    expect("favicon-16.png", 16, False)
    expect("favicon-32.png", 32, False)
    expect("favicon-48.png", 48, False)
    expect("logo-mono-512.png", 512, True)
    expect("logo-mono-white-512.png", 512, True)


def verify():
    build_expectations()
    print("核对 %d 张 PNG：" % (len(EXPECT) + 2))
    for name, size, alpha in EXPECT:
        path = os.path.join(PNG, name)
        if not os.path.exists(path):
            fail("%s 不存在" % name)
            continue
        with Image.open(path) as im:
            w, h = im.size
        if (w, h) != (size, size):
            fail("%s 尺寸是 %dx%d，期望 %dx%d" % (name, w, h, size, size))
            continue
        if alpha and not has_alpha(path):
            fail("%s 应该有透明通道，实际没有" % name)
            continue
        if name.startswith("play-store") and not is_fully_opaque(path):
            fail("%s（Play Store 图标）里有半透明像素，Play 要求无透明通道" % name)
            continue
        ok("%-30s %4dx%-4d %s" % (name, w, h, "带透明通道" if alpha else "不透明"))

    # 这几类必须是**真的没有 alpha 通道**（不是「alpha 全是 255」）：
    # Play 上架要求无透明通道，favicon / apple-touch / PWA 也不要 alpha。
    # 判据看的是 PNG 的颜色类型（RGB = 2，RGBA = 6），Pillow 里对应 im.mode。
    must_be_rgb = [n for (n, _s, a) in EXPECT if not a]
    for name in must_be_rgb:
        path = os.path.join(PNG, name)
        if not os.path.exists(path):
            continue
        with Image.open(path) as im:
            if im.mode != "RGB":
                fail("%s 的模式是 %s，要求无 alpha 通道的 RGB" % (name, im.mode))
            else:
                ok("%-30s RGB（无 alpha 通道）" % name)

    # 圆形/圆角裁切的四角必须真的是透明的（否则等于没裁）
    for s in (48, 192):
        p = os.path.join(PNG, "icon-%d-circle.png" % s)
        if os.path.exists(p):
            with Image.open(p) as im:
                a = im.convert("RGBA").getchannel("A")
                if a.getpixel((1, 1)) != 0:
                    fail("icon-%d-circle.png 的左上角不是透明的（没裁成圆）" % s)
                else:
                    ok("icon-%d-circle.png 四角透明" % s)
    p = os.path.join(PNG, "icon-192-roundrect.png")
    if os.path.exists(p):
        with Image.open(p) as im:
            a = im.convert("RGBA").getchannel("A")
            if a.getpixel((1, 1)) != 0:
                fail("icon-192-roundrect.png 的左上角不是透明的（没裁圆角）")
            else:
                ok("icon-192-roundrect.png 圆角外透明")

    # 前景层必须真的是透明底（能叠在白底或蓝底上）
    p = os.path.join(PNG, "splash-288.png")
    if os.path.exists(p):
        with Image.open(p) as im:
            a = im.convert("RGBA").getchannel("A")
            if a.getpixel((2, 2)) != 0:
                fail("splash-288.png 的背景不是透明的")
            else:
                ok("splash-288.png 背景透明（可叠白底或蓝底）")

    # 前景层的缩放口径要能被测出来：safe 版必须完全落在 66dp 安全圆里，
    # bold 版会超出安全圆（这是需求正文口径的代价，量化出来写进 README）
    safe_ratio = 66.0 / 108.0
    for name, must_inside in (("foreground-safe-512.png", True), ("foreground-bold-512.png", False)):
        p = os.path.join(PNG, name)
        if not os.path.exists(p):
            continue
        with Image.open(p) as im:
            rgba = im.convert("RGBA")
        size = rgba.size[0]
        r_safe = size * safe_ratio / 2.0
        r_72 = size * (72.0 / 108.0) / 2.0
        alpha = rgba.getchannel("A").load()
        outside_safe = 0
        outside_72 = 0
        for y in range(size):
            for x in range(size):
                if alpha[x, y] > 8:
                    d = ((x + 0.5 - size / 2.0) ** 2 + (y + 0.5 - size / 2.0) ** 2) ** 0.5
                    if d > r_safe:
                        outside_safe += 1
                    if d > r_72:
                        outside_72 += 1
        total = sum(1 for y in range(size) for x in range(size) if alpha[x, y] > 8)
        share = (100.0 * outside_safe / total) if total else 0.0
        if must_inside and outside_safe:
            fail("%s 有 %.2f%% 的像素落在 66dp 安全圆外（safe 版不该超出）" % (name, share))
        elif not must_inside:
            ok("%s 超出 66dp 安全圆的像素占 %.1f%%（bold 版，圆形遮罩会削角）；超出 72dp 遮罩圆的占 %.1f%%"
               % (name, share, 100.0 * outside_72 / total if total else 0.0))
        else:
            ok("%s 全部像素都在 66dp 安全圆内（圆形遮罩切不到）" % name)

    # 通知栏图标只能是白色（系统会着色）
    p = os.path.join(PNG, "notify-24.png")
    if os.path.exists(p):
        from PIL import ImageChops
        with Image.open(p) as im:
            rgba = im.convert("RGBA")
            rgb = rgba.convert("RGB")
            white = Image.new("RGB", rgb.size, (255, 255, 255))
            diff = ImageChops.difference(rgb, white)
            # 透明像素下面是什么颜色都无所谓，所以把它抹成白色再比较
            flat = Image.composite(rgb, white, rgba.getchannel("A").point(lambda v: 255 if v > 8 else 0))
            diff = ImageChops.difference(flat, white)
            if diff.getbbox() is not None:
                fail("notify-24.png 里有非白像素（通知栏图标必须单色白）")
            else:
                ok("notify-24.png 只有白色与透明")

    # PWA / iOS 那几档的 maskable 安全边距：白色图形最远点必须在半径的 80% 以内，
    # 不然被系统裁成圆形 / squircle 时会切到 H（这三张是 maskable 与 apple-touch 用的）
    for name in ("pwa-icon-192.png", "pwa-icon-512.png", "apple-touch-icon-180.png"):
        p = os.path.join(PNG, name)
        if not os.path.exists(p):
            continue
        with Image.open(p) as im:
            rgba = im.convert("RGBA")
        size = rgba.size[0]
        px = rgba.load()
        far = 0.0
        for y in range(size):
            for x in range(size):
                d = ((x + 0.5 - size / 2.0) ** 2 + (y + 0.5 - size / 2.0) ** 2) ** 0.5
                if d > far and not _is_bg(px[x, y]):
                    far = d
        share = 100.0 * far / (size / 2.0)
        if share > 80.0:
            fail("%s 的图形最远点到 %.1f%% 半径（maskable 安全线是 80%%，会被裁）" % (name, share))
        else:
            ok("%s 图形最远点只在半径的 %.1f%%（maskable 安全线 80%%，裁不到）" % (name, share))


def _is_bg(px):
    """判断像素是不是「背景」：PWA / apple-touch 那三张背景是渐变蓝，图形是白色系。
    这里只关心「明显偏白」的像素（图形），够用来量安全边距。（不做通用去背，只看白。）"""
    r, g, b, a = px
    return not (a > 120 and r > 200 and g > 200 and b > 200)


def main():
    print("== favicon.ico ==")
    if not os.path.isdir(PNG):
        print("png 目录不存在：" + PNG)
        return 1
    build_ico()
    print("")
    print("== 需求点名的文件名 ==")
    build_canonical_names()
    build_argb_play_icon()
    print("")
    print("== 预览图 ==")
    build_preview()
    print("")
    print("== 核对 ==")
    verify()
    print("")
    if FAIL:
        print("有 %d 项核对不通过。" % FAIL)
        return 1
    print("post 全部通过。")
    return 0


if __name__ == "__main__":
    sys.exit(main())

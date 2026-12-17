# 河工大小助手 · 图标资源包

这一套图标的主题：**深蓝 → 亮蓝的 135° 线性渐变 + 白色 H 形 + 右上角一颗四角星 + 底部一条 72% 透明度的白弧**。
H 由两个竖条与一个横条拼成（呼应「工」字），弧线呼应校徽上的圆球轨道 —— **全部是几何图形二次创作，没有用任何校徽原图**。

- 唯一的蓝色是渐变的两端：`#1e40af`（深）→ `#3b82f6`（亮）。
- 唯一的另一种颜色是白色。没有描边、没有阴影、没有立体效果、**没有一个字**（不含「河工大」「小助手」「HUAT」）。

---

## 一、交付清单

> 整个 `design/launcher/`（源文件 + 成品 PNG + Android 资源 + 网页资源 + 生成脚本 + 本说明）已经压成
> `交付产物/haut-assistant-icon-1.0.0.zip`，给设计/前端时直接给这一个包就行。

### 1. 源文件（`src/`，SVG，可直接进 Figma / Illustrator 改）

| 文件 | 是什么 |
|---|---|
| `logo-background.svg` | 背景层：满幅 135° 渐变 `#1e40af → #3b82f6`，透明画布上只有这一块 |
| `logo-foreground.svg` | **前景层（默认版）**：只有 H 形与四角星，透明背景；已缩放到「内接 66dp 安全圆」并居中 |
| `logo-foreground-bold.svg` | 前景层的放大版：最长边占画布 64%（需求正文里那句「占画布中心 60%~66%」） |
| `logo-foreground-reference.svg` | 前景层，星星用需求参考代码里那颗五角星（不是四角星） |
| `logo-full.svg` | 合成图（默认版）：背景 + 前景 + 底部弧线 |
| `logo-full-reference.svg` | 合成图，星星用参考五角星 |
| `logo-maskable.svg` | 遮罩安全版：把图形收到中心 90%，用于 PWA / apple-touch（被裁成任何形状都不会切到 H） |
| `logo-mono.svg` | 单色版：H + 星用 `#1e40af`，透明背景（**明亮模式纯白底用**） |
| `logo-mono-white.svg` | 单色版：纯白，透明背景（深色底用） |
| `notify-h.svg` | 通知栏小图标：24×24，白色 H + 四角星，无渐变 |
| `crop-circle.svg` / `crop-roundrect.svg` | 合成图 + 圆形遮罩 / 圆角方形遮罩（各密度 PNG 就是它们导出来的） |

### 2. 各尺寸 PNG（`png/`）

| 文件 | 规格 |
|---|---|
| `icon-{48,72,96,144,192}-square.png` | mdpi/hdpi/xhdpi/xxhdpi/xxxhdpi 方形 |
| `icon-{48,72,96,144,192}-circle.png` | 同尺寸圆形裁切（四角真的透明） |
| `icon-{48,72,96,144,192}-roundrect.png` | 同尺寸圆角方形裁切（圆角半径 22.46%） |
| `play-store-512.png` | Play Store 512×512，**24 位、没有 alpha 通道**（需求正文那句「32 位色，无透明通道」的字面口径；已逐像素核对没有半透明像素） |
| `play-store-512-argb.png` | 同一张图的 32 位 RGBA 版（通道在、alpha 全 255）—— Play 后台文档写的是「32 位 PNG（带 alpha）」，两句口径对不上就两张都给 |
| `play-store-512-reference.png` | 同上，星星是参考五角星那一版 |
| `splash-288.png` / `splash-512.png` | 启动页前景（白图形）：只有 H + 星，透明背景，**给蓝底用** |
| `splash-288-light.png` | 启动页前景（深蓝单色 `#1e40af`）：**给白底用** —— 需求写的「可叠白底或蓝底」两句各给一张，白图形叠白底是看不见的 |
| `notify-24.png` / `notify-48.png` / `notify-96.png` | 通知栏小图标（单色白 + 透明，**没有任何非白像素**） |
| `apple-touch-icon-180.png` | iOS 主屏图标 180×180，不透明 |
| `pwa-icon-192.png` / `pwa-icon-512.png` | PWA 图标，图形收在中心 90%（够 `any` 也够 `maskable`） |
| `apple-touch-icon.png` / `icon-192.png` / `icon-512.png` | **需求点名的那三个文件名**，与上面三张是同一份字节（`post.py` 另存一份，省得使用方改名） |
| `favicon-16.png` / `favicon-32.png` / `favicon-48.png` | 网页 favicon 的三档 |
| `favicon.ico` | 上面三档嵌在同一个 ICO 里（`16x16, 32x32, 48x48`） |
| `foreground-safe-512.png` / `foreground-bold-512.png` | 两种前景缩放各导一张 512 透明 PNG，用来比安全区 |
| `logo-mono-512.png` / `logo-mono-white-512.png` | 单色版 512（白底用 / 深色底用） |
| `preview-sheet.png` | 预览图 1600×1580：各密度真实尺寸（方形/圆形/圆角方形三组）+ 192 三种裁切 + favicon 与通知栏小图标放大 + Play/启动页/apple-touch + PWA/单色/前景层，**包里每一种尺寸都在上面** |

### 3. Android（`android/`，可直接覆盖进工程）

| 文件 | 是什么 |
|---|---|
| `drawable/ic_launcher_foreground.xml` | 前景层 VectorDrawable（108dp 画布，H + 星） |
| `drawable/ic_launcher_background.xml` | 背景层 VectorDrawable（`<gradient>`，135°） |
| `drawable/ic_launcher_monochrome.xml` | 单色层（Android 13+ 主题图标用） |
| `drawable/ic_notify_h.xml` | 通知栏图标 VectorDrawable（24dp，白色） |
| `mipmap-anydpi-v26/ic_launcher.xml`、`ic_launcher_round.xml` | 自适应图标：背景/前景/单色三层 |
| `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher{,_round,_roundrect}.png` | 各密度 PNG（48/72/96/144/192） |

> 命名对照：需求里写的「`ic_launcher.xml`（前景层）」在 Android 侧的规范名字是
> `drawable/ic_launcher_foreground.xml`（本包就是这么给的），而 `mipmap-anydpi-v26/ic_launcher.xml`
> 是那个把三层拼起来的自适应图标 XML。两个都在，不要混。

### 4. 网页端（`web/`）

| 文件 | 是什么 |
|---|---|
| `manifest.webmanifest` | PWA manifest：`icon-192.png` / `icon-512.png` 都写 `"purpose": "any maskable"`，`theme_color`/`background_color` = `#1e40af`。需求点名的那一行字段就落在这个文件里（本工程是纯 Android 应用，没有 Web 端，所以它是一份**可直接拿去用的成品**，不是已接进某个站点） |

站点根目录要放的其余文件在 `png/` 里（注册表见第二节）：`favicon.ico`、`favicon-16/32/48.png`、
`apple-touch-icon.png`、`icon-192.png`、`icon-512.png` —— 这六个拷到站点根目录就能用，manifest 里引的正是后两个。

---

## 二、怎么重新生成

两条命令，全部产物（SVG + VectorDrawable + 30 多张 PNG + favicon.ico + 预览图）一次出齐：

```powershell
# 1. 几何与源文件（唯一真相源，改尺寸只改这一个文件）
python "D:\DeepSeek Works\haut-assistant\design\launcher\gen\make_sources.py"
# 2. 栅格化 + favicon + 预览图 + 逐张核对
powershell -ExecutionPolicy Bypass -File "D:\DeepSeek Works\haut-assistant\design\launcher\gen\render.ps1"
```

- `make_sources.py` 里所有尺寸都写在一处（`H_LEFT` / `H_RIGHT` / `H_BAR` / 星心与半径 / 弧线端点 / `SAFE_CIRCLE_RATIO` / `BOLD_FILL`），
  SVG、VectorDrawable、PNG 三者的坐标全部由它算出来 —— **不会出现「SVG 与安卓矢量图长得不一样」**。
  加 `--check` 只看会写哪些文件、打印几何换算。
- `render.ps1` 用工程里本来就有的那条路栅格化：**headless Chrome / Edge**（`--headless=new`
  + `--force-device-scale-factor`），探测顺序 Chrome → Edge (x86) → Edge → Inkscape，
  一个都没有就报「本机没有可用的 SVG 渲染器」并以退出码 1 结束。**本机没有 ImageMagick、没有 sharp、也没有 rsvg**，
  所以需求里那句「可用 ImageMagick 或 sharp 批量生成」在这里换成了 Chrome/Edge —— 效果一样，而且用的是本机已有的东西。
- `post.py`（Pillow，由 render.ps1 自动调用）负责四件事：合成 `favicon.ico`、拼 `preview-sheet.png`、
  另存需求点名的三个文件名（`apple-touch-icon.png` / `icon-192.png` / `icon-512.png`）、
  **逐张核对 69 条**（尺寸、透明通道、Play 图必须完全不透明、圆形/圆角裁切的四角必须真透明、splash 背景必须透明、
  通知栏图标必须只有白色、前景图形是否都在 66dp 安全圆内、PWA/apple-touch 的图形有没有超出 maskable 的 80% 半径线）。核对不过就打印 FAIL 并以退出码 1 结束，**不做假成功**。
- **⚠️ `gen/render.ps1` 必须带 UTF-8 BOM**（文件开头三个字节 `EF BB BF`）：本机是 Windows PowerShell 5.1，
  没有 BOM 会按 ANSI 读，里面的中文直接把它读成语法错误（`Unexpected token '{'`）。
  `edit`/`write` 会把 BOM 吃掉，改完用
  `[System.IO.File]::WriteAllText($p, $t, (New-Object System.Text.UTF8Encoding($true)))` 补回来。

---

## 三、图形与几何（改动前先看这一节）

设计坐标系是 **512×512**（与需求里那份参考 SVG 同一个坐标系），关键尺寸：

| 元素 | 坐标 |
|---|---|
| H 左竖条 | `x 186, y 156, 34 × 200` |
| H 右竖条 | `x 292, y 156, 34 × 200` |
| H 横条 | `x 220, y 238, 72 × 36` |
| 四角星（默认） | 圆心 `(382, 128)`，外径 `30`，凹点半径 `10.5`（外径的 0.35），四个尖朝上下左右 |
| 五角星（参考版） | 就是需求参考代码那 10 个顶点：`340,140 348,164 372,168 354,186 358,210 340,196 322,210 326,186 308,168 332,164` |
| 底部弧线 | 二次贝塞尔 `M140 344 Q256 412 372 320`，`stroke-width 14`，`opacity 0.72`，圆头 |

### 两组构图，差在哪

| | 默认（clean） | 参考（reference） |
|---|---|---|
| 星星 | **四角星**（需求正文口径：「右上角一颗白色四角星」），摆在右上角、与 H **不接触** | 需求参考代码里那颗**五角星** |
| 弧线 | 往下移到 `M140 380 Q256 442 372 356`，从 H 下方穿过、**不压笔画** | 原坐标 `Q256 412 372 320`，会从 H 的右下角穿过去 |
| 前景包围盒 | 226 × 258（对角线 343） | 186 × 216（对角线 285） |
| 产物 | `logo-*.svg`、`icon-*.png`、`play-store-512.png`、adaptive 三层 | `logo-*-reference.svg`、`play-store-512-reference.png` |

**为什么默认用 clean**：参考坐标里那颗星的左下尖与 H 的右竖条**重叠**（星心 340,175、半径 36，而右竖条在 x 292..326），
弧线也会把 H 的右下角切过去 —— 两处都会在圆角遮罩里糊成一团、16px 下更看不出是什么。
clean 版把星挪到 H 之外的右上角、弧线压到 H 下方，**同样三个元素、同样两种颜色**，但缩到 48px 还能认出「H + 星 + 弧」。
需求正文写的是「四角星」，参考代码给的是五角星，两边冲突时**默认按正文（四角星）**，
同时把参考版一起交付并单独导了一张 `play-store-512-reference.png`，想换回去只需换一个文件。

---

## 四、自适应图标的前景缩放：为什么默认是 safe 而不是 64%

Android 自适应图标是 **108dp 画布 + 中间 66dp 可见安全区**，系统还会按厂商遮罩（圆、方、水滴）去裁。
`make_sources.py` 算了两种缩放，实测数字（`post.py` 会复核）：

| | 缩放 | 前景占画布 | 与 66dp 安全圆的关系 | 用途 |
|---|---|---|---|---|
| **safe（默认）** | `0.894` | 39% × 45% | **内接：一个像素都不出安全圆** | `drawable/ic_launcher_foreground.xml`、`splash-288.png` |
| bold | `1.270` | 56% × 64% | 有 **16.4%** 的图形在 66dp 圆外；其中 **9.2%** 连 72dp 遮罩圆都出了 | 需求正文那句「占画布中心 60%~66%」的直译，`logo-foreground-bold.svg` |

**为什么默认选 safe**：H 的笔画端点在四角上，圆形遮罩下最先被切掉的就是它们 ——
切掉之后 H 会从「口」变成「门」。safe 让 H 在任何遮罩下都完整，代价是视觉上比需求正文说的 60%~66% 小一圈。

**这两条口径在几何上互斥，算给你看**：66dp 安全圆只是 108dp 画布的 **61%**（直径），
而「最长边占画布 60%~66%」的图形，其**对角线**必然 ≥ 最长边 ⇒ 一定大于 61% 的圆直径，**不可能同时成立**。
safe 这一版的对角线 64.7dp = 画布 59.9%（差 0.1% 就到 60%），已经是在「不出安全圆」的前提下能取到的最大值。
所以默认给 safe，`logo-foreground-bold.svg`（最长边 64%）作为需求正文的直译一起交付；
真要用 bold，把 `make_sources.py` 里 `vd_foreground("safe", True)` 改成 `"bold"`（一处）即可，
代价是圆/水滴遮罩下 H 的四个笔画端点会被削掉。

---

## 五、已经装进工程的位置

图标已按上面的规格换进了 `app/src/main/res/`（原来那套「课表卡片 + H + 时钟、纯色 `#0B4C8C`」已经不再作为启动图标）：

| 工程里的文件 | 内容 |
|---|---|
| `res/drawable/ic_launcher_foreground.xml` | 前景层（safe 缩放，H + 四角星） |
| `res/drawable/ic_launcher_background.xml` | **新增**：135° 渐变矢量图 |
| `res/drawable/ic_launcher_monochrome.xml` | 单色层 |
| `res/drawable/ic_notify_h.xml` | **新增**通知栏图标资源，**已接线**：`grab/GrabEngine.kt`、`grab/GrabService.kt`、`reminder/ReminderReceiver.kt` 三处都用 `R.drawable.ic_notify_h`（旧的 `res/drawable/ic_gongda_notify.xml` 已删，没有人再引用它） |
| `res/mipmap-anydpi-v26/ic_launcher.xml`、`ic_launcher_round.xml` | 背景改成 `@drawable/ic_launcher_background`（原来是 `@color/ic_launcher_background` 纯色） |
| `res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png`、`ic_launcher_round.png` | **新增**：五种密度的方形/圆形 PNG（与 `android/mipmap-*/` 逐字节相同） |
| `res/values/colors.xml` | 换成品牌色 `brand_blue_deep = #1E40AF`、`brand_blue_bright = #3B82F6`（原来的 `ic_launcher_background` 已无人引用，删掉了） |
| `res/values/themes.xml`、`res/values-v31/themes.xml` | **新增品牌色出口**：`android:colorPrimary` = 深蓝、`android:colorAccent` = 亮蓝；v31 那份还加了启动画面 `windowSplashScreenBackground` = `@color/brand_blue_deep`、`windowSplashScreenAnimatedIcon` = `@drawable/ic_launcher_foreground` |
| `ui/theme/Theme.kt` | 新增 `BrandDeep` / `BrandBright`；浅色主题 `primary = BrandDeep`、`secondary = BrandBright`；`SeedBlue` 也改成 `BrandDeep` |

> **`ui/common/GdUi.kt`**：`GdPage` 的顶栏换成品牌渐变（`Brush.linearGradient(listOf(BrandDeep, BrandBright))` + 白色标题/图标），见第六节。
>
> **密度 PNG 只装了方/圆两张**：`icon-*-roundrect.png`（圆角方形）没有 Android 侧的对应物（系统自己会按厂商遮罩裁），
> 它留在包里给设计稿与网页用。方/圆两张进工程是为了让「各密度 PNG」这条在 APK 里也成立，
> 代价是多约 50 KB；`minSdk = 26` 时运行时其实永远命中 `mipmap-anydpi-v26/` 那一套。

---

## 六、UI 内使用规范（照这个用）

| 场景 | 用什么 |
|---|---|
| 主按钮 | `brand_blue_deep` `#1e40af`（Compose 侧 `BrandDeep`） |
| 次要按钮 / 强调 | `brand_blue_bright` `#3b82f6`（`BrandBright`） |
| 顶部栏（TopAppBar） | 渐变 `linear-gradient(135deg, #1e40af, #3b82f6)`，文字与图标保持**白色**。已落在 `ui/common/GdUi.kt` 的 `GdPage`：`Brush.linearGradient(listOf(BrandDeep, BrandBright))` + `TopAppBarDefaults.topAppBarColors(... 全部 Color.White)`，**深色模式下也是同一条渐变**（所以内容色写死白色，不跟随 `colorScheme.onSurface`）。 |
| 深色模式 | 图标背景保持原渐变、前景保持白色（图标本身与主题无关，不需要第二套图） |
| 明亮模式、纯白背景上 | 用**单色版**：`logo-mono.svg` / `logo-mono-512.png`，H 形用 `brand_blue_deep` |
| 深色底上 | 用 `logo-mono-white.svg` / `logo-mono-white-512.png` |

网页侧（如果要做官网 / PWA）：

```html
<link rel="icon" href="/favicon.ico" sizes="16x16 32x32 48x48">
<link rel="apple-touch-icon" href="/apple-touch-icon.png">
<link rel="manifest" href="/manifest.webmanifest">
```

需求点名的那一行 `purpose: "any maskable"` **已经落成文件**：`web/manifest.webmanifest`，
里面两个图标指向 `icon-192.png` / `icon-512.png`，`theme_color` 与 `background_color` 都是 `#1e40af`。

> 这两个 `icon-*.png` 就是 `pwa-icon-*.png` 的同一份字节：图形收在中心 90%，
> 所以被系统裁成圆形、方形、squircle 都不会切到 H —— `purpose: "any maskable"` 要的就是这一点
> （`post.py` 量过：白色图形最远点只在半径的 53.4% / 53.2%，maskable 的安全线是 80%；apple-touch 那张是 52.7%）。
> 本工程是纯 Android 应用、没有 Web 端，所以这份 manifest 是**可直接拿去用的成品**，不是已经挂在某个站点上。

---

## 七、核对结果（`post.py` 自动跑出来的，不是眼看）

跑一次 `post.py` 会打 **69 条核对（当前 0 失败）**，其中这几条是关键的：

- 每张 PNG 的像素尺寸逐个核对，全部与目标一致；
- `play-store-512.png`（以及 reference 那张）**没有任何半透明像素**；`play-store-512-argb.png` 有 alpha 通道但一个半透明像素都没有；
- `apple-touch-icon.png` / `icon-192.png` / `icon-512.png` 与它们各自的原图**逐字节相同**（同一份字节另存，省得使用方改名）；
- `icon-*-circle.png`、`icon-192-roundrect.png` 的四角确实是透明的（遮罩真的生效了）；
- `splash-288.png` 背景透明，能叠白底也能叠蓝底；
- `notify-24.png` 里**只有白色与透明**，没有第二种颜色（通知栏图标由系统着色）；
- `foreground-safe-512.png` 全部像素都在 66dp 安全圆内；`foreground-bold-512.png` 有 16.4% 在外（这行数字就是第四节表格的来源）；
- PWA 两张与 apple-touch 一张里白色图形最远点只在半径的 **53.4% / 53.2% / 52.7%**（maskable 的安全线是 80%）—— 被裁成任何形状都切不到 H；
- `favicon.ico` 里确实嵌了 `16x16, 32x32, 48x48` 三档。

模拟器实测（`Medium_Phone_API_36.1`，1080×2400）：装上新包后桌面图标、圆/方遮罩、应用内顶栏渐变、启动画面各截了一张，
截图在 `_work/shots7/`（`01_drawer.png` / `02_topbar.png` / `03_splash.png`）；门禁（单测 + lint + 打包）的数字记在工程根 `README.md` 的第六节。

> **为什么自适应图标的前景只有 H + 星、没有弧线**：这条弧线在合成图（`logo-full.svg`）与 maskable 变体里都在，
> 但**故意不进** `ic_launcher_foreground`：需求第 4 条自己写着「圆弧与 H 间距 ≥16px、不与 H 粘连」，
> 而带弧线之后图形的最远点会到半径的约 87%，超出 maskable 的 80% 安全圈（会被裁掉一段）；
> 前景层留白是留给各厂商遮罩的，弧线属于「完整构图」那一档。

---

## 八、没做的与没验到的（如实记）

1. **需求里那条「占画布中心 60%~66%」的默认取舍**：默认给的是 safe（39%×45%，内接安全圆），
   60%~66% 那一版作为 `logo-foreground-bold.svg` 一起交付 —— 这是**需要拍板的一件事**，不是遗漏。
   算术上讲：**任何「占画布 60%~66%」的图形都必然超出 66dp 安全圆**（包围盒的斜边 > 直径），
   所以需求里那两句（「60%~66%」与「留出 66dp 安全区」）本身互斥，只能二选一；装机采用的是 safe。
   用 bold 的话在圆/水滴遮罩下会削掉 H 的外角（`post.py` 量出 16.4% 的像素落在 66dp 圆外、9.2% 连 72dp 都出）。
2. **通知栏图标已接线**（原审计里的 P0-4 已修）：`res/drawable/ic_notify_h.xml` 现在是三处通知的小图标 ——
   `grab/GrabEngine.kt:301`、`grab/GrabService.kt:93`、`reminder/ReminderReceiver.kt:59`（最后那处原来是系统灰方块）；
   旧的 `res/drawable/ic_gongda_notify.xml` 已删。**但只验到「编译通过 + 资源引用正确」**，
   模拟器上没有真的等到一次课前提醒 / 抢课通知，所以通知栏里的实际观感（18dp 下 H 是否还认得出）没眼见为实。
3. **启动画面已接线并实测**：`res/values-v31/themes.xml` 的 `windowSplashScreenBackground`（`@color/brand_blue_deep`）
   与 `windowSplashScreenAnimatedIcon`（`@drawable/ic_launcher_foreground`），Android 12+ 启动时是蓝底 + 白 H + 星，
   截图 `_work/shots7/03_splash.png`。**API 31 以下的设备没有启动画面**（旧主题只有 `windowBackground`）。
4. **PNG 不是「SVG 渲染器」导的**：本机没有 ImageMagick / sharp / rsvg，用的是 headless Chrome/Edge
   （与工程里 `design/render.ps1` 同一条路）。SVG 源文件是干净的、可被任何工具重导。
5. **没有真机**：模拟器是 x86_64、没有厂商 ROM 的遮罩差异，所以「圆形遮罩下 H 是否完整」只在
   `post.py` 的几何核对（像素级）与模拟器截图上验过，**没有在真实厂商 ROM 上验过**。
6. **16×16 那档**：H 与星都还认得出，但底部弧线在这个尺寸下只剩一小段灰影 ——
   它是装饰，去掉也不影响识别；如果嫌糊，把 `favicon-16.png` 的源换成 `logo-mono.svg` 或 `logo-foreground.svg` 即可。
7. **没有做 `.webp` / `.icns` / `.pdf` 版本**：需求没要，不做。
8. **网页那份 `manifest.webmanifest` 是成品，不是已上线的站点**：本工程是纯 Android 应用，
   没有 Web 端可挂；`apple-touch-icon.png` / `icon-192.png` / `icon-512.png` 这三个规范名是给将来做官网时直接用的。

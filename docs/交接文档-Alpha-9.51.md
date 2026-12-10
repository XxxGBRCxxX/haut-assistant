# 工大小助手 Alpha 9.51 交接文档

日期：2026-12-10　版本：**Alpha 9.51 / versionCode 537**

这一批是收尾前的**一遍代码排查**：扫风险点、把散落的判据收成一处、修小屏上真实看得见的遮挡。

## 一、扫了什么

| 检查项 | 结果 |
| --- | --- |
| 空 `catch {}` | 只有 `net/api/PangguaiApi.kt:407` 一处（`body.put("token", token)` 包在 try 里 —— OkHttp `FormBody.Builder` 的 put 不抛检查异常，这层 try 是历史包袱，但留着无害） |
| `catch` 里只 `printStackTrace` | 0 处 |
| `TODO(` / `FIXME` | 0 处 |
| `!!` 强解包 | 9 处，**逐个看过，都在前置判空之后**（`XsAuto` 的 `hours != null`、`PangguaiFreeService` 的 `thread!!` 紧跟 `thread = HandlerThread(...).also{it.start()}`、`CallScreen` 的 `shot!!` 在 `if (shot != null)` 分支里） |
| 重复 import | 0 处（这类会直接编译失败，之前踩过两次，现在由编译兜着） |

## 二、判据收拢：`ui/InputFit.kt`

9.49/9.50 两批把「键盘弹起时收多少」的阈值写在 `AiChatScreen` 里，成了两个魔法数字（640 / 520）。
这一批抽成纯逻辑对象，并把「为什么是两档」写进 KDoc：

```kotlin
object InputFit {
    const val COMPACT_MAX_DP = 640   // 低于它就收动作行
    const val HIDE_BAR_MAX_DP = 520  // 低于它连顶栏一起收
    fun compactInput(heightDp: Int, imeVisible: Boolean) = imeVisible && heightDp < COMPACT_MAX_DP
    fun hideBar(heightDp: Int, imeVisible: Boolean) = imeVisible && heightDp < HIDE_BAR_MAX_DP
}
```

`InputFitTest` 6 条：键盘没弹时两档都不收、横屏两档都收、640dp 只收动作行、780dp 都不收、
阈值是**开区间**（恰好等于 640 时不收）、以及**收顶栏必然同时收动作行**（300~900dp 全扫一遍）。

## 三、修掉的小屏遮挡

小屏（360×640dp）上课表底部那行「这一学期 N 门课…」会被右下角的 `＋` 压住一截。
`ui/TimetableScreen.kt` 的 `CourseCountLine` 改成 `padding(start = 12.dp, end = 76.dp, top = 6.dp, bottom = 6.dp)` ——
76dp = 按钮 56dp + 右边距 16dp + 一点空隙，窄屏上文字会在按钮左边换行，不再钻到按钮底下。

**这条没在设备上复现验证**：复验时为了造 360×640dp 用 `wm size 720x1280`，App 被重启后本机课表是空的
（截图 `_work/shots_p0/77_small_stat.png` 显示「正在读取本机课表…」），没有统计行可看。
改的是 padding，不涉及测量逻辑，但**如实记下：只有代码层面的把握，没有截图证据**。

## 四、门禁

| 项 | 结果 |
| --- | --- |
| 单测 | **4008 项 / 293 类 / 0 失败 0 错误 0 跳过**（9.50 是 4002/292，本批 +6：`InputFitTest`） |
| lint | **5 error / 559 warning**（无新增） |
| APK | `haut-assistant-9.51.0.apk` **28,311,308 字节**，SHA256 `016B77DAF0A50174A5A28421E221FA90934624407FA7ECE89DA2CF35107EE560` |

## 五、收尾状态

到这一版为止，用户 m07792 那张大单里**已交付**的是：
悬浮导航栏开关、主页导航顺序与五栏、功能页统一 `GdPage`、更多页按平台分组并显示登录状态、
设置页总览 + 六个分类、我的页、日志页、互传页、快递功能整体移除（改成取件码）、
通知与深链、桌面小组件、平板宽度限制、横屏/矮屏键盘两档收紧。

**仍未做**（都在 `docs/UI-REDESIGN-PLAN.md` 里挂着）：
「每个单独功能页逐页重排」只做了外壳与六个主页面；课表在窄屏上的列宽策略；14 个功能页的深色模式细节。

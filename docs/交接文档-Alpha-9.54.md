# 工大小助手 Alpha 9.54 交接文档

日期：2026-12-10　版本：**Alpha 9.54 / versionCode 540**

用户 m09828：「继续推进每个页面的重构」。这一批先做了**一个跨所有页面的真问题**，并把「逐页重排」的
可执行口径写下来 —— 因为 9.53 盘点过：63 页早有统一外壳，剩下的不是换壳，是**每页的内容结构**。

## 一、这批改的：悬浮球静止淡出

**问题**：球钉在屏幕左中（`offsetX` 默认 8dp），而页面正文左右留白只有 16dp ——
「我的」的 WebVPN 标题、「狐友」的目标浏览数、「抢场地」的允许真提交，三个页面的表单标题都被它压住一半。
（证据：`_work/shots_dark/24_huyou_light.png`、`23_venue.png`）

**为什么不是挪位置**：挪到右上挡标题栏的按钮，挪到右下挡主操作按钮；球是可拖的，用户拖到哪都可能挡。
所以改成**不碰它就淡下去**：

```kotlin
var touchTick by remember { mutableIntStateOf(0) }
var ballIdle by remember { mutableStateOf(true) }
val ballAlpha by animateFloatAsState(
    targetValue = if (ballIdle) 0.55f else 1f,
    animationSpec = tween(220), label = "ballAlpha"
)
LaunchedEffect(touchTick, bubble, typing, pending) {
    ballIdle = false
    delay(BALL_IDLE_MS)   // 4000L
    ballIdle = true
}
```

- 作用在球本体的 `graphicsLayer { alpha = ballAlpha }`，**气泡不淡**（气泡里是回答，得看清）；
- 触摸点三处都 `touchTick++`：`onDrag` 的第一帧、`onLongPress`、`onTap`；
- `bubble / typing / pending` 变化也会把它点亮 —— 有回答、在打字、等授权时球不该是灰的；
- 0.55 是「看得见但读得下去正文」的一档：再低（0.4）球自己像被禁用，再高（0.7）还是压字。

**证据**：`_work/shots_dark/30_ball_active.png`（触碰后 1.0）、`31_ball_idle.png`（静止 6 秒后 0.55，
能透出底下的课表格线与「篮球1」）。

## 二、「逐页重排」的执行口径（给下一批）

扫描脚本（按需重跑，`ui/` 下）：

```
有外壳 = 文件里出现 Gd(Page|BackPage|TabPage|Scaffold)(
有结构 = 出现 Gd(Section|InfoCard|InfoCardRow|LinkRow|SubBar)(
```

9.54 的实数：**62 个页面有外壳**；其中**没有统一结构**的 18 个按行数排：

| 行数 | 文件 | 判断 |
| --- | --- | --- |
| 6365 | `ui/AiChatScreen.kt` | 自己的聊天布局，**不套** GdSection |
| 1390 | `ui/GrabScreen.kt` | 抢课页，卡片化候选 **P0** |
| 1004 | `ui/TimetableScreen.kt` | 课表格子，结构特殊 |
| 740 | `ui/MoreScreen.kt` | 已按协议分组，行是 `GdLinkRow` 风格 |
| 487 | `ui/StatsScreen.kt` | 统计页，卡片化候选 **P1** |
| 469 | `ui/RemindersScreen.kt` | 提醒列表，卡片化候选 **P1** |
| 391 | `ui/SchoolAppsScreen.kt` | 两列网格，已是卡片 |
| 370 | `ui/AccountsScreen.kt` | 每行带头像与两颗按钮，**自绘行是合理的** |
| 315 | `ui/CampusMapScreen.kt` | 地图 + 底部条 |
| 310 | `ui/VenueBookScreen.kt` | 表单页，9.53 已换壳 |
| 281 | `ui/ReserveScreen.kt` | 表单页 |
| 235 | `ui/HuyouScreen.kt` | 表单页，9.53 已换壳 |
| 183 | `ui/XgxtNativeScreen.kt` | 原生抓取结果，行式 |
| 169 | `ui/QrScanScreen.kt` | 相机页，**不套** |
| 162 | `ui/FilePreviewScreen.kt` | 预览，**不套** |
| 139 | `ui/EmbeddedWebScreen.kt` | WebView，**不套** |
| 125 | `ui/AuditScreen.kt` | 审计列表，卡片化候选 **P2** |
| 108 | `ui/PermCheckScreen.kt` | 权限表，行式合理 |

**结论**：真正值得动的只有 **GrabScreen / StatsScreen / RemindersScreen / AuditScreen** 四个
（表单页与全屏页套 `GdSection` 反而多一层框）。下一批一批两页，改完各带深/浅两张截图。

## 三、门禁

| 项 | 结果 |
| --- | --- |
| 单测 | **4008 项 / 293 类 / 0 失败 0 错误 0 跳过** |
| lint | **5 error / 559 warning**（持平） |
| APK | **28,311,308 字节**，SHA256 `AE7D5EC2…54BC6E` |

## 四、没做的

- 上面四个候选页**一页都没动**：这批只做球，是因为它同时影响三页，且不需要逐页截图对照，风险最低。
- 球的**系统覆盖层模式**（`FloatingBallService`，全局悬浮）没跟着改：那是另一个 View，得单独加 `ValueAnimator`；
  两种模式行为不一致这件事记在这里，别当成已完成。

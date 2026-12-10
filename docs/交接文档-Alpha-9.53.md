# 工大小助手 Alpha 9.53 交接文档

日期：2026-12-10　版本：**Alpha 9.53 / versionCode 539**

用户 m09698 让我把「90 多个旧页逐页重排」继续推。**先盘了一次账，结论和预期不一样**，
这一批把真正缺的东西补齐，并把盘点方法写下来，免得下一批再从零数一遍。

## 一、盘点：全工程到底有多少页没套统一外壳

判据不是「文件里有没有 `GdPage`」，而是**这个页面有没有用自己的顶栏**：

```
有外壳（GdPage / GdBackPage / GdTabPage）：63 个 @Composable *Screen
没外壳：4 个
  ui/CallScreen.kt            27K  通话页，**故意不套**（全屏取景 + 自己的挂断按钮）
  ui/PermissionIntroScreen.kt  7K  首次权限引导，**故意不套**（一屏一卡，没有"返回"）
  ui/VenueBookScreen.kt       12K  ← 本批迁
  ui/HuyouScreen.kt           10K  ← 本批迁
```

所以「90 多个」是 `ui/` 下的**文件数**，不是页面数：多数文件里是工具、组件、文案表，
真正带 `Scaffold` + `TopAppBar` 的只有 4 个。剩下的差异不在外壳，而在**页面内容的结构**
（卡片化、分节、行高），那是设计活，不是机械替换。

## 二、这一批改了什么

| 页面 | 改法 |
| --- | --- |
| 狐友刷浏览 `ui/HuyouScreen.kt` | 自建 `Scaffold + TopAppBar` → `GdBackPage(nav, "狐友刷浏览")`：顶栏 56dp、返回图标、状态栏/导航栏 insets 全部交给统一外壳 |
| 抢场地 `ui/VenueBookScreen.kt` | 同上，标题仍是 `VenuePreset.labelOf(itemId)` 动态值；外层 `Box`（装对话框）保留 |
| 深链 | `OpenRoute.VENUE = "venue"` + `RootViewModel.openRoute` 一支 → `Route.VenueBook`。这条是给验证用的，也顺带让脚本/通知能直接落到这页 |

改完两页的**内容区一行没动**，只换了外壳 —— 所以这一批的风险面只有顶栏与 insets。

## 三、怎么验的（都在这台模拟器上）

- `_work/shots_dark/22_huyou.png`：深色下狐友页，顶栏深海军蓝、标题与返回对齐；
- `_work/shots_dark/24_huyou_light.png`：浅色下同一页，品牌蓝顶栏、内容留白与别页一致；
- `_work/shots_dark/23_venue.png`：深色下「乒乓球馆」，标题取自预设、返回可点；
- 进页方式：`adb shell am start -n com.haut.assistant/.MainActivity --es com.haut.assistant.extra.ROUTE venue`
  （这条深链本批才通，之前只能从「校园」页里翻分组）。

## 四、门禁

| 项 | 结果 |
| --- | --- |
| 单测 | **4008 项 / 293 类 / 0 失败 0 错误 0 跳过** |
| lint | **5 error / 559 warning**（持平，无新增） |
| APK | **28,311,308 字节**，SHA256 `76A02B9E…2BD242` |

## 五、下一批该干什么（按收益排，不再是"逐页换壳"）

1. **内容结构统一**：把高频页的「裸行」改成 `GdCard` / `GdSection`。候选（都按访问频次挑）：
   成绩查询、全部课程、图书馆座位、校园跑、签到、消息中心。
2. **课表窄屏列宽**：50dp 一格、课名竖排断字，动之前先跑「七列 / 单双周 / 跨节次」那组测试。
3. **悬浮球遮挡**：它在「我的」「狐友」「抢场地」三页都压住了表单标题（截图里看得很清楚）。
   建议做「静止 4 秒后半透明 0.55、一碰就恢复」，比挪位置稳（挪了还会挡别的）。
4. 设置页剩下四个分类的深色逐页复核。

## 六、没做的

- 63 个已统一外壳的页面**没有逐页重排内容**：那是 63 次设计判断，一批做不完，也不该在没截图对照的情况下批量改。
- `CallScreen` / `PermissionIntroScreen` 保持原样（全屏场景，套外壳反而多一层顶栏）。

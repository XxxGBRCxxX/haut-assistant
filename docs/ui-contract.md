# 工大小助手 · 界面层交接约定（写页面前必读）

> 这份文件是给**并行写页面的子代理**看的。读完就知道：有哪些现成的零件、
> 页面函数长什么样、哪些坑一定不能踩。**看完不要改这份文件。**

## 一、工程位置与验证方式

工程根：`D:\DeepSeek Works\haut-assistant`（Gradle 8.13 / AGP 8.13.0 / Kotlin 2.0.21 / Compose BOM 2024.09.00）。
主源码根：`app\src\main\java\com\haut\assistant\`。

**你不能跑 shell**（pwsh 会被拒），所以**写完不要试图编译**。主控会统一编译并把
`e: ...` 原文发回来给你改。你唯一要做的是把代码写得尽量对：**每个 import 都要真的用得上**，
**每个 API 都要去读源码确认签名**，不要凭记忆写。

## 二、页面函数长什么样

`ui\Shell.kt` 里的 `ScreenHost` 已经把全部路由接到具体函数上（含第六批的图书馆三页）。
**下面这份清单是与 `Shell.kt` 逐字吻合的签名，照抄，不要自己改参数**：

```kotlin
@Composable fun ProfileScreen(vm: RootViewModel)                    // 个人主页（一级 Tab，无返回箭头）
@Composable fun TimetableScreen(vm: RootViewModel)                  // 课表（一级 Tab）
@Composable fun GrabScreen(vm: RootViewModel)                       // 抢课（一级 Tab）
@Composable fun MoreScreen(vm: RootViewModel, onThemeChanged: () -> Unit)
@Composable fun GradesScreen(vm: RootViewModel)
@Composable fun InfoListScreen(vm: RootViewModel)
@Composable fun InfoDetailScreen(vm: RootViewModel, r: Route.InfoDetail)
@Composable fun CourseDetailScreen(vm: RootViewModel, r: Route.CourseDetail)
@Composable fun CourseEditScreen(vm: RootViewModel, r: Route.CourseEdit)
@Composable fun TimeRuleScreen(vm: RootViewModel)
@Composable fun CourseTimeScreen(vm: RootViewModel, r: Route.CourseTime)
@Composable fun RemindersScreen(vm: RootViewModel)
@Composable fun GrabTasksScreen(vm: RootViewModel)
@Composable fun GrabRulesScreen(vm: RootViewModel)
@Composable fun AccountsScreen(vm: RootViewModel)
@Composable fun LoginScreen(vm: RootViewModel)
@Composable fun SettingsScreen(vm: RootViewModel, onThemeChanged: () -> Unit)
@Composable fun ThemeScreen(vm: RootViewModel, onThemeChanged: () -> Unit)
@Composable fun AboutScreen(vm: RootViewModel)
@Composable fun LibHomeScreen(vm: RootViewModel)                     // 图书馆（一级 Tab，第六批）
@Composable fun LibDetailScreen(vm: RootViewModel, r: Route.LibDetail)   // 书目详情（bibId + title）
@Composable fun LibLoginScreen(vm: RootViewModel)                    // 两个系统的登录页
```

带路由参数的页面**接整个 Route 对象**（`r.courseId` / `r.key` / `r.title` / `r.path`），
不接散开的 `Long`/`String` —— 这样路由里加字段时页面签名不用跟着改。

**不要改 `Shell.kt` 的 `ScreenHost`，也不要改 `ui\Nav.kt` 的 `Route`**（那是共享文件，主控改）。
你写完页面之后告诉主控「哪一页好了」，主控把 `Shell.kt` 指过去。

占位实现在 `ui\TodoScreens.kt`。**你写完哪一页，就把那个函数从 `TodoScreens.kt` 里删掉**
（只删你这一页那一对 `@Composable fun Xxx(...) { TodoScreen(...) }`，别动别人的）。
如果两个代理同时改这个文件会打架 —— 所以**你只删自己那一页**，其余原样留着。

## 三、现成的零件（用这些，不要自己再造）

### 页面骨架 `ui\common\GdUi.kt`
```kotlin
GdPage(title, onBack: (() -> Unit)?, actions = {}, floatingActionButton = {}, content: @Composable (PaddingValues) -> Unit)
GdBackPage(nav, title, actions = {}, content)     // 返回箭头 = nav.back()，二级页用这个
GdLoading(note = "正在加载")
GdError(message, retry: (() -> Unit)? = null)     // retry 传 null 就不画重试按钮
GdEmpty(title, hint = "", action = { ... })
GdField(label, value)                              // 一行「标签 值」
GdSection(title)
```
一级 Tab 页（个人主页 / 课表 / 抢课 / 图书馆 / 更多）**不画返回箭头**，用 `GdPage(title, onBack = null)`。

`GdPage` / `GdBackPage` 的顶栏是**品牌渐变**（`#1e40af → #3b82f6` 的 135°，白色标题与白色图标，
深浅色模式都用同一条渐变），见 `ui\common\GdUi.kt` 里的 `barBrush`；
色值唯一来源是 `ui\theme\Theme.kt` 的 `BrandDeep` / `BrandBright`（与 `res\values\colors.xml` 的两个品牌色同值）。

### 导航 `ui\Nav.kt`
```kotlin
vm.nav.current: Route          // 当前页（读了会自动重组）
vm.nav.push(route)             // 压栈；与栈顶相同时忽略
vm.nav.back(): Boolean         // 退栈；false = 已经在根页
vm.nav.switchTab(tab: Route.Tab)   // 切一级 Tab，会清掉二级页
val Route.Grades / Timetable / Grab / More / Home / Login / Settings / Theme / About /
    TimeRulePage / Reminders / GrabTasks / GrabRules / Accounts / InfoList /
    Lib / LibLogin            // Lib 是一级 Tab（第六批），LibLogin 是图书馆那条线的登录页
Route.InfoDetail(key, title, path) / Route.CourseDetail(courseId) / Route.CourseEdit(courseId) / Route.CourseTime(courseId) /
    Route.LibDetail(bibId, title)
```

### 全局状态 `ui\RootViewModel.kt`（参数名就是 `vm`）
```kotlin
vm.ui.accountId: Long        // 0 = 没有账号
vm.ui.studentNo: String
vm.ui.accountName: String     // 昵称优先，没有就是学号
vm.ui.avatarPath: String      // 本地头像文件路径，可能是空串
vm.ui.loggedIn: Boolean       // true = 会话确实被服务端认过
vm.ui.loggingIn: Boolean
vm.ui.loginError: String
vm.ui.semester: Semester
vm.ui.week: Int               // 0 = 还没设置
vm.ui.timeRule: TimeEngine.TimeRule

vm.repo: AppRepository        // 数据层门面
vm.sessions: SessionStore     // vm.sessions.current(): SessionStore.Session?
vm.login(no, pwd) { ok, msg -> }        // 注意：带一个尾 lambda
vm.logout()
vm.switchAccount(id) { ok -> }
vm.setSemester(semester) / vm.setWeek(n) / vm.setTimeRule(rule)
vm.refreshAccount()
vm.savedPassword(accountId): String?
vm.markLoggedIn()             // 业务请求成功之后调
vm.onNeedLogin(hint)          // 被判 NeedLogin 之后调
```

### 数据层 `data\repo\`（`vm.repo.xxx`）
```kotlin
vm.repo.accounts.observeAll(): Flow<List<AccountEntity>>   // 也有 all() / byId(id) / byNo(no, host)
vm.repo.accounts.setAvatar(id, path) / setRealName(id, name) / touchLogin(id) / delete(ctx, id)
vm.repo.timetable.observeCourses(accountId): Flow<List<Course>>
vm.repo.timetable.courses(accountId): List<Course>
vm.repo.timetable.coursesIn(accountId, semester): List<Course>
vm.repo.timetable.course(accountId, courseId): Course?
vm.repo.timetable.upsert(course, accountId): Long
vm.repo.timetable.delete(courseId)
vm.repo.timetable.replaceRemote(accountId, courses, semester)
vm.repo.timetable.setRemind(courseId, enabled, minutes) / setColor(id, argb) / setOverride(id, ov) / setNote(id, text)
vm.repo.timetable.findConflicts(ctx, accountId, week: Int?): List<TimeEngine.Conflict>
vm.repo.grades.xxx / vm.repo.info.xxx / vm.repo.grab.xxx   // 去读源码确认
```
领域模型在 `data\model\Models.kt`（`Course` / `CourseSection` / `Semester` / `Weekday`）
与 `data\model\Grades.kt`（`Grade` / `InfoPage` / `WarnLevel`）。
时间引擎在 `core\time\TimeEngine.kt`、`core\time\WeekParser.kt`。

### 网络层 `net\api\`
`TimetableApi` / `GradeApi` / `InfoApi` / `GrabApi` / `LoginApi` / `ZfJson`，以及
`net\AccountCookieJar.kt`、`net\SessionStore.kt`、`net\ZfHttp.kt`、`net\NetResult.kt`。
`NetResult` 是 `Ok(data)` / `NeedLogin(hint)` / `Rejected(code, message)` / `Failed(message, cause)`。
**任何业务请求回 `NeedLogin` 都要 `vm.onNeedLogin(hint)` 并把人引到 `Route.Login`。**

### 图书馆那条线 `lib\`（第六批，与教务完全分家）
```kotlin
LibHttp / LibSession / LibClients / LibCas    // 两个域各自的 HTTP 与登录（自带 CookieJar）
OpacApi / OpacJson / OpacQuery                // 书目（libspace）：检索 / 详情 / 委托预约
WslibApi / SeatJson / SeatPick / SeatWindow   // 智慧空间（wslib）：楼层 / 区域 / 座位 / 研讨间
LibText                                        // 界面文案的唯一出口（说明句不许带冒号）
QrImage                                        // 电子版二维码（自己画，不引依赖）
```
图书馆的 Cookie 与教务的 `AccountCookieJar` **必须是两套**（同一个 jar 里放第二个域会把
教务会话顶掉）；`NetResult` 那套分支照用，但**成败只认回包里的 `code`，不认 HTTP 状态**
（平台拒了预约也回 200）。

「登上了」有两条硬判据（`LibCas.landed`）：终点 host 是图书馆（`LibCas.isLibHost`，**不许 `contains`**
—— 统一认证页的 `service=` 里就写着图书馆域名）**且** `LibHttp.hasHostCookies(LibHttp.DOMAIN_OPAC)`
为真（真登录会发 `meta-opac.session`）；只用「罐里有没有 Cookie」会把统一认证 `mapp` 的当作图书馆的
（真账号上出现过「写着已登录、一点委托 401」）。`OpacApi.hasSession()` 就是这条判据。

委托预约前先看 `OpacJson.PregCandidate.canRequest`（图书馆 `item_copies` 回包里每册一个；
`0 === canRequest ? 不可请求 : 可请求`，原因是同册的 `remark`，实测 `META-403254: 系统未开通预约服务`），
不能委托时**一条都不提交**，把那句原话照实说出来（`LibText.requestBlocked`）。

### 图书馆的层级与提醒（第七批）
```kotlin
LibNav                          // 纯逻辑：SMART = 0 / SEARCH = 1 / BOOK = 2、openSub / saneSub / back
vm.libUp()                      // 返回键：先逐级退回子页，退到底才离开图书馆
vm.libOpenSub(sub: Int)         // 换子页（换的时候把「预约」里那两层收掉）
vm.libEnterFrom(tab: Route.Tab) // 从底部栏点进图书馆之前，先记下当时停在哪一格
SeatReminder / SeatReminderReceiver             // 座位提前 N 分钟提醒（账本 + 闹钟 + 通知）
```
- 图书馆是**多级导航**：在图书馆里**不画底部 Tab**、顶栏给返回箭头、`Route.Lib` 的子页 index
  存在 `UiState.libSub`（连同 `libMine` / `libRooms`）里而**不进返回栈**，返回键先退子页。
- 座位预约的提交**必须** `WslibApi.CHANNEL = "1001"` 且时间过 `SeatWindow.exact`（补秒），
  少一个条件服务器回 `code 500`（HTTP 仍是 200）。
- 座位提醒**自己的账本**是偏好 `gongda_seat_reminders`（`items` / `pending_codes` / `ahead`），
  绝不与课前提醒的 `gongda_reminders` 混用；渠道 id 是 `gongda_seat`（只追加，不改既有 id）。
- 折叠块统一用 `LibFold(title, open, onToggle, sub) { … }`，**内容层必须是 `Column`**；chips 行用 `LibChips`。

## 四、网络请求的固定写法（会写很多次）

```kotlin
val session = vm.sessions.current()
if (session == null) { /* 没账号：显示「先登录」并给一个去 Route.Login 的按钮 */ return@... }
LaunchedEffect(refreshKey) {
    state = Loading
    when (val r = withContext(Dispatchers.IO) { TimetableApi(session).fetch(vm.ui.semester) }) {
        is NetResult.Ok -> { vm.markLoggedIn(); state = Done(r.data) }
        is NetResult.NeedLogin -> { vm.onNeedLogin(r.hint); state = Need }
        is NetResult.Rejected -> state = Error(r.message)
        is NetResult.Failed -> state = Error(r.message)
    }
}
```

## 五、硬性约定（违反会被主控打回）

1. **Kotlin 字符串字面量里不许出现半角双引号字符**。要引号写中文引号「」。
2. **注释里不许出现 `/*` 两字符序列**，也不要写 `image/*`（Kotlin 块注释可嵌套，会吃掉后面的代码）。
3. **不用通配 import**；不要有未使用的 import。
4. **失败路径必须说失败**：不许把服务端拒绝说成断网；不许拿空列表冒充「真的没有」。
   拿不到数据时给的是 `GdError(原文)`，不是 `GdEmpty`。
5. **界面里不许出现占位假数据**（不许拿假课程/假成绩撑版面）。没数据就显示空状态。
6. **`is NetResult.Ok` 分支里 `r.data` 是 `Any`**（Kotlin 的 `is` 检查不细化泛型实参）。
   要么用 `net\NetMap.kt` 的 `mapOk`，要么写 `(r as NetResult.Ok<T>).data`。
7. 日期/时间格式化用手写的 `String.format(Locale.US, ...)` 或现有工具，**不要引新依赖**。
8. **不要新增 Gradle 依赖**。要用的库都已经在 `app\build.gradle` 里了。

## 六、写测试的约定（只对你负责的纯逻辑部分）

纯逻辑（不接受 Composable、不碰 Android API）放在**独立文件**里并写 JVM 单测，
测试文件放 `app\src\test\java\com\haut\assistant\...`，用 JUnit4（`@Test` / `assertEquals`）。
**测试里不许用 `org.junit.Assert.assertThrows` 之外的 JUnit5 API**，也不许用 mock 框架。
已有单测参考：`app\src\test\java\com\haut\assistant\data\repo\GpaStatTest.kt`。

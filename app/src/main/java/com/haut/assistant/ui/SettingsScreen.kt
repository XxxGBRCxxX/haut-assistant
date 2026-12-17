package com.haut.assistant.ui

import com.haut.assistant.BuildConfig
import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.GroupInvite
import com.haut.assistant.assistant.BookAlarm
import com.haut.assistant.assistant.BookWatch
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.repo.GradeCheck
import com.haut.assistant.exam.ExamCheck
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdLinkRow
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.common.GdSwitch
import com.haut.assistant.ui.common.GdSwitchRow
import com.haut.assistant.ui.common.PageScrollHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置页：设置类功能**唯一**的入口汇总页。
 *
 * ## 这一页只做客，不做主
 * 每一行要么是把人送到真正的设置页（主题、上课时间、抢课设置…），要么是一个
 * 就地生效的开关（动态取色）。判断逻辑、校验、写入都留在各自那一页 ——
 * 设置页里再实现一遍「时间规则怎么算」迟早会和课表页算出两个答案。
 *
 * ## 一个功能只留一个入口
 * 「上课时间」「课前提醒」「主题」「关于」都只在这一页留入口（原来「更多」页
 * 也各有一行，已删）。合并的时候**不留空行、也不写「已移到设置」这种占位**：
 * 同一件事被两行指向，用户只会猜哪个是真的。真需要指路，就在被删的那一页写一句，
 * 且全页只写一次。
 *
 * ## 账号那几项搬去了「更多 → 账号」（2026-10-16）
 * 用户 m19225 要的是「把设置页面的当前账号、账号管理、登录凭据、退出登录、记住密码、
 * 自动登录等移动到账号页面中」，所以原来这一页开头的「账号」与「登录与安全」两段
 * **整段搬走**（连状态、连弹窗），现在归「更多」页的账号那一格（`ui/MoreScreen.kt`
 * 的 `AccountsPane`）。这一页**一行都不留**：同一件事两处能改就等于自相矛盾。
 *
 * 搬完之后 `Route.Accounts`（账号管理）与 `Route.CookiePage`（登录凭据）这两个名字
 * 就只剩账号那一格在用了 —— `AboutTextTest` 里那两条按「设置页与更多页合起来不许
 * 重复」写的断言因此**跟着改了**：两个去处从「必须留在设置页」的名单里摘出来，
 * 改成「只许出现在更多页的账号那一格里」。改的理由与逐行改动写在那一份测试的注释里。
 *
 * ⚠️ 别把这两行再摆回本页：那样两页就各有一个入口了。
 *
 * ## 每条说明最多两句
 * 客户端层面的解释只留「这是什么 / 数据从哪来 / 存不存本机 / 怎么用」；
 * 一句话说不完的说明，就是还没想清楚。
 *
 * ## 偏好只读一次
 * [Prefs] 的读写都是同步的（`apply()` 写进去，同进程立刻读得到），但**每一帧去读一遍
 * 偏好没有任何意义**：`SharedPreferences` 首次读要读盘，重组成百次就是上百次无谓调用。
 * 所以初值在 `remember` 里读一次，之后由 `mutableStateOf` 记着；改的时候两处一起写。
 *
 * ## 主题变了必须回调 [onThemeChanged]
 * 主题模式与动态取色都记在偏好里，而真正决定深浅色的是 `MainActivity` 里那层
 * `GongdaTheme`。这一页不重组那层，所以**写完之后必须回调一次**，否则出现
 * 「开关拨了、界面没变」，要退到桌面再进来才生效。
 *
 * @param onThemeChanged 主题偏好真的写完之后调一次（`MainActivity.reloadTheme`）。
 */
@Composable
fun SettingsScreen(
    vm: RootViewModel,
    onThemeChanged: () -> Unit,
    /**
     * 左上角那颗返回按什么。
     *
     * **默认 null = 走 `nav.back()`**（弹掉当前路由）。
     * 被「更多」页当子格嵌进来时要传别的 —— 切格是页内移动，
     * 返回该回「功能」格，而不是把整个「更多」页弹掉。
     */
    onBack: (() -> Unit)? = null,
    /**
     * 只看某一个分类（2026-12-10 拆页）。
     *
     * `null` = 分类总览（九张卡）；非 null = 只画那一段，见 [Route.SettingsCat]。
     */
    cat: String? = null,
    root: Boolean = false,
) {
    val ctx = LocalContext.current
    // 初值读一次；只有这一项在本页会被改，所以它是 state，别的用 remember 存值就够
    var dynamic by remember { mutableStateOf(Prefs.dynamicColor(ctx)) }
    // 悬浮导航栏（2026-12-10，参考明途助手）：开着时底部主栏换成浮在内容上方的一颗胶囊
    var floatNavOn by remember { mutableStateOf(Prefs.floatNav(ctx)) }
    // 课表页要不要把课间休息画出来（默认 true）。它只影响课表的画法，与主题无关。
    var showBreaks by remember { mutableStateOf(Prefs.showBreaks(ctx)) }
    // 每天自动检查考试安排、有新安排就通知（默认 true，见 exam/ExamCheck）
    var examNotify by remember { mutableStateOf(Prefs.examNotify(ctx)) }
    // 到点没来就取消预约的分钟数：0 = 关着（默认），可选 5/10/30（见 assistant/BookWatch）
    var autoCancel by remember { mutableStateOf(Prefs.autoCancelMinutes(ctx)) }
    // 「记住教务密码」与「掉线后自动登录」两个开关的状态在「更多 → 账号」那一格里
    // （`ui/MoreScreen.kt` 的 AccountsPane），本页不再读、也不再写它们。
    // 校外走 WebVPN（默认开；只管「直连确实没走通时允不允许改走代理」）
    var webVpn by remember { mutableStateOf(Prefs.webVpnEnabled(ctx)) }
    // 「现在检查一次」那一行的状态：正在跑 / 上一次的结果文字 / 上次检查时刻
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var checkNote by remember { mutableStateOf("") }
    var examCheckedAt by remember { mutableStateOf(Prefs.examCheckedAt(ctx, Prefs.curAccountId(ctx))) }
    // 每天自动看一次成绩、有新成绩就通知（默认 true，见 data/repo/GradeCheck）
    var gradeNotify by remember { mutableStateOf(Prefs.gradeNotify(ctx)) }
    var gradeChecking by remember { mutableStateOf(false) }
    var gradeNote by remember { mutableStateOf("") }
    val themeMode = remember { Prefs.themeMode(ctx) }

    val rule = vm.ui.timeRule

    val backAction: (() -> Unit)? = if (root) null else {
        if (onBack != null) onBack else ({ vm.nav.back(); Unit })
    }
    GdPage(title = cat?.let { settingsCatTitle(it) } ?: "设置", onBack = backAction) { inner ->
        // 这一页很长（课表 / 抢课 / 外观 / 通知 / 图书馆 / 其他 / 关于）。「账号」与
        // 「登录与安全」两段 2026-10-16 搬去了「更多 → 账号」，见类头。
        // 这一层按页存档：从「更多」那一格切走再回来，滚到哪儿还在。
        PageScrollHost("设置:" + (cat ?: "hub")) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(inner)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                // 分类总览（2026-12-10）：九张卡，点哪张只看那一段。
                if (cat == null) {
                    SettingsHub(onOpen = { vm.nav.push(Route.SettingsCat(it)) })
                }

                // ---------------------------------------------------------- 课表
                if (cat == "timetable") {
                // 分类标题由顶栏显示（2026-12-10 拆页），这里不再重复一行
                GdInfoCard {
                    GdLinkRow(title = "上课时间") { vm.nav.push(Route.TimeRulePage) }
                    GdLinkRow(title = "课前提醒") { vm.nav.push(Route.Reminders) }
                }
                // 摘要照抄规则本身（核对「我设的生效了没有」）；数值不合法时同一处点出问题。
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (rule.sane) {
                        timeRuleSummary(rule)
                    } else {
                        timeRuleSummary(rule) + "\n数值不合法，课表算出来的时间可能是错的，去「上课时间」里改一下。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (rule.sane) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
    
                // 课间休息要不要画在课表上。**只影响画法，不改时间规则**：
                // 关掉之后课表上只剩节次与上下课时间，5 分钟小课间 / 20 分钟大课间不再单独画一格。
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("显示课间休息", style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "打开后课表把 5 分钟小课间、20 分钟大课间单独画一格；关掉只显示节次。" +
                                "上课时间本身不会被改。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    GdSwitch(
                        checked = showBreaks,
                        onCheckedChange = { on ->
                            showBreaks = on
                            // 只影响课表怎么画，不动主题，所以**不调 onThemeChanged**
                            Prefs.setShowBreaks(ctx, on)
                        }
                    )
                }
    
                }

                // ---------------------------------------------------------- 抢课
                // 两行包一张卡：与上面「课表」那一节的形状一致（原来两行裸摆，
                // 更下面「通知」那两行又在卡里，同一页里两套形状看着像两页）。
                if (!BuildConfig.BETA_BUILD && cat == "grab") {
                // 分类标题由顶栏显示（2026-12-10 拆页），这里不再重复一行
                GdInfoCard {
                    GdLinkRow(title = "抢课设置") { vm.nav.push(Route.GrabRules) }
                    GdLinkRow(title = "抢课任务") { vm.nav.push(Route.GrabTasks) }
                }
    
                }

                // ---------------------------------------------------------- 工大 AI 与悬浮窗
                // 2026-11-30 用户要求：「软件 AI 的设置全放到全局设置」。
                // 这里只放最常用的两个开关，模式/档位/授权/无障碍/能力自检在 AI 页右上角那颗齿轮里。
                if (cat == "ai") {
                // 分类标题由顶栏显示（2026-12-10 拆页），这里不再重复一行
                GdInfoCard {
                    var ballOn by androidx.compose.runtime.remember {
                        androidx.compose.runtime.mutableStateOf(Prefs.floatingBallOn(ctx))
                    }
                    // 悬浮球显示范围（2026-12-01 用户要求）：默认只在本软件内
                    var ballScope by androidx.compose.runtime.remember {
                        androidx.compose.runtime.mutableStateOf(Prefs.ballScope(ctx))
                    }
                    GdSwitchRow(
                        label = "悬浮球显示范围",
                        description = if (ballScope == Prefs.BALL_SCOPE_GLOBAL)
                            "全局：退到别的应用上也看得见（要「显示在其他应用上层」权限 + 常驻通知）。"
                        else "仅软件内：只在本应用里显示，退出就没了，不需要任何权限（默认）。",
                        checked = ballScope == Prefs.BALL_SCOPE_GLOBAL,
                        onCheckedChange = { on ->
                            if (on && !com.haut.assistant.floatball.FloatingBallService.canOverlay(ctx)) {
                                runCatching {
                                    ctx.startActivity(
                                        com.haut.assistant.floatball.FloatingBallService.permissionIntent(ctx)
                                    )
                                }
                            } else {
                                val v = if (on) Prefs.BALL_SCOPE_GLOBAL else Prefs.BALL_SCOPE_INAPP
                                Prefs.setBallScope(ctx, v)
                                ballScope = v
                                runCatching {
                                    if (on) com.haut.assistant.floatball.FloatingBallService.start(ctx)
                                    else com.haut.assistant.floatball.FloatingBallService.stop(ctx)
                                }
                            }
                        }
                    )
                    GdSwitchRow(
                        label = "软件内 AI 悬浮球",
                        description = "开着时任何页面右侧都有一个球，点一下直接问（默认开）。",
                        checked = ballOn,
                        onCheckedChange = { on ->
                            ballOn = on
                            Prefs.setFloatingBallOn(ctx, on)
                        }
                    )
                    var shellOn by androidx.compose.runtime.remember {
                        androidx.compose.runtime.mutableStateOf(Prefs.agentShellOn(ctx))
                    }
                    GdSwitchRow(
                        label = "允许 AI 执行 sh 脚本",
                        description = "只跑白名单命令（ls/cat/echo/grep 等），碰不到工作区与系统设置。",
                        checked = shellOn,
                        onCheckedChange = { on -> shellOn = on; Prefs.setAgentShellOn(ctx, on) }
                    )
                    // 写入类工具的审批门（2026-12-14）：默认开着，AI 改东西之前先问一句
                    var askWrite by androidx.compose.runtime.remember {
                        androidx.compose.runtime.mutableStateOf(
                            com.haut.assistant.ai.Approval.askEnabled(ctx)
                        )
                    }
                    GdSwitchRow(
                        label = "AI 改东西前先问我",
                        description = if (askWrite)
                            "写文件、跑脚本这类会留下改动的工具，执行前弹一次窗：允许一次 / 本会话 / 永久 / 拒绝。"
                        else "现在不问就执行（只在你自己盯着屏幕、想让它连着干的时候关掉）。",
                        checked = askWrite,
                        onCheckedChange = { on ->
                            askWrite = on
                            com.haut.assistant.ai.Approval.setAskEnabled(ctx, on)
                        }
                    )
                    // AI 步骤浮窗（2026-12-01 用户要求）：AI 在别的应用里干活时也要看得见进度。
                    // 没「显示在其他应用上层」权限时它会自己退场（不硬画），所以这一行要把话说全。
                    var hudOn by androidx.compose.runtime.remember {
                        androidx.compose.runtime.mutableStateOf(Prefs.agentHudOn(ctx))
                    }
                    GdSwitchRow(
                        label = "AI 步骤浮窗",
                        description = if (!com.haut.assistant.service.AgentHudService.canOverlay(ctx))
                            "开着也画不出来：还没给「显示在其他应用上层」权限，点这一行去系统里授权。" +
                                "（页内那条轨迹不受影响，一直都有。）"
                        else "AI 干活时在屏幕顶部显示第几步、在点什么、在想什么；做完几秒后自己收起来。",
                        checked = hudOn,
                        onCheckedChange = { on ->
                            hudOn = on
                            Prefs.setAgentHudOn(ctx, on)
                            if (!on) com.haut.assistant.service.AgentHudService.stop(ctx)
                            if (on && !com.haut.assistant.service.AgentHudService.canOverlay(ctx)) {
                                runCatching {
                                    ctx.startActivity(
                                        com.haut.assistant.service.AgentHudService.permissionIntent(ctx)
                                    )
                                }
                            }
                        }
                    )
                    GdLinkRow(
                        title = "工大 AI",
                        value = "模式 / 三档权限 / 免授权 / 无障碍自检",
                        onClick = { vm.nav.switchTab(Route.AiChat) }
                    )
                }

                }

                // ---------------------------------------------------------- 外观
                // 「主题」那一行与「动态取色」那个开关是同一件事（换成什么样），
                // 所以也收进一张卡、开关走共用的 GdSwitchRow（56dp 起，与链接行等高）。
                if (cat == "look") {
                // 分类标题由顶栏显示（2026-12-10 拆页），这里不再重复一行
                GdInfoCard {
                    GdLinkRow(title = "主题", value = themeModeLabel(themeMode)) { vm.nav.push(Route.Theme) }
                    // 动态取色：Android 12 以下系统没有这套取色能力，拨了也不会变
                    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    GdSwitchRow(
                        label = "动态取色",
                        description = if (supportsDynamic) {
                            "打开后配色跟着系统壁纸取色（Material You），只有 Android 12 及以上看得出来。"
                        } else {
                            "系统没有提供取色能力（要 Android 12 及以上），这一项用不了。"
                        },
                        checked = dynamic,
                        onCheckedChange = { on ->
                            dynamic = on
                            Prefs.setDynamicColor(ctx, on)
                            // 主题真的变了：必须让 MainActivity 重新读一次偏好并重组
                            onThemeChanged()
                        },
                        // Android 12 以下系统没有这套取色能力：这一行照画、拨不动（说明里写了原因）
                        enabled = supportsDynamic
                    )
                    GdSwitchRow(
                        label = "悬浮导航栏",
                        description = "打开后底部那条栏不再占位置，改成浮在内容上方的一颗小胶囊；" +
                            "省下最下面那一条给内容，手指也不用伸到屏幕最底边。",
                        checked = floatNavOn,
                        onCheckedChange = { on ->
                            floatNavOn = on
                            Prefs.setFloatNav(ctx, on)
                            // Shell 读的是这个对象（跨页状态不能用 remember 传）
                            FloatNavPref.on = on
                        }
                    )
                }
    
                }

                // ---------------------------------------------------------- 通知
                // 「权限说明」那一页第一次启动时会自己弹一次；之后想再看一遍（或者去系统设置里
                // 补授权之前想确认一下我们到底要什么）就得从这一页进 —— 上一批做那一页时，
                // 它其实没有入口，路是死的。
                if (cat == "notify") {
                // 分类标题由顶栏显示（2026-12-10 拆页），这里不再重复一行
                GdInfoCard {
                    GdLinkRow(title = "权限说明") { vm.nav.push(Route.Permissions) }
                }
    
                // 每天查一次教务的考试安排，多出来的那几条发通知（见 exam/ExamCheck）。
                // 关掉只是「不查也不通知」，已经记下的指纹留着 —— 再打开时不会把老考试当成新的报一遍。
                Spacer(Modifier.height(8.dp))
                GdInfoCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("有新考试就通知", style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "每天自动看一次教务里的「考试安排」，比昨天多出来的那几条发通知。" +
                                    "第一次检查只记下来、不通知（不然装完就会被已有的考试刷一遍屏幕）。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        GdSwitch(
                            checked = examNotify,
                            onCheckedChange = { on ->
                                examNotify = on
                                Prefs.setExamNotify(ctx, on)
                            }
                        )
                    }
                    // 「到底查没查」必须看得见：不然用户只会看到「一直没通知」，
                    // 分不清是没有新考试、还是这件事根本没跑（见 exam/ExamCheck 的三条规矩）。
                    Spacer(Modifier.height(6.dp))
                    val examAccountId = Prefs.curAccountId(ctx)
                    Text(
                        text = SettingsText.examCheckNote(
                            notify = examNotify,
                            checkedAt = examCheckedAt,
                            loggedIn = examAccountId > 0L
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // 「现在检查一次」：干等一天才知道有没有生效太慢，也让「这件事到底跑通没跑通」
                    // 当场就能看见 —— 结果文字就是 ExamCheck 自己那句话，不另编一套说法。
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        enabled = !checking && examNotify,
                        onClick = {
                            checking = true
                            checkNote = ""
                            scope.launch {
                                val text = withContext(Dispatchers.IO) {
                                    try {
                                        ExamCheck.checkOnce(ctx).note()
                                    } catch (e: Exception) {
                                        "检查没跑成：" + (e.message ?: e.javaClass.simpleName)
                                    }
                                }
                                checkNote = text
                                examCheckedAt = Prefs.examCheckedAt(ctx, Prefs.curAccountId(ctx))
                                checking = false
                            }
                        }
                    ) {
                        Text(if (checking) "正在查…" else "现在检查一次")
                    }
                    if (checkNote.isNotBlank()) {
                        Text(
                            text = checkNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // 每天看一次成绩，多出新成绩或者分数被改了才通知（判据与文案在 data/repo/GradeFresh，
                // 跑法在 data/repo/GradeCheck）。与考试提醒**分成两个开关**：
                // 有人只想被考试安排吵醒、不想每次出分都响一遍，两件事的用户期望不一样。
                Spacer(Modifier.height(8.dp))
                GdInfoCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("有新成绩就通知", style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "每天自动看一次教务里的成绩，比上次多出来的、或者分数被改过的发通知。" +
                                    "第一次检查只记下来、不通知（不然装完就会被已有的成绩刷一遍屏幕）。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        GdSwitch(
                            checked = gradeNotify,
                            onCheckedChange = { on ->
                                gradeNotify = on
                                Prefs.setGradeNotify(ctx, on)
                            }
                        )
                    }
                    // 「到底查没查」必须看得见：不然用户分不清「没有新成绩」和「这件事根本没跑」
                    Spacer(Modifier.height(6.dp))
                    val gradeAccountId = Prefs.curAccountId(ctx)
                    Text(
                        text = SettingsText.gradeCheckNote(
                            notify = gradeNotify,
                            checkedAt = Prefs.gradeCheckedAt(ctx, gradeAccountId),
                            loggedIn = gradeAccountId > 0L
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // 「现在检查一次」：干等一天才知道有没有生效太慢，也让「跑没跑通」当场看得见
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        enabled = !gradeChecking && gradeNotify,
                        onClick = {
                            gradeChecking = true
                            gradeNote = ""
                            scope.launch {
                                val text = withContext(Dispatchers.IO) {
                                    try {
                                        GradeCheck.checkOnce(ctx).note()
                                    } catch (e: Exception) {
                                        "检查没跑成：" + (e.message ?: e.javaClass.simpleName)
                                    }
                                }
                                gradeNote = text
                                gradeChecking = false
                            }
                        }
                    ) {
                        Text(if (gradeChecking) "正在查…" else "现在检查一次")
                    }
                    if (gradeNote.isNotBlank()) {
                        Text(
                            text = gradeNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
    
                }

                // ---------------------------------------------------------- 图书馆
                // 用户 2026-10-15 点名要的：约上座位之后，如果自己在定的分钟数之内还没到馆（还没签到），
                // 就由这台手机替他把预约取消掉。判据与文案在纯逻辑 `assistant/BookWatch.kt` 里
                // （**只取消状态明确是「已预约」的那些**，已签到/临时离开/已收场的一律不碰），
                // 闹钟由 `assistant/BookAlarm.kt` 排 —— 这一页只负责改那个分钟数并把闹钟重排一次。
                if (cat == "lib") {
                // 分类标题由顶栏显示（2026-12-10 拆页），这里不再重复一行
                GdInfoCard {
                    Text("到点没来就取消预约", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "平台的规矩是预约开始后 65 分钟内没签到就记一次违约。这里选的是「距离违约还剩多少分钟」——" +
                            "到那一刻还没签到，这台手机会替你把这条预约取消掉。已经签到、临时离开或者已经收场的记录，一个都不碰。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = autoCancel == 0,
                            onClick = {
                                autoCancel = 0
                                Prefs.setAutoCancelMinutes(ctx, 0)
                                BookAlarm.syncNow(ctx)
                            },
                            label = { Text("关着") },
                            modifier = Modifier.padding(end = 4.dp)
                        )
                        BookWatch.CHOICES.forEach { m ->
                            FilterChip(
                                selected = autoCancel == m,
                                onClick = {
                                    autoCancel = m
                                    Prefs.setAutoCancelMinutes(ctx, m)
                                    BookAlarm.syncNow(ctx)
                                },
                                label = { Text("还剩 " + m + " 分钟") },
                                modifier = Modifier.padding(end = 4.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (autoCancel == 0) {
                            "现在是关着的。平台的规矩是「开始后 65 分钟内没签到就记一次违约并收回座位」，" +
                                "打开这一档就是替你在那之前退掉，省下一次违约。"
                        } else {
                            "现在设的是「距离违约还剩 " + autoCancel + " 分钟」。约上之后这台手机会盯着这条预约，" +
                                "到那一刻还没签到就取消它，并在通知里告诉你取消的是哪一条。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
    
                // 校外走 WebVPN（2026-10-15 实测这条路是通的，记录见 `_work/lib/WEBVPN_NOTES.md`）
                GdInfoCard {
                    Text("校外走 WebVPN", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "校外直连到不了图书馆的接口（会被学校的网络准入页截住，回一页网页）。" +
                            "打开这一条之后，图书馆那两个站在直连确实没走通时才会把同一份请求交给学校的 WebVPN 转发；" +
                            "校内直连更快、也不经学校服务器，所以直连这一条路一个字都没改。" +
                            "它要先用统一身份认证登录一次（入口在「图书馆登录」那一页），票据大约能用一个小时。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GdSwitch(
                            checked = webVpn,
                            onCheckedChange = { on ->
                                webVpn = on
                                vm.lib.setWebVpnEnabled(on)
                            }
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (webVpn) "开着（直连不通才走它）" else "关着（校外只能靠直连）",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = vm.lib.webVpnStatusText(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
    
                }

                // ---------------------------------------------------------- 其他
                // 「局域网传文件」：同一个 WiFi 下的两台设备互传文件。放这一节而不是「图书馆」
                // 那一节 —— 它跟借书一点关系都没有，塞进去只会让人去图书馆里找网络功能。
                // 一页只有这一个入口（见 `ui/Nav.kt` 的 `Route.Transfer` 注释）。
                if (cat == "other") {
                // 分类标题由顶栏显示（2026-12-10 拆页），这里不再重复一行
                GdLinkRow(title = "局域网传文件") { vm.nav.push(Route.Transfer) }

                }

                // ---------------------------------------------------------- 调试
                // 排查「点了没反应」这类问题用：把每一次网络请求的收发都摆出来，
                // 能导出成文件、能直接分享（里面的 token 与手机号已打码）。
                if (cat == "debug") {
                // 分类标题由顶栏显示（2026-12-10 拆页），这里不再重复一行
                GdLinkRow(title = "日志（网络 / API / 崩溃）", value = com.haut.assistant.net.NetLog.count().toString() + " 条") {
                    vm.nav.push(Route.NetLog)
                }
    
                }

                // ---------------------------------------------------------- 关于
                // 关于页只从这一页进（更多页原来那行已删）；「分享」在关于页里。
                if (cat == "about") {
                // 分类标题由顶栏显示（2026-12-10 拆页），这里不再重复一行
                GdLinkRow(title = "关于HAUT") { vm.nav.push(Route.About) }
    
                }

                Spacer(Modifier.height(32.dp))
        }
        }
    }
}

// 原来这里有一个本页私有的 `LinkRow`（标题 + 当前值 + 箭头）。2026-10-16 起那一行挪进
// `ui/common/GdUi.kt` 叫 GdLinkRow —— 「更多 → 账号」那一格也要摆同样的行，
// 两页各留一份早晚会长歪（一边 56dp、一边 48dp）。本页的调用点全部换成 GdLinkRow。

/**
 * 设置分类总览（2026-12-10）。
 *
 * 为什么是「一行分类、点进去再看」而不是九张彩色格子：设置页的大部分改动是低频的，
 * 真正高频的只有「外观 / 通知 / 图书馆」三样 —— 把九样都做成大格子，反而把这三样淹了。
 * 一行一条、右边写当前值（能一眼看出「现在是怎么设的」），和本页原来的行样式也是同一套。
 */
@Composable
private fun SettingsHub(onOpen: (String) -> Unit) {
    val rows = listOf(
        Triple("timetable", "课表", "上课时间、课前提醒"),
        Triple("grab", "抢课", "选课季的狂点参数"),
        Triple("ai", "工大 AI", "润色、思考、工具开关"),
        Triple("look", "外观", "主题、取色、悬浮导航栏"),
        Triple("notify", "通知", "考试、签到、设备与下载提醒"),
        Triple("lib", "图书馆", "座位、研间、续借天数"),
        Triple("other", "其他", "局域网传文件等零散入口"),
        Triple("debug", "调试", "请求日志、导出"),
        Triple("about", "关于", "版本、更新日志、分享")
    )
    GdInfoCard {
        rows.forEach { (id, title, sub) ->
            GdLinkRow(title = title, value = sub) { onOpen(id) }
        }
    }
}

/** 「主题」那一行右侧显示的文字。认不出的模式按跟随系统显示（与 [Prefs] 的回落一致）。 */
private fun themeModeLabel(mode: String): String = when (mode) {
    Prefs.THEME_LIGHT -> "浅色"
    Prefs.THEME_DARK -> "深色"
    else -> "跟随系统"
}

/**
 * 当前时间规则的一句话摘要，例如
 * 「上午 08:30 / 下午 14:30 / 晚上 19:30，单节 45 分钟，课间 5 分钟，课程之间 20 分钟」。
 *
 * 摘要**照抄规则本身**，不换算成任何别的说法：这一行是给用户核对「我设的生效了没有」的，
 * 换算是课表页的事。单独指定过绝对时间的节次也要说一声，否则用户会以为自己的设置丢了。
 */
private fun timeRuleSummary(rule: TimeEngine.TimeRule): String {
    val base = "上午 ${rule.baseMorning} / 下午 ${rule.baseAfternoon} / 晚上 ${rule.baseEvening}" +
        "，单节 ${rule.durationMinutes} 分钟" +
        "，课间 ${rule.breakInCourse} 分钟" +
        "，课程之间 ${rule.breakBetweenCourses} 分钟"
    if (rule.fixedSlots.isEmpty()) return base
    return base + "；另有 ${rule.fixedSlots.size} 个节次单独指定了时间"
}

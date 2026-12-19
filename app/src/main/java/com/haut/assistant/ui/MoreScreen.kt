package com.haut.assistant.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Grade
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.LocalLaundryService
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.haut.assistant.campus.StudyLinks
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.haut.assistant.BuildConfig
import com.haut.assistant.ui.theme.GdContentMaxWidth
import com.haut.assistant.ui.theme.GdRadius
import com.haut.assistant.ui.theme.GdSpace
import com.haut.assistant.MainActivity
import com.haut.assistant.data.db.GrabTaskEntity
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.ui.common.GdField
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdLinkRow
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.common.GdSwitchRow
import com.haut.assistant.ui.common.PageScrollHost
import kotlin.math.abs
import com.haut.assistant.ui.common.gdPressable

/**
 * 「更多」页：一页里分三格 —— 功能 / 账号 / 设置，底下一条三格的子导航栏。
 *
 * ## 为什么分三格
 * 原来这一页是一条长列：七组、十四张卡，再往下才是页脚。用户的这一批要求是
 * 「优化更多页面 将账号系统/设置等软件功能分页 在下方显示子导航栏 功能 账号 设置」——
 * 所以本页不再是一条长列，而是三格并列，**停在哪一格只由底下那条子导航决定**，
 * 换格**不压路由、也不进返回栈**（换格不该产生返回历史，与图书馆那五格同一条规矩）。
 *
 * ## 三格各放什么
 * - **功能**：设置页里没有的那些去处，按用途分组（学习 / 教务 / 图书馆 / 校园 / 出图 / 其他），
 *   一行两张圆角方卡，页脚（指路那一句、版本行、免责声明）也只在**这一格**的最下面；
 * - **账号**：账号这一件事**从头到尾都在这一格**（用户 m19225 要的「把设置页里账号相关的
 *   那几项挪到账号页」）—— 当前账号那三行字段、账号管理、查看登录凭据、退出登录，
 *   以及「记住教务密码」「掉线后自动登录」两个开关。登录 / 新增账号那一条也在这儿；
 * - **设置**：**把 `SettingsScreen` 整个摆进来** —— 用户在「更多」这一页里就能改偏好，
 *   不再指去别的路由。它是自带壳的一整页（顶上写着「设置」、左边一颗返回箭头），
 *   那颗箭头在本页上是根页、按不动，这是把整页嵌进来的代价，等设置页自己改造时再收掉。
 *
 * ## 与设置页的分工（老约定，改过的只有「账号」那一块）
 * 设置页负责**改偏好**，本页负责**找入口**；**同一个去处两边不许各摆一个入口**，
 * 同一格里同一个 Route 也不许出现第二次。所以凡是在设置页已经有入口的（上课时间、
 * 课前提醒、抢课设置、抢课任务、主题、权限说明、局域网传文件、关于HAUT），
 * 本页一行都不摆：删的时候**不留空行、也不写「已移到设置」这种占位** ——
 * 整行都不在；指路只在功能那一格的页脚上面写一次（[MORE_SETTINGS_POINTER]），
 * 全页提到设置页的地方就那一处。这一条由 `AboutTextTest` 的三条单测钉着
 * （两边 Route 不重复、本页不留那些去处、提到设置页只许一处）。
 *
 * 「账号管理」与「查看登录凭据」这两行是**反过来搬**的（2026-10-16 用户 m19225 点名）：
 * 它们现在只长在本页的「账号」那一格里，设置页里那两行已删。所以本页源码里出现
 * `Route.Accounts` / `Route.CookiePage` 是**有意为之**，不是漏删 ——
 * `AboutTextTest` 里那两条断言为此改过一次（两个去处从「必须在设置页」改成
 * 「只许在更多页」），逐行改动写在那一份测试的注释里。
 *
 * ## 卡片的样子
 * 一行两个、**正方形**（`weight(1f)` + `aspectRatio(1f)`）、圆角 20dp、整块可点。
 * 卡片里从上到下是图标、标题、两行以内的小字说明；**不为了塞字缩小字号**。
 * 落单的那一个**独占左半边**，右边留空 —— 不摆一张空卡片：空格子看起来像
 * 「这里本该有个功能」，半边空着才像「这一组就这么多」。
 *
 * ## 停在哪一格怎么存
 * 用 `rememberSaveable`，**不是纯内存的 `remember`** —— 换到别的底部 Tab、点进成绩查询
 * 这类二级页再回来，都不许把人送回功能那一格。
 *
 * 光有它还不够：离开这一页时整棵子树会被组合丢掉，丢的时候 `rememberSaveable` 登记的
 * 那一份也跟着注销（原因写在 `ui/common/PageScroll.kt` 的类头里），所以整页还套了一层
 * [PageScrollHost] —— 那是本工程给「返回栈里的页面」准备的存档层，子树里所有
 * `rememberSaveable`（含每格滚到哪儿）都会按页收着、回来时原样恢复。
 * 存档**只有这一份**：本页不另存进程级变量，免得两处值各说各话。
 *
 * ## 说明句
 * 副标题一律是**实话**：能读到数据的报真实数字，读不到的写「正在读取」而不是先报 0。
 * 整页文案里**不写冒号**（时间串除外），这是工程硬约定。
 */
@Composable
fun MoreScreen(vm: RootViewModel, onBack: () -> Unit = {}) {
    val ctx = LocalContext.current
    val nav = vm.nav

    // 停在哪一格（功能 / 账号 / 设置）。
    var tab by rememberSaveable { mutableStateOf(MORE_TAB_FEATURES) }
    // 退出登录要问一句：这一页唯一不可撤销的动作。
    var confirmLogout by remember { mutableStateOf(false) }

    // 停在哪一格。`rememberSaveable` 负责旋转 / 被系统回收后重建，跨「离开本页再回来」
    // 那一层由下面整页套着的 PageScrollHost 收着（见类头）。


    // 「账号」那一格就地改的那几项偏好。**与设置页同一条规矩**（见 `SettingsScreen` 的类头
    // 「偏好只读一次」）：初值在 remember 里读一次，之后由 mutableStateOf 记着，改的时候两处一起写。

    // 退出登录要问一句（这一页唯一一个不能一键撤销的动作）。confirmLogout 摆在这一层，
    // 所以换格不会把弹窗带走；弹窗本体在最下面（与 Scaffold 平级），与 `SettingsScreen` 的摆法一致。

    // 只列**设置页没有的去处**（去掉哪几行、为什么，见类头）。分组里一个去处都没有的，
    // 那一组根本不出现在这张表里 —— 不摆空栏目头。
    // 2026-12-01 用户要求：同类功能合在一起、大类再分类。
    // 分组口径 = 「这是哪个平台 / 哪件事」，而不是「这个功能属于哪个系统」。
    // 分组口径 = 《协议文档》那 8 篇（D:/DeepSeek Works/docs/协议文档/）。
    // 点开哪一篇，下面就是那一篇里的入口 —— 找功能时按「这是哪个平台」翻，比按「这功能属于谁」快。
    // 2026-12-10 用户要求：按协议文档分类，别再按 6 个自造的大类摊着。
    val featureGroups = listOf(
        "狐友" to listOf(
            Entry(Icons.Filled.Whatshot, "今日热门", "免登录看热门圈子与动态，只读") { nav.push(Route.HuyouHot) },
            Entry(Icons.Filled.Favorite, "刷浏览", "贴链接、设目标，匿名上报；不登录也不装狐友") { nav.push(Route.Huyou) }
        ),
        "学习通" to listOfNotNull(
            Entry(Icons.Filled.School, "打开学习通 App", "直接跳到学习通；没装就打开官方网页") { openAppOrWeb(ctx, "com.chaoxing.mobile", "https://i.chaoxing.com") },
            alphaOnly(Entry(Icons.Filled.School, "签到", "填活动 id 与经纬度直接签") { nav.push(Route.Xxt) }),
            Entry(Icons.Filled.Assignment, "待办与成绩", "作业 / 考试 / 成绩，只读") { nav.push(Route.XxtWork) },
            Entry(Icons.Filled.MenuBook, "我的课程", "课程列表 + 官方章节页，只读") { nav.push(Route.XxtCourses) }
        ),
        "闪动校园" to listOfNotNull(
            alphaOnly(Entry(Icons.Filled.BarChart, "自动校园跑", "生成轨迹、自检、直接提交") { nav.push(Route.Runs) }),
            Entry(Icons.Filled.Leaderboard, "跑步数据", "排行榜与我的记录（只读）") { nav.push(Route.RunData) },
            Entry(Icons.Filled.Favorite, "体测中心", "体测成绩、BMI、身高体重与折线图") { nav.push(Route.Fitness) }
        ),
        "完美校园" to listOf(
            Entry(Icons.Filled.Home, "宿舍水电", "余额与每天用了多少度") { nav.push(Route.Utilities) }
        ),
        "快递物流" to listOf(
            Entry(Icons.Filled.Home, "快递查询", "免 key 单号查轨迹；短信识别取件码 / 出库码，一键大图") { nav.push(Route.Express) },
            Entry(Icons.Filled.Home, "菜鸟身份码 / 取件码", "登录淘宝后只读读取；身份码二维码与驿站取件码") { nav.push(Route.PickupIdentity) },
            Entry(Icons.Filled.Fastfood, "外卖跟进", "美团 / 饿了么 / 京东外卖：短信识别预计时间、取餐地点与骑手") { nav.push(Route.Takeout) }
        ),
        "在线学习" to listOf(
            Entry(Icons.Filled.MenuBook, "打开 iTEST 网页", "直接跳到 iTEST 官方网页，登录后可查考试") { openAppOrWeb(ctx, "cn.unipus.itest", "https://itestcloud.unipus.cn") },
            Entry(Icons.Filled.School, "iTEST 学习", "原生登录，只读考试待办与练习概览") { nav.push(Route.Itest) },
            Entry(Icons.Filled.School, "U校园课程追踪", "登录后查看课程列表、任务点与学习进度，可选择追踪课程") { nav.push(Route.Unipus) }
        ),
        "中国大学 MOOC" to listOf(
            Entry(Icons.Filled.MenuBook, "课程搜索", "输入关键词，在官方页面查课程") { nav.push(Route.Mooc) },
            Entry(Icons.Filled.School, "打开 MOOC 官网", "中国大学 MOOC（icourse163）官方首页") { OfficialWebActivity.open(ctx, "中国大学 MOOC", "https://www.icourse163.org/") }
        ),
        "生活服务" to listOf(
            Entry(Icons.Filled.LocalLaundryService, "趣智校园", "登录后查余额、账号、一卡通与学校信息") { nav.push(Route.Quzhi) },
            Entry(Icons.Filled.Home, "打开趣智校园 App", "没有原生登录时可直接打开已安装客户端") { openAppOrWeb(ctx, "com.klcxkj.zqxy", "https://sj.qq.com/appdetail/1106256103") }
        ),
        "胖乖生活" to listOf(
            Entry(Icons.Filled.LocalLaundryService, "洗衣热水", "登录后查设备状态、看空闲") { nav.push(Route.Pangguai) }
        ),
        // 「教务 · 校园 AI」原来一格里塞了 17 个入口（教务、图书馆、学时、违纪、场地、通话全摊在一起）。
        // 2026-12-10 用户要求「细化分类教务系统 / AI」：拆成四格，图书馆与学生事务各自成组。
        "学习资源" to listOf(
            Entry(Icons.Filled.Search, "信息中心", "新闻、通知、宣讲会、双选会、消息与站内检索合并在一页，可分类搜索；数据每小时缓存") {
                nav.push(Route.InfoCenter)
            },
            Entry(Icons.Filled.MenuBook, "刷题宝典", StudyLinks.TIKU_NOTE) {
                nav.push(Route.Tiku)
            },
            Entry(Icons.Filled.DateRange, "考证日历", "普通话、计算机等级、教资、考研、会计与省级以上竞赛节点；可添加自定义日期并开本机提醒") {
                nav.push(Route.ExamCalendar)
            },
            Entry(Icons.Filled.School, "四六级成绩查询", "NEEA 官方当次查询，显示当前开放阶段、官方原因与成绩") {
                nav.push(Route.CetScore)
            }
        ),
        "第二课堂" to listOf(
            Entry(Icons.Filled.Assignment, "学时统计", "记一条、看总数、导出汇总表与材料包") { nav.push(Route.Xueshi) },
            Entry(Icons.Filled.Upload, "粘贴导入学时", "贴活动文案，自动分类后入库") { nav.push(Route.XsPaste) }
        ),
        "场地与预约" to listOf(
            // 用户要求（2026-12-17）：场地预约只保留「抢场地」一个入口。
            // 超星预约页（查全部场地）与放号提醒已并入这一页，不再各占一行。
            Entry(Icons.Filled.EventAvailable, "抢场地", "查场地余量、抢乒乓球 / 羽毛球；查全部场地与放号提醒都在里面") { nav.push(Route.VenueBook) }
        ),
        "图书馆" to listOf(
            Entry(Icons.Filled.LocalLibrary, "图书馆", "书目检索、座位预约、研讨间、我的借阅") { nav.push(Route.Lib) }
        ),
        "学生事务" to listOfNotNull(
            Entry(Icons.Filled.School, "教务", "成绩、信息、页面与校历都从这儿进") { nav.push(Route.Jw) },
            Entry(Icons.Filled.School, "学信网学籍学历", "官方网页查学籍、学历与在线验证报告") { nav.push(Route.Chsi) },
            Entry(Icons.Filled.Description, "教务系统功能", "教务固定页面与教务首页菜单合并，原生查询") { nav.push(Route.JwSystem) },
            Entry(Icons.Filled.Face, "我的信息", "学籍、班级与照片") { nav.push(Route.ProfileDetail) },
            Entry(Icons.Filled.Grade, "成绩查询", "一学期的分数与绩点") { nav.push(Route.Grades) },
            Entry(Icons.Filled.MenuBook, "全部课程", "这学期选了什么都列出来") { nav.push(Route.AllCourses) },
            Entry(Icons.Filled.EventAvailable, "查空教室", "按教务全校课表查这个时段哪些教室空着") { nav.push(Route.FreeRoom) },
            Entry(Icons.Filled.EventNote, "校历", "学校那本日历上的事") { nav.push(Route.Calendar) },
            Entry(Icons.Filled.BarChart, "数据中心", "课表、体测、成绩与学习进度统计") { nav.push(Route.Stats) },
            alphaOnly(Entry(Icons.Filled.Search, "抢课", "选课季狂点那几天用") { nav.push(Route.Grab) }),
            Entry(Icons.Filled.Warning, "违纪查询", "有没有记录、处理到哪一步") {
                nav.push(Route.WebEmbed(com.haut.assistant.campus.XgxtPages.DISCIPLINE.key))
            },
            Entry(Icons.Filled.EventNote, "请假", "看审批进度；提交在学校系统里完成") {
                nav.push(Route.WebEmbed(com.haut.assistant.campus.XgxtPages.LEAVE.key))
            },
            Entry(Icons.Filled.WbSunny, "工大天气", "只看莲花街与嵩山路两个校区的天气；新闻已经并入信息中心") { nav.push(Route.Weather) },
            Entry(Icons.Filled.Place, "校园地图", "学校自己的地图站") { nav.push(Route.CampusMap) },
            Entry(Icons.Filled.Person, "学工个人信息", "我的信息、个人画像与工作证明（原生只读协议页）") { nav.push(Route.XgxtProfile) },
            Entry(Icons.Filled.Home, "校园门户", "门户公告与公开应用目录（协议读取）") { nav.push(Route.PortalHome) },
            Entry(Icons.Filled.Description, "信息公开", "校长办公室公开栏目（协议读取）") { nav.push(Route.InfoDisclosure) }
        ),
        "工大 AI" to listOf(
            Entry(Icons.Filled.Videocam, "视频通话", "对着镜头问，能共享屏幕、也能只说话") { nav.push(Route.Call) },
            Entry(Icons.Filled.AutoAwesome, "回到对话", "与工大 AI 打字聊、看历史会话") { nav.switchTab(Route.AiChat) },
            Entry(Icons.Filled.List, "操作审计", "AI 做过的写操作：工具、参数（已打码）、结果") { nav.push(Route.Audit) }
        ),
        "跨平台通用" to listOf(
            Entry(Icons.Filled.VpnKey, "统一登录", "一张表登多个平台：教务 / 学习通 / 闪动 / U校园 / 胖乖") { nav.push(Route.UnifiedLogin) },
            Entry(Icons.Filled.Person, "登录状态", "六个平台各自的状态、重登与记住开关") { nav.push(Route.PlatformStatus) },
            Entry(Icons.Filled.Wifi, "校园网一键连接", "用已存账号登录学校深澜门户") { nav.push(Route.CampusNet) },
            Entry(Icons.Filled.Apps, "校内应用", "学校那些系统与网站") { nav.push(Route.SchoolApps) },
            Entry(Icons.Filled.List, "校内网页", "学工、教务、场地与学习平台全部走原生页面") { nav.push(Route.SchoolWeb) }
        ),
        "工具" to listOf(
            Entry(Icons.Filled.Download, "下载器", "多线程分段下载、任务进度与系统下载记录") { nav.push(Route.Downloader) },
            Entry(Icons.Filled.QrCodeScanner, "扫一扫", "相机扫二维码/条码，识别后可复制") { nav.push(Route.QrScan) },
            Entry(Icons.AutoMirrored.Filled.Message, "运营商短信", "只读本机短信，识别移动/联通/电信/广电的话费与流量提醒") { nav.push(Route.CarrierSms) }
        ),
        "文件与权限" to listOf(
            Entry(Icons.Filled.Lock, "全部文件权限", "系统设置引导 + 相册权限") { nav.push(Route.AllFiles) },
            Entry(Icons.Filled.Lock, "权限体验", "麦克风/相机/无障碍/悬浮窗…缺哪项、怎么开") { nav.push(Route.PermCheck) }
        )
    )

    // 子分页通过 CompositionLocal 注入到 GdPage 的标题栏下面（2026-12-01 用户要求：
    // 摆在「更多」标题栏下面、居中、单独一行；以前直接放在屏幕最上面会顶进状态栏）。
    androidx.compose.runtime.CompositionLocalProvider(
        com.haut.assistant.ui.common.LocalSubBar provides {
            MoreSubBar(selected = tab, onPick = { tab = it })
        }
    ) {
        // 两格之间**淡入 + 轻微缩放**（2026-12-08 用户要求「完善所有动画」）：
        // 以前是 `when (tab)` 直接换，屏幕像被人一把掀掉。分页条本身由 GdPage 画、
        // 在 AnimatedContent 外面，所以换格时它不动，只有下面这块内容在换。
        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                val enter = fadeIn(tween(TAB_FADE_MS)) +
                    scaleIn(initialScale = TAB_SWITCH_SCALE_FROM, animationSpec = tween(TAB_FADE_MS))
                val exit = fadeOut(tween(TAB_FADE_MS)) +
                    scaleOut(targetScale = TAB_SWITCH_SCALE_FROM, animationSpec = tween(TAB_FADE_MS))
                enter togetherWith exit
            },
            label = "moreTab"
        ) { which ->
            when (which) {
                MORE_TAB_ACCOUNT -> MoreAccountPane(vm, onBack = onBack) { confirmLogout = true }
                else -> MorePane(onBack = onBack) {
                    // 搜索与分类（2026-12-17）：分类只认这里写死的映射，不额外建数据库。
                    var q by rememberSaveable { mutableStateOf("") }
                    var cat by rememberSaveable { mutableStateOf("全部") }
                    OutlinedTextField(
                        value = q,
                        onValueChange = { q = it },
                        label = { Text("找功能（例如：图书馆、抢课、成绩）") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (c in FEATURE_CATEGORIES) {
                            androidx.compose.material3.FilterChip(
                                selected = cat == c,
                                onClick = { cat = c },
                                label = { Text(c) }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    val shown = featureGroups
                        .filter { cat == "全部" || featureCategoryOf(it.first) == cat }
                        .map { (g, list) ->
                            g to if (q.isBlank()) list else list.filter {
                                it.title.contains(q, true) || it.subtitle.contains(q, true) ||
                                    g.contains(q, true)
                            }
                        }
                        .filter { it.second.isNotEmpty() }
                    if (shown.isEmpty()) {
                        GdSection("没有匹配的功能")
                        Text("换个关键词，或点「全部」看看所有分类。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    GroupList(shown, vm)
                    MoreFooter()
                }
            }
        }
    }

    if (confirmLogout) {
        AlertDialog(
            shape = RoundedCornerShape(GdRadius.dialog),
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出登录？") },
            text = { Text("会清掉本机保存的会话与密码，云端数据不动。下次要用再登一次。") },
            confirmButton = {
                TextButton(onClick = { confirmLogout = false; vm.logout() }) {
                    Text("退出", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消") }
            }
        )
    }
}

/** 三格的下标。顺序必须与 [MORE_TAB_TITLES] 一一对应。 */
private const val MORE_TAB_FEATURES = 0
private const val MORE_TAB_ACCOUNT = 1

/** 两格之间那次淡入淡出的时长（毫秒）。与 `Shell` 的切 Tab 同一档，别让人看出两套节奏。 */
private const val TAB_FADE_MS = 180

/** 换格时内容起始缩放比：0.98 → 1。只缩放绘制层，不挤布局。 */
private const val TAB_SWITCH_SCALE_FROM = 0.98f

/** 顶上那条栏的标题。设置那一格用的是设置页自己的标题，与这个常量无关。 */
private const val MORE_TITLE = "校园"

/**
 * 底下那条三格导航（功能 / 账号 / 设置）。
 *
 * 写法照 `ui/lib/LibHomeScreen.kt` 的 `LibSubBar`：一个 `NavigationBar` 里
 * `forEachIndexed` 摆 `NavigationBarItem`，图标只帮忙用眼睛认位置（读屏软件念的是
 * 下面那个 `label`），选中状态与点击一律由调用方给，这一层自己不存任何状态。
 *
 * ## 谁出底部系统栏的内边距（2026-10-16 改的规则，别改回去）
 * **一屏只许有一条栏去出系统栏（底部手势条 / 三键导航）的内边距**，两条都出就是两层空白。
 * 所以这一条栏的 `windowInsets` 跟着**主栏摆不摆**（`ui/Shell.kt` 的 `mainBarVisible`）走：
 *
 * - 主栏摆着（本页以外的一级标签）→ 传 `WindowInsets(0)`，内边距由主栏出；
 * - 主栏不摆（就是本页 [Route.More]，三格都算）→ 用 Material 的默认值
 *   [NavigationBarDefaults.windowInsets]，**由本条子栏自己出**。
 *
 * 这两件事必须同进同退：`Shell` 那边把 [Route.More] 加进「不摆主栏」的原因之一就是
 * 这里要接手内边距；只改一边，底部要么贴到手势条上、要么多出一条空白。
 */
/**
 * **顶部分页**（2026-12-01 用户要求：不再用子底部导航栏，改成顶部小导航栏，像浏览器）。
 *
 * 以前这里是底部三格 `NavigationBar`（功能 / 账号 / 设置），还得算计"谁出系统手势条内边距"；
 * 挪到顶部后这两件事都不存在了 —— 底部内边距只由主栏负责。
 */
private fun openAppOrWeb(ctx: android.content.Context, pkg: String, url: String) {
    val launch = ctx.packageManager.getLaunchIntentForPackage(pkg)
    if (launch != null) {
        ctx.startActivity(launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    } else {
        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
private fun MoreSubBar(selected: Int, onPick: (Int) -> Unit) {
    com.haut.assistant.ui.common.TopTabBar(
        labels = MORE_TAB_TITLES,
        selected = selected,
        onPick = onPick,
        title = "更多分页"
    )
}

/** 三格的标题，**顺序必须与 `MORE_TAB_*` 三个常量一一对应**（功能 0 / 账号 1 / 设置 2）。 */
// 2026-12-02：**去掉「设置」这一格** —— 它在底部已经是一个一级 Tab，
// 这里再嵌一份就是同一个设置页两个入口（用户说的「入口重复」）。
private val MORE_TAB_TITLES = listOf("功能", "账号")

/**
 * 与 [MORE_TAB_TITLES] 同序的三颗图标，全部取工程里已经在用的那几个
 * （功能用 `Apps`、账号用 `Person`、设置用 `Settings`），不另引新的图标名。
 */
private val MORE_TAB_ICONS = listOf(
    Icons.Filled.Apps,
    Icons.Filled.Person
)

/**
 * 功能与账号两格共用的壳：顶上还是「更多」那条栏，下面是一块能滚的内容。
 *
 * 设置那一格不走这里 —— 它整页由 `SettingsScreen` 自己摆。三格的子导航都摆在
 * [MoreScreen] 的最外层，所以换格时那条栏不跟着重建，位置也不会跳。
 */
@Composable
private fun MorePane(onBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    GdPage(title = MORE_TITLE, onBack = onBack) { inner ->
        // 内容最宽 720dp、居中（2026-12-10）：平板/折叠屏展开时一行字横跨整屏会很难读；
        // 手机上 720dp 远大于屏宽，等于没加限制。
        Box(
            modifier = Modifier.fillMaxSize().padding(inner),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = GdContentMaxWidth)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = GdSpace.s4),
                content = content
            )
        }
    }
}

/**
 * 把分组一条不落地摆出来。
 *
 * **空分组不摆**：整页都是空标题，比少一组更难看（老规矩）。
 */
@Composable
private fun GroupList(groups: List<Pair<String, List<Entry>>>, vm: RootViewModel) {
    val ctx = LocalContext.current
    var pang by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val t = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.haut.assistant.pangguai.FreeWatch.token(ctx) }.getOrNull().orEmpty()
        }
        pang = t.isNotBlank()
    }
    val snap = MoreGroupStatus.Snapshot(
        loggedIn = vm.ui.loggedIn,
        xxt = Prefs.xxtUname(ctx),
        sd = Prefs.shandongMobile(ctx),
        wanxiao = Prefs.wanxiaoSid(ctx),
        pang = pang
    )
    val sp = remember { ctx.getSharedPreferences("more_layout", android.content.Context.MODE_PRIVATE) }
    val defaultOrder = listOf("学习通", "在线学习", "学习资源", "第二课堂", "场地与预约", "工大 AI", "图书馆", "学生事务", "跨平台通用", "工具", "文件与权限", "闪动校园", "快递物流", "完美校园", "胖乖生活", "狐友")
    val savedOrder = remember { sp.getString("group_order", "").orEmpty().split(',').filter { it.isNotBlank() } }
    val orderState = remember { mutableStateListOf<String>().apply {
        val merged = ArrayList<String>()
        merged.addAll(savedOrder.filter { name -> defaultOrder.contains(name) || groups.any { it.first == name } })
        merged.addAll(defaultOrder.filter { !merged.contains(it) })
        merged.addAll(groups.map { it.first }.filter { !merged.contains(it) })
        addAll(merged)
    } }
    val collapsed = remember {
        mutableStateOf(sp.getString("collapsed", "").orEmpty().split(',').filter { it.isNotBlank() }.toSet())
    }
    val map = groups.toMap()
    val orderedTitles = orderState.filter { map.containsKey(it) }
    var dragTitle by remember { mutableStateOf<String?>(null) }
    var dragAccum by remember { mutableStateOf(0f) }
    Column(Modifier.fillMaxWidth()) {
        orderedTitles.forEachIndexed { idx, title ->
            val entries = map[title].orEmpty()
            if (entries.isEmpty()) return@forEachIndexed
            val badge = MoreGroupStatus.badge(title, snap)
            val isCollapsed = title in collapsed.value
            val drag = Modifier.pointerInput(title, orderedTitles) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { dragTitle = title; dragAccum = 0f },
                    onDragEnd = { dragTitle = null; dragAccum = 0f; sp.edit().putString("group_order", orderState.joinToString(",")).apply() },
                    onDragCancel = { dragTitle = null; dragAccum = 0f },
                    onDrag = { change, amount ->
                        change.consume(); dragAccum += amount.y
                        val threshold = 72f
                        if (abs(dragAccum) > threshold) {
                            val cur = orderState.indexOf(title)
                            val step = if (dragAccum > 0) 1 else -1
                            var other = cur + step
                            while (other in orderState.indices && !map.containsKey(orderState[other])) other += step
                            if (other in orderState.indices) {
                                val tmp = orderState[cur]; orderState[cur] = orderState[other]; orderState[other] = tmp
                            }
                            dragAccum = 0f
                        }
                    }
                )
            }
            Group(
                title = title,
                entries = entries,
                badge = badge,
                collapsed = isCollapsed,
                dragging = dragTitle == title,
                onToggle = {
                    val next = if (isCollapsed) collapsed.value - title else collapsed.value + title
                    collapsed.value = next
                    sp.edit().putString("collapsed", next.joinToString(",")).apply()
                },
                dragModifier = drag,
                onBadge = {
                    MoreGroupStatus.routeOf(badge?.action ?: MoreGroupStatus.Action.NONE)?.let { vm.nav.push(it) }
                }
            )
        }
        Text("长按分组标题可拖动调整顺序；点标题折叠或展开。", modifier = Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * 页脚那一整块：指路那句 + 版本行 + 免责声明，**只有功能那一格有页脚**。
 *
 * 页脚上面这一句是**全页唯一一次**提到设置页的指路（设置页的内容现在就在下面
 * 「设置」那一格里，点了切过去、不压路由）。指路的话点了没反应，等于把用户晾在这儿。
 */
@Composable
private fun MoreFooter() {
    Spacer(modifier = Modifier.height(4.dp))
    // 底部已经有一级「设置」Tab：这里只留一句指路，不再放第二颗按钮（2026-12-02 去重）
    Text(
        MORE_SETTINGS_POINTER,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    // 页脚：版本行与免责声明都走 AboutText.kt 那一份（关于页用的是同一份措辞），
    // 所以这里不再自己拼字符串。版本名与版本号仍从 BuildConfig 取。
    Spacer(modifier = Modifier.height(20.dp))
    Text(
        text = appVersionLine(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, buildTypeText(BuildConfig.DEBUG)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = DISCLAIMER_TEXT,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(24.dp))
}

/**
 * 页脚上面那句指路：改偏好的地方在下面「设置」那一格，本页不重复摆它的那些入口，只留这一句。
 *
 * 全页**只有这一处**提到设置页（`AboutTextTest.更多页里只留一句指路的话` 数着次数），
 * 所以这句话一个字都别在别处再抄一遍 —— 抄第二遍就成新的重复了。
 *
 * 说法的范围是 2026-10-16 调过的：原来写「账号与权限都在设置页里」，而账号管理的入口
 * 现在就在本页上面那一格（见 `AccountsPane`），再这么说就是**指错路**。
 */
private const val MORE_SETTINGS_POINTER = "权限、偏好设置与主题都在设置页里。"

/** 功能页的分类标签（2026-12-17）；组名到分类的映射只此一份，避免两处口径不同。 */
private val FEATURE_CATEGORIES = listOf("全部", "学习", "校园", "生活", "体育", "工具")

private fun featureCategoryOf(group: String): String = when (group) {
    "学习通", "在线学习", "学习资源", "第二课堂", "场地与预约", "工大 AI" -> "学习"
    "图书馆", "学生事务", "跨平台通用", "文件与权限" -> "校园"
    "快递物流", "完美校园", "胖乖生活", "狐友", "日程与规划" -> "生活"
    "闪动校园" -> "体育"
    "工具" -> "工具"
    else -> "校园"
}

/** 一个功能入口（图标、标题、两行以内的小字，点了去哪儿）。 */
private fun alphaOnly(entry: Entry): Entry? = if (BuildConfig.BETA_BUILD) null else entry

private data class Entry(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val onClick: () -> Unit
)

/**
 * 一个分组：**栏目名 + 一张列表卡片**（2026-12-10 按 Magisk / LSPosed 的观感重排）。
 *
 * 以前是「每行两张圆角正方形卡」，二十来个入口要在屏幕上滑三四屏才看完；而且方形卡里
 * 能写的说明只有两行，像「乒乓球、羽毛球：看余量、点一下约」这种话被截成省略号。
 * 现在是**一栏一行**：左边一个 24dp 图标，中间标题加一句说明，右边一个「›」。
 * 一屏能看到的分组从 2 组变成 4 组，且每行的说明都能放开写。
 *
 * 分组内部用一根发丝线分隔，而不是每行各套一张卡：一栏十几行各套一张卡，
 * 屏幕会被切成一堆碎片（LSPosed 也是整块卡片 + 分隔线）。
 */
@Composable
private fun Group(
    title: String,
    entries: List<Entry>,
    badge: MoreGroupStatus.Badge? = null,
    collapsed: Boolean = false,
    dragging: Boolean = false,
    onToggle: () -> Unit = {},
    dragModifier: Modifier = Modifier,
    onBadge: () -> Unit = {}
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(GdSpace.s6))
        Row(
            modifier = dragModifier
                .fillMaxWidth()
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                .clickable { onToggle() }
                .padding(start = GdSpace.s1, end = GdSpace.s1, bottom = GdSpace.s2),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = (if (collapsed) "▸ " else "▾ ") + title,
                style = MaterialTheme.typography.labelLarge,
                color = if (dragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            if (badge != null) {
                // 状态本身就是按钮：点「未登录」去登录，点「已登录」看这套会话的详情。
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(GdRadius.pill))
                        .clickable(enabled = badge.action != MoreGroupStatus.Action.NONE, onClick = onBadge)
                        .padding(horizontal = GdSpace.s2, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(RoundedCornerShape(GdRadius.pill))
                            .background(
                                if (badge.ok) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline
                            )
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = badge.text,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (badge.ok) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(GdRadius.card))
                // 深色主题下同一档透明度会糊成一团灰（surfaceVariant 本身就深），
                // 所以深色抬到 0.42：两张卡之间仍能看出边界，且不会亮得像块白板。
                .background(
                    MaterialTheme.colorScheme.surfaceVariant.copy(
                        alpha = if (androidx.compose.foundation.isSystemInDarkTheme()) 0.42f else 0.28f
                    )
                )
        ) {
            if (!collapsed) entries.forEachIndexed { index, e ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = GdSpace.s3 + GdSpace.iconSize + GdSpace.s2),
                        thickness = 0.6.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                }
                EntryRow(entry = e)
            }
        }
    }
}

/**
 * 列表里的一行：图标 + 标题 + 一句说明 + 右箭头，整行可点。
 *
 * 高度固定 [GdSpace.rowHeight]，**说明只许一行**（`maxLines = 1` + 省略号）：
 * 说明写成两句就会把行撑高，一列行高参差比少写半句话难看得多。
 * 可点反馈用 [gdPressable]（自带点击、按下缩到 0.97），别再叠 `clickable`。
 */
@Composable
private fun EntryRow(entry: Entry) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(GdSpace.rowHeight)
            .gdPressable(onClick = entry.onClick)
            .padding(horizontal = GdSpace.s3),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = entry.icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(GdSpace.iconSize)
        )
        Spacer(modifier = Modifier.width(GdSpace.s3))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = entry.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * 那句指路：左边一个小齿轮、右边一句话，整行可点，点了切到下面「设置」那一格。
 *
 * 不做成卡片：它不是一个功能入口，做成卡片会被当成「第 N 个功能」；
 * 但也必须能点，不然这句「都在设置页里」只是说说而已。
 */
@Composable
private fun SettingsPointer(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Settings,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = MORE_SETTINGS_POINTER,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

/** 一行说明文字（例如「已经把介绍文字发出去代替」）。 */
@Composable
private fun MoreNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp)
    )
}

/**
 * 嵌进来的设置页要的那颗主题回调（它里面「动态取色」那个开关写完偏好必须喊一声，
 * 否则开关拨了界面不换色 —— 见 `SettingsScreen` 的 `onThemeChanged`）。
 *
 * 真正决定深浅色的是 `MainActivity` 里那层 `GongdaTheme`，而本页的签名由
 * `ui/Shell.kt` 固定成 `MoreScreen(vm)`、拿不到 Shell 手里那份回调，
 * 所以从这里顺着 Context 往上找一次宿主 Activity。
 * 找不到就什么也不做 —— 宁可不换色，也不许在这里崩。
 */
private fun activityThemeReloader(ctx: Context): () -> Unit = {
    hostActivity(ctx)?.reloadTheme()
}

/** 顺着 ContextWrapper 往上找宿主 Activity（LocalContext 多数时候就是它本人）。 */
private fun hostActivity(ctx: Context): MainActivity? = when (ctx) {
    is MainActivity -> ctx
    is ContextWrapper -> hostActivity(ctx.baseContext)
    else -> null
}

/** 「抢课设置」那一行的副标题。 */
internal fun moreGrabRuleSummary(intervalMs: Long, maxAttempts: Int): String {
    if (intervalMs <= 0L) return "间隔还没设置"
    return "每 ${intervalMs} 毫秒试一次，最多 $maxAttempts 次"
}

/**
 * 「抢课任务」那一行的副标题。
 *
 * **「还在跑」的精确判据是 `PENDING` + `RUNNING` 两个状态**（与 `GrabDao.activeTasks()`
 * 的 SQL 逐字一致）；`PAUSED` 是我们自己按暂停的，不算还在跑 —— 说成「开着」会让用户
 * 以为它还在抢。
 */
internal fun moreGrabTaskSummary(accountId: Long, tasks: List<GrabTaskEntity>?): String {
    if (accountId == 0L) return "先登录才能建任务"
    if (tasks == null) return "正在读取本机任务…"
    if (tasks.isEmpty()) return "本机还没有抢课任务"
    val done = tasks.count { isTaskFinished(it.status) }
    val active = tasks.count { isTaskActive(it.status) }
    return if (done == 0) {
        "本机有 ${tasks.size} 个任务，其中 $active 个还在跑"
    } else {
        "本机有 ${tasks.size} 个任务：$active 个还在跑、$done 个已经结束"
    }
}

/** 与 `GrabDao.activeTasks()` 的 `status IN ('RUNNING','PENDING')` 一致。 */
internal fun isTaskActive(status: String): Boolean = when (status) {
    "PENDING", "RUNNING" -> true
    else -> false
}

/** 终态：抢到了 / 没抢到 / 自己取消的。 */
internal fun isTaskFinished(status: String): Boolean = when (status) {
    "SUCCESS", "FAILED", "CANCELLED" -> true
    else -> false
}

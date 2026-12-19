package com.haut.assistant.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.haut.assistant.core.time.TimeEngine

/**
 * 当前打开的是哪一页。
 *
 * ## 为什么不用 androidx.navigation
 * 导航图要序列化、要处理深链接、要 arg 的 Bundle 编码，而这个应用一共就五个 Tab
 * 加十来个二级页，参数全是 `Long` / `String` / 领域对象。自己拿一个 list 当返回栈
 * 反而少一层「参数怎么塞进 Bundle」的麻烦，也少一个依赖。
 *
 * ## 参数直接挂在路由上
 * `CourseDetail(courseId)` 这种带参数的页，参数就写在 data class 里 —— 这样
 * 「返回之后重新渲染」拿到的还是原来那个 id，不需要再去别处查「当前选中的是哪门课」。
 */
/**
 * 设置分类的显示名（2026-12-10）。
 *
 * 单独拎成顶层函数，是为了让 `Route.SettingsCat.title` 与设置页顶栏**只有一份名字**：
 * 页面里如果也写一遍 `Route.SettingsCat(id)`，会被 `AboutTextTest` 那条
 * 「同一个去处两个入口」判成重复（它按整串数 token）。
 */
fun settingsCatTitle(id: String): String = when (id) {
    "timetable" -> "课表"
    "grab" -> "抢课"
    "ai" -> "工大 AI"
    "look" -> "外观"
    "notify" -> "通知"
    "lib" -> "图书馆"
    "other" -> "其他"
    "debug" -> "调试"
    "about" -> "关于"
    else -> "设置"
}

sealed interface Route {

    /** 一级 Tab：底部导航栏上那五格 */
    sealed interface Tab : Route

    data object Home : Tab
    data object Timetable : Tab
    data object Grab : Route

    /**
     * 「教务」页（用户 m12006 之前是底部一栏，第六批用户 m14306 要求把它挪走、换成「图书馆」）。
     *
     * 它原来是 [Tab]（底部导航栏上那格，见 m09842 第 18 项），现在**降级成普通页**：
     * 内容一行没动（成绩、教务信息、教务里的页面、全部课程、校历五样照旧），
     * 只是入口从底部栏挪到「更多」页最上面的那一行。
     *
     * 为什么降级成普通 `Route` 而不是「留着 Tab 但不摆栏」：底部栏只在
     * `current is Route.Tab` 时才出现（`Shell.kt:122-136`），而教务页现在是**二级页**
     * ——留着 Tab 类型会让它钻出来一条底部栏，还会把「切栏清栈」的行为带进来。
     */
    data object Jw : Route

    /**
     * 「图书馆」Tab（第六批，用户 m14306）。
     *
     * 顶替了原来的教务那一格。一页里再分三个子页（智能图书馆 / 图书检索 / 预约），
     * 子页 index 是页内状态、**不进返回栈**（换子页不该产生返回历史）——
     * 它存在 [UiState.libSub] 里而不是 `remember` 里：进「一本书详情」会压一层路由，
     * 返回时这一页重新进组合，`remember` 存的那份会把人送回智能图书馆。
     *
     * 这一摊里底部主导航是收掉的（`ui/Shell.kt` 的 `inLib`），靠左上「返回上级」出栈，
     * 到顶之后回到 [UiState.libReturnTab]（用户 m17354 第 3 项）。
     */
    data object Lib : Route

    data object More : Tab

    /** 成绩（个人主页快捷入口是 [Grades]，这里是带上学期的详情筛选） */
    data object Grades : Route

    data class InfoDetail(val key: String, val title: String, val path: String) : Route

    /** 教务系统功能：固定教务页面与教务首页菜单合并到一页。 */
    data object JwSystem : Route

    data class CourseDetail(val courseId: Long) : Route

    /** 手动加课 / 改课。[courseId] 为 0 表示新增。 */
    data class CourseEdit(val courseId: Long) : Route

    /** 课表时间规则（全局） */
    data object TimeRulePage : Route

    /** 某一门课的时间覆盖设置 */
    data class CourseTime(val courseId: Long) : Route

    data object Reminders : Route

    data object GrabTasks : Route

    data object GrabRules : Route

    /** 选课冲突预演（2026-11-30）：填一节，看会和已选课撞哪几周。 */

    /** 工大新闻 + 天气（2026-11-30）：公开来源，不需要账号。 */
    data object NewsWeather : Route

    /** 校园资讯（2026-12-19）：校招宣讲会/双选会 + 全校通知聚合，公开来源。 */
    data object CampusInfo : Route

    /** U校园只读课程追踪：选择要显示在个人页信息面板的课程。 */
    data object Unipus : Route

    /** 仪表盘（2026-11-30）：一键查校园网/电费/考试/天气。 */
    data object Dashboard : Route

    /** 校园网一键连接（深澜门户真实登录；只在校园网内可达）。 */
    data object Fitness : Route
    data object Today : Route

    data object CampusNet : Route

    /** 学习通待办（2026-11-30）：作业 / 考试 / 成绩，只读。 */
    data object XxtWork : Route

    /** 学习通「我的课程」（只读列表，点进去是官方章节页）。 */
    data object XxtCourses : Route

    /** 自习找空教室（2026-11-30）：本机课表反推。 */
    data object FreeRoom : Route

    /** 常用电话（2026-11-30）：全国号内置，校内号自己填。 */
    data object PhoneBook : Route

    /** 课表二维码分享（2026-11-30）。 */
    data object QrShare : Route

    /**
     * 工大 AI 助手（2026-11-30）：chat.haut.edu.cn 的 Dify。
     *
     * 2026-12-02 用户要求：**升成一级 Tab，放在底部最中间** ——
     * 以前它只是「更多 → 工具」里的一个入口，同一件事在「更多 / 我的 / 设置 / 登录状态」
     * 四个地方都有入口，等于四条重复的路。
     */
    data object AiChat : Tab

    /** 文件小工具（2026-11-30）：压缩解压、Word→PDF、分享保存。 */
    data object FileTools : Route

    /** 相机扫码（2026-12-02 D16）：预览 + 逐帧识别。 */
    data object QrScan : Route

    /** 下载管理器（2026-11-30）：进度与速度。 */
    data object Downloads : Route

    /** 校内网页总入口：学工 / 教务 / 超星场地按系统分块。 */
    data object SchoolWeb : Route


    /**
     * 协议与端点（2026-12-14，Alpha 9.78.13）：各平台每条接口的验证状态与依据。
     *
     * 入口在「登录状态」页底部。**离线页**：不发请求，断网也能看。
     */
    data object ProtocolStatus : Route

    /** 全平台登录状态（2026-11-30）：六个平台 + 记住开关 + 一键重登。 */
    /**
     * 内嵌的学校网页（请假 / 违纪 / 体育场地预约）。
     *
     * 参数是 [com.haut.assistant.campus.XgxtPages] 里的 key —— 地址和标题都放在那边，
     * 这里只带一个短名，免得路由里塞一长串 URL 和 enc 票。
     */
    data class WebEmbed(val key: String) : Route

    /** 图书馆读者服务原生协议页（key 对应 XgxtPages.LIB_LIST 里的那一页） */
    data class LibReader(val key: String) : Route

    /** 场地预约（2026-12-08）：到点提醒的计划页。入口在「更多 → 生活」。 */
    data object Reserve : Route

    data object PlatformStatus : Route
    /** 统一登录（2026-12-01）：一张表单登多个平台。 */
    data object UnifiedLogin : Route

    /** 中国大学 MOOC 关键词搜索入口（结果页走官方页面）。 */
    data object Mooc : Route

    /** 趣智校园：登录后查钱包、账号与一卡通信息（只读）。 */
    data object Quzhi : Route

    /**
     * 全部文件访问权限（2026-11-30）：系统设置引导 + 相册权限。
     *
     * 「文件管理」与「相册清理」不再是独立路由（2026-11-30 用户要求）：
     * 那两件事交给工大 AI —— 对话里让 AI 调 `file.*` / `media.*` 工具去做，
     * 删除仍然走系统确认框（不是 AI 说删就删）。
     */
    data object AllFiles : Route

    /** 还书提醒（2026-11-30）：手动登记书名与到期日。 */
    data object LibDue : Route

    /** 学时粘贴导入（2026-11-30）：文案切条归类后一键入库。 */
    data object XsPaste : Route

    /**
     * 「能力自检」（2026-11-30 第三批）：不用登录、不经过大模型，直接按一次工具调用，
     * 验这台机器上「无障碍点屏幕 / 读屏 / 写字 / 脚本 / 文件」到底通不通。
     *
     * 入口：工大 AI 页右上角「设置 → 无障碍服务 → 能力自检」。
     */
    /** 通话模式：语音对话（可选视频/屏幕共享），2026-12-01 用户要求。 */
    data object Call : Route

    /** 工作区内建预览（2026-12-01）：参数是绝对路径。 */
    data class FilePreview(val path: String) : Route

    /** 操作审计日志页（2026-12-01）。 */
    data object Audit : Route

    /** 权限体检页（2026-12-01）。 */
    data object PermCheck : Route

    data object A11yCheck : Route

    data object Accounts : Route

    data object Settings : Tab

    /**
     * 设置里的一个分类（2026-12-10）。
     *
     * 为什么不再用一页长滚动：设置原来是一条 540 行的长页，九个分组首尾相连，
     * 想找「图书馆的续借天数」得先滑过课表、抢课、AI、外观、通知 —— 用户反馈是「找不到」。
     * 改成「分类卡 → 单页详情」：进来先看见九张卡，点哪张只看那一段。
     *
     * `id` 与 `SettingsScreen` 里的 `CAT_*` 常量一一对应，别写字面量。
     */
    data class SettingsCat(val id: String) : Route {
        val title: String get() = settingsCatTitle(id)
    }

    /**
     * 「权限说明」：第一次使用时逐条讲清要什么权限、为什么、不给会怎样。
     *
     * 第一次启动会自动摆出来（`Prefs.permissionIntroSeen` 为 false 时），
     * 之后从「更多 → 设置」里还能自己进来再看一遍。
     */
    data object Permissions : Route

    data object Theme : Route

    data object About : Route

    /** 「登录凭据」：把本机存着的 Cookie 以密码条形式列出来（高度敏感） */
    data object CookiePage : Route

    /** 「我的信息」：学籍、班级、教务里的入学照片等完整信息 */
    data object ProfileDetail : Route

    /** 「学习统计」：近几天上课时长与各学期绩点的折线图 */
    data object Stats : Route

    /**
     * 「全部课程」：这学期所有课（含**没排进课表**的），不按周次过滤。
     *
     * 与课表页的分工：课表页回答「这周哪天几点在哪上课」，这一页回答
     * 「这学期我一共选了什么、每门课上几周」—— 所以它读的是同一份本机课表，
     * 只是不做周次过滤、并把每段的周次原文一起显示。
     */
    data object AllCourses : Route

    /**
     * 「校历」：教务首页 `input#rcStr` 里那串事件（考试周、调休、假期…）。
     *
     * 它回答的是「最近这几天有什么特殊安排」，与课表页的分工是：课表页说
     * 「这周几点在哪上课」，这一页说「这周里哪些天被学校标了事」。
     */
    data object Calendar : Route

    /**
     * 「学校常用软件」：充话费、充水电费、接水/洗衣机、校园跑、校园墙这些事都在**别人的 App** 里。
     *
     * 这一页自己不做缴费、不做洗衣，只干两件事：认出这台手机上装没装那个 App，
     * 装了就直接打开、没装就送去应用商店 —— 名字与说法见 [SchoolAppsText]。
     * 入口在个人主页的「快捷入口」那一节（与考试安排、起床闹钟同一块）。
     */
    data object SchoolApps : Route

    /**
     * 一本书的详情（图书馆 → 图书检索/智能图书馆里点某一本）。
     *
     * [bibId] 是汇文 OPAC 的书目 id（`ma6594…` 这种），[title] 只是为了让详情页
     * 在数据还没拉回来时顶栏就有标题可写 —— 不拿它当参数用。
     */
    data class LibDetail(val bibId: String, val title: String) : Route

    /**
     * 「校园地图」：把学校自己的地图站（`https://gis.haut.edu.cn/#/`）内置进来看。
     *
     * 用户 m19225 的原话是「增加一个校园地图功能(内置该网站) 放在合适入口」——
     * 关键是**内置**：不在应用内另画一张地图，也不一上来就跳浏览器，而是用 WebView
     * 打开学校那一份（它自己带楼层、教室、路线与实时标注）。入口摆在「更多」页的
     * 「校园」那一块（`ui/MoreScreen.kt`）。
     *
     * 为什么不做成 [Tab]：底部栏已经五格满了（见 [Lib] 的说明），而且校园地图
     * 是「偶尔查一下」的工具，不是每天要用的四个面之一。
     */
    data object CampusMap : Route

    /**
     * 「宿舍水电」：查完美校园里绑定的房间、余额与每天用了多少度。
     *
     * 为什么不放在 [SchoolApps]：那一页只负责「把用户送去别人的 App」，
     * 而这一页是**在本应用里真查到数**——两者对用户的承诺完全不同，混在一起会让人以为
     * 水电也只是个跳转。走的接口见 `net/api/WanxiaoApi`，**不需要教务登录态**。
     *
     * 入口在「更多」页的「校园」那一块（`ui/MoreScreen.kt`），与校园地图、校内应用并排。
     */
    data object Utilities : Route

    /**
     * 快递查询（2026-12-08）：五家平台的 key 由用户自己填，应用只负责查与显示。
     *
     * 它不在底部五格上，入口在「更多 → 生活」。
     */

    /**
     * 「抢场地」：超星预约应用的手机端（乒乓球馆 / 羽毛球馆），查验余量并一键预约。
     *
     * 接口是 2026-12-08 用真账号探出来的：`https://office.chaoxing.com/data/apps/reserve/...`
     * （页面里 `<base href>` 把相对路径按到了根，所以不是 `/front/...`）。入口在「更多 → 校园」。
     */
    data object VenueBook : Route

    /**
     * 「狐友刷浏览」：匿名埋点上报，一次请求记 1 条或 batch 条，不登录、不装狐友。
     *
     * 接口与实测结论来自 `tools/01-qqbot/.../huyou_proto.py`；判据在 `huyou/HuyouBrush.kt`。
     * 入口在「更多 → 狐友」。
     */
    /** 快递查询（2026-12-17 重做：免 key 单号查询 + 官方手机号入口 + 消息中心）。 */
    data object Express : Route

    /** 外卖跟进（2026-12-17）：美团 / 饿了么 / 京东外卖的短信状态与本机记录。 */
    data object Takeout : Route

    /** 运营商短信扫描（2026-12-19）：移动 / 联通 / 电信 / 广电服务短信。 */
    data object CarrierSms : Route

    /** 学信网（学籍 / 学历），官方网页内嵌。 */
    data object Chsi : Route
    data object PickupIdentity : Route

    /** iTEST 只读仪表盘：原生登录、考试待办汇总，不代做、不提交。 */
    data object Itest : Route

    /** 四六级成绩查询（NEEA 官方当次接口，2026-12-19）。 */
    data object CetScore : Route

    /** 考证日历：参考节点、自定义日期与本机提醒（2026-12-19）。 */
    data object ExamCalendar : Route

    data object Huyou : Route

    /** 狐友今日热门：免登录只读热门圈子动态。 */
    data object HuyouHot : Route

    /**
     * 「校内检索」（2026-12-13）：本机索引 + 本机搜索，不再跳浏览器。
     *
     * 索引来自站点 `hs/docs.json`（5000 多条），落盘缓存 12 小时（[com.haut.assistant.campus.StudyWeb]）。
     */
    data object SearchAgg : Route
    data object InfoCenter : Route
    data object Weather : Route
    data object PortalHome : Route
    data object InfoDisclosure : Route
    data object XgxtProfile : Route

    /**
     * 「刷题宝典」（2026-12-13）：题库来自站点 `tiku/`，判分在本机做。
     *
     * 简答题**不自动判**，只摊开参考答案 —— 理由见 [com.haut.assistant.campus.TikuBank]。
     */
    data object Tiku : Route

    /**
     * 「学时统计」：第二课堂学时（思想政治 / 科技学术 / 社会实践 / 文体艺术 / 社团 / 技能）。
     *
     * 数据全在本机（`filesDir/xueshi/acct_<账号>.json`），不联网；能导出与老师要的那种
     * 汇总表 xlsx 和「专业班级+姓名+总学时」结构的压缩包。入口在「更多」页的「校园」那块。
     */
    data object Xueshi : Route

    /**
     * 「学习通签到」：登录超星账号、填签到活动 id、按指定经纬度提交签到。
     *
     * 「伪造定位」在这一页是**换参数**而不是改系统定位（见 `ui/XxtScreen.kt` 的类头说明）：
     * 学习通只看请求里的 latitude / longitude / address 三个数，不看手机真实 GPS。
     *
     * 入口在「更多」页的「校园」那一块。
     */
    /**
     * 「跑步日志」：每一次刷跑（阳光跑 / 自由跑 / 活动跑）的结果都记在这里，
     * 附本周目标次数与进度。数据全在本机（`filesDir/run_log.jsonl`）。
     *
     * 入口是底部导航那一栏（2026-11-19 加）。
     */

    data object Xxt : Tab

    /**
     * 「自动校园跑」：配参数 → 生成轨迹 → 自检 → 提交到闪动校园。
     *
     * 设备指纹用本机派生（
un/DeviceId.kt），**不是随机数** ——
     * 闪动按「账号 + 设备」记账，一学期最多绑 3 台，随机 id 会让账号很快绑满。
     *
     * 入口在「更多」页的「校园」那一块。
     */
    data object Runs : Tab
    data object RunData : Route
    /** 多线程下载器（2026-10-23）：PCL2 CE 那套分段 Range，页面关掉任务就停。 */
    data object Downloader : Route
    data object NetLog : Route

    /// 胖乖生活：洗衣 / 热水 / 吹风机（登录 + 查设备）
    data object Pangguai : Route

    /**
     * 图书馆登录（智慧空间需要学号 + 统一认证密码 + **验证码**）。
     *
     * 为什么要有独立一页而不是弹窗：验证码是一张**图片**（服务器回裸 base64 的 JPEG），
     * 要留给用户看图、填字、错了再换一张的时间；弹窗容易误触关掉。
     */

    /**
     * 「局域网传文件」：同一个 WiFi 下的两台设备互传文件（发送 + 接收都在这一页）。
     *
     * 为什么是普通 [Route] 而不是 [Tab]：底部栏那五格早满了（见 [Lib]），
     * 而且互传是「偶尔用一次」的事。入口在「设置」页的「其他」那一块。
     *
     * 这一页的所有状态都**不进返回栈**、也不跨页面活着：临时 HTTP 服务只在
     * 人在这一页时开着（`ui/TransferScreen.kt` 的 `onDispose` 关掉它），
     * 所以这里没有任何参数要带 —— 地址是每次开服务现算的。
     */
    data object Transfer : Route
}

/**
 * 换页时动画的方向（用户 m09842 第 9 项）。
 *
 * - [FORWARD]：又进了一层（点课程详情、点设置），新页从右边滑进来、旧页往左退
 * - [BACK]：退回上一层，方向反过来
 * - [NONE]：没有「前后」关系的切换（切一级 Tab、冷启动），只做淡入淡出
 */
enum class NavAnim { NONE, FORWARD, BACK }

/**
 * 全应用共用的界面状态。
 *
 * ## 为什么只留这三个字段
 * 界面要跨页共享的东西其实就三样：**当前账号、当前学期、当前周**。
 * 别的（课程列表、成绩、任务）都由各自的 Flow 从 Room 里取 —— 放进这里会变成
 * 「两处真相」，一处改了另一处不刷新。这三个是例外，因为它们存在 SharedPreferences
 * 里、且**每一个页面都要读**（课表要按学期过滤、小组件要按周算、个人主页要显示账号）。
 *
 * ## 线程
 * 全部字段都是 Compose 的 `mutableStateOf`，**只能在主线程改**。数据层的 suspend
 * 方法在 IO 上跑完之后回到主线程再 `set`（见 [com.haut.assistant.ui.RootViewModel]）。
 */
class UiState {

    /** 当前账号。0 表示「没有账号 / 未登录」。 */
    var accountId by mutableStateOf(0L)
        internal set

    /** 当前账号的学号，显示用 */
    var studentNo by mutableStateOf("")
        internal set

    /** 当前账号显示名（昵称优先，没有就用学号） */
    var accountName by mutableStateOf("")
        internal set

    var avatarPath by mutableStateOf("")
        internal set

    /** 这个账号在教务域上有没有可用的会话 Cookie（不代表这次启动还活着） */
    var loggedIn by mutableStateOf(false)
        internal set

    /** 界面上「正在登录」用的进度标记 */
    var loggingIn by mutableStateOf(false)
        internal set

    /**
     * 最近一次「掉线后自动登录」的结果（用户 2026-10-15 要求的那条功能）。
     *
     * 空串 = 这一会儿没试过。个人主页那张登录状态卡把它显示出来，**成功与失败都照实说**
     * （成功是「已经自动登录了一次」，失败是教务怎么拒的），绝不偷偷重登完不吭声。
     */
    var autoReloginNote by mutableStateOf("")
        internal set

    /**
     * 登录走到哪一步了，给登录页在转圈下面显示。
     *
     * 四步与 `com.haut.assistant.net.LoginApi.Stage` 一一对应；空串表示没有正在进行的登录。
     * 之所以要有它：登录要打三四个请求（取登录页、取公钥、提交、确认会话），
     * 中间可能各花一两秒，只有一个转圈的话用户不知道是卡住了还是在干活。
     */
    var loginStep by mutableStateOf("")
        internal set

    /** 最近一次登录失败的原文，给登录页显示 */
    var loginError by mutableStateOf("")
        internal set

    var semester by mutableStateOf(com.haut.assistant.data.model.Semester("", ""))
        internal set

    /** 当前教学周，0 表示还没设置 */
    var week by mutableStateOf(0)
        internal set

    /**
     * 图书馆停在哪一格（0 智能图书馆 / 1 图书检索 / 2 预约）。
     *
     * ## 为什么放在这里而不是 `remember`
     * 图书馆的三个子页**不是路由**（见 [Route.Lib] 的说明），但「图书检索 → 一本书详情」
     * 会压一层路由；从详情页按返回时 `LibHomeScreen` 是重新进组合的，
     * `remember` 存的那一份会回到 0 —— 于是人落在了智能图书馆上，
     * 看着就像「返回把他踢回了首页」。放进这里才跨得过一层路由。
     */
    var libSub by mutableStateOf(0)
        internal set

    /** 「预约」里停在哪一层：我的 / 空间。同上，要跨路由活下来。 */
    var libMine by mutableStateOf(false)
        internal set

    var libRooms by mutableStateOf(false)
        internal set

    /**
     * 进图书馆之前停在哪一格。
     *
     * 图书馆这一页会把底部导航栏收掉（见 `ui/Shell.kt`），它左上那颗「返回上级」
     * 上到顶之后就该回到这里 —— 没有它，用户从图书馆出来只能重新找一遍自己在哪。
     */
    var libReturnTab by mutableStateOf<Route.Tab>(Route.Home)
        internal set

    /** 全局时间规则 —— 课表格、小组件、冲突检测都读它 */
    var timeRule by mutableStateOf(TimeEngine.TimeRule())
        internal set
}

/**
 * 手写的返回栈。
 *
 * ## 两个容易被忽略的规则
 * 1. **切 Tab 要清掉二级页**：从「课表 → 课程详情」切到「更多」再切回课表，
 *    用户期望看到的是课表本身，而不是还停在课程详情上。所以 [switchTab] 会把
 *    栈里除根之外的东西全丢掉。
 * 2. **同一页不要重复压栈**：详情页里点了个入口又跳到同一个详情页，按返回要一次
 *    退出去才对；如果压了两层，用户会觉得「返回键坏了」。所以 [push] 时若栈顶
 *    与目标相等就直接忽略（`data class` 的 equals 正好按参数比）。
 */
class Nav {

    private val stack = mutableStateListOf<Route>(Route.Timetable)   // 2026-11-19：打开软件默认落在课表

    /**
     * 这一次换页该怎么动（用户 m09842 第 9 项「优化切换/过渡动画」）。
     *
     * 为什么让 [Nav] 自己记而不是让 `ui/Shell.kt` 去比深度：**只有这里知道用户是按了
     * 返回还是又进了一层**。比深度在「push 一层再 pop 一层」时会猜错方向，
     * 动画就会往反方向滑，看着像卡了一下。默认 [NavAnim.NONE]（淡入淡出）。
     */
    var anim by mutableStateOf(NavAnim.NONE)
        private set

    /**
     * **进 AI 页之前停在哪一格**（2026-12-03 用户要求「进入工大 AI 后隐藏底部导航栏、
     * 保留左上角返回上一级（标签页）」）。
     *
     * AI 是底部的一级 Tab，但它进去之后要把底部栏收起来 —— 这时用户手里只剩左上角那颗
     * 返回箭头，退回去必须回到**原来那一格**，不能一律回课表（从「我的」进来的会被
     * 拽到课表，看着像点错了）。所以切 Tab 时把「上一个不是 AI 的 Tab」记在这里。
     */
    var lastTab by mutableStateOf<Route.Tab>(Route.Timetable)
        private set

    /** 当前页。Compose 读它会自动重组。 */
    val current: Route get() = stack.last()

    val depth: Int get() = stack.size

    fun canGoBack(): Boolean = stack.size > 1

    fun push(route: Route) {
        if (stack.last() == route) return
        stack.add(route)
        anim = NavAnim.FORWARD
    }

    /** 返回。返回 false 表示已经在根页，调用方可以自己决定要不要退到桌面。 */
    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        anim = NavAnim.BACK
        return true
    }

    /**
     * 切一级 Tab。
     *
     * 清栈是**故意**的：二级页属于它被打开时所在的那个 Tab，
     * 切走再切回应当回到 Tab 根（见类注释第 1 条）。
     */
    fun switchTab(tab: Route.Tab) {
        // 记下「上一个不是 AI 的 Tab」：AI 页左上角的返回箭头要回到这里（见 [leaveAi]）
        val prev = current
        if (prev is Route.Tab && prev != tab && prev != Route.AiChat) lastTab = prev
        stack.clear()
        stack.add(tab)
        // 同级横向切换不摆「进/退」的方向感 —— 五个 Tab 没有前后之分，滑动会误导
        anim = NavAnim.NONE
    }

    /**
     * 从 AI 页退回**进来之前那一格**。
     *
     * @return false 表示当前不在 AI 页（调用方自己拿主意）
     */
    fun leaveAi(): Boolean {
        if (current != Route.AiChat) return false
        val t = lastTab
        if (t == Route.AiChat) return false
        stack.clear()
        stack.add(t)
        anim = NavAnim.BACK
        return true
    }

    fun popTo(route: Route) {
        val i = stack.indexOf(route)
        if (i >= 0) {
            while (stack.size > i + 1) stack.removeAt(stack.lastIndex)
        }
    }
}

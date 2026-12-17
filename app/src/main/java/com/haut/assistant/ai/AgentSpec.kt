package com.haut.assistant.ai

/**
 * **AI 智能体的规则层**（2026-11-30）。
 *
 * 这里只放**判定与文本**：有哪两种模式、三档执行能力、三种授权策略、
 * 每种组合下 AI 能看见哪些工具、系统提示词怎么写、怎么从回答里解析调用。
 * 真正的执行在 [AgentTools]（读本应用数据）与将来的无障碍/文件层。
 *
 * ## 为什么把「能看见哪些工具」做成纯函数
 * 这是唯一一条安全边界：**模型只能调用 [availableTools] 给出的名字**。
 * 用纯函数算出来就能单测「无 ROOT 档永远看不到写文件工具」这类断言，
 * 而不是靠模型自觉 —— 提示词是建议，白名单才是墙。
 */
object AgentSpec {

    /** 两种对话模式。 */
    enum class Mode(val key: String, val label: String) {
        /** 普通：只聊天，不碰任何工具。 */
        NORMAL("normal", "普通模式"),

        /** Pro：允许调用工具（读本应用数据、查文件），按授权策略逐条确认。 */
        PRO("pro", "Pro 模式")
    }

    /** 三档执行能力。 */
    enum class Tier(val key: String, val label: String, val note: String) {
        /** 无 ROOT：只能读本应用自己的数据与「工作区」目录里的文件。 */
        NO_ROOT("noroot", "无 ROOT", "只读应用内数据与工作区文件，不改系统"),

        /** 无障碍：加上「点屏幕 / 开关应用」的能力（需你在系统里开启无障碍服务）。 */
        A11Y("a11y", "无障碍", "可点屏幕、开关应用；需要系统里的无障碍服务"),

        /** ROOT：加上系统文件读写（需手机已 root 并授权）。 */
        ROOT("root", "ROOT", "可读写系统任意文件；需要已 root 并授权")
    }

    /** 授权策略（逐条询问 / 全信任 / 全拒）。 */
    enum class Permission(val key: String, val label: String) {
        ASK("ask", "每次询问"),

        /**
         * **完全信任 = 原来的「免授权」**（2026-12-01 用户要求：两档合并成一个）。
         *
         * 语义：**任何操作都不再问** —— 移动/删除文件、点屏幕、装应用、取凭据明文，一路做到底。
         * 以前这里是两档（"完全信任"和"免授权"行为一样、只是名字不同），界面上却要用户挑一个，
         * 纯属自找困惑；现在只留这一档，标签直接写「完全信任（免授权）」。
         *
         * **这是最危险的一档**，界面必须写明风险（AI 会不经确认就改东西）。
         */
        TRUST("trust", "完全信任（免授权）"),

        DENY("deny", "不允许");

        companion object {
            /**
             * 老偏好兼容：`bypass` 读成 [TRUST]，未知值一律回 [ASK]（宁可多问一句，也不能悄悄放开）。
             */
            fun of(key: String): Permission = when (key.trim().lowercase()) {
                "trust", "bypass" -> TRUST
                "deny" -> DENY
                else -> ASK
            }

            /** 界面上能选的三档（**不含**已合并的 BYPASS）。 */
            val selectable: List<Permission> get() = listOf(TRUST, ASK, DENY)
        }
    }

    /** 工具会不会改东西（决定要不要询问、能不能在只读档里出现）。 */
    enum class Effect { READ, WRITE }

    /** 一个工具。 */
    data class Tool(
        val name: String,
        val title: String,
        val effect: Effect,
        /** 至少需要哪一档。 */
        val minTier: Tier,
        /** 需要的前提（写给人看，比如「需要先选工作区」）。 */
        val needs: String = ""
    ) {
        /** 会不会碰手机（屏幕/应用），只有无障碍以上才行。 */
        val touchesPhone: Boolean get() = name.startsWith("phone.")
        val touchesFiles: Boolean get() = name.startsWith("file.")
    }

    /**
     * 全部工具。
     *
     * 命名用 `域.动作`：`app.*` 读本应用数据、`file.*` 工作区文件、`phone.*` 屏幕与应用。
     */
    val TOOLS: List<Tool> = listOf(
        Tool("app.timetable", "查课表", Effect.READ, Tier.NO_ROOT),
        Tool("app.grades", "查成绩", Effect.READ, Tier.NO_ROOT),
        Tool("app.exams", "查考试倒计时", Effect.READ, Tier.NO_ROOT),
        Tool("app.homework", "查作业待办", Effect.READ, Tier.NO_ROOT),
        Tool("app.nextclass", "查下一节/明天第一节", Effect.READ, Tier.NO_ROOT),
        Tool("app.dayplan", "查某一天的全部课（今天/明天/周几，按上课时间排好）", Effect.READ, Tier.NO_ROOT),
        Tool("ask.user", "让用户做选择：给一句话 + 2–4 个选项，等用户点一个", Effect.READ, Tier.NO_ROOT,
            "可在设置里关掉"),
        Tool("app.freeroom", "查空教室", Effect.READ, Tier.NO_ROOT),
        Tool("xueshi.classify", "判断一条活动属于哪一类学时、给多少学时", Effect.READ, Tier.NO_ROOT),
        Tool("xueshi.parse", "把一整段活动文案解析成多条待入库记录", Effect.READ, Tier.NO_ROOT),
        Tool("app.weather", "查天气", Effect.READ, Tier.NO_ROOT),
        Tool("app.campusnet", "查校园网流量", Effect.READ, Tier.NO_ROOT),
        Tool("app.power", "查宿舍电费", Effect.READ, Tier.NO_ROOT),
        Tool("file.list", "列工作区文件", Effect.READ, Tier.NO_ROOT, "需要先选工作区"),
        Tool("file.read", "读工作区文件", Effect.READ, Tier.NO_ROOT, "需要先选工作区"),
        Tool("file.find", "在工作区里找文件", Effect.READ, Tier.NO_ROOT, "需要先选工作区"),
        Tool("file.readPath", "按绝对路径读一个文本文件", Effect.READ, Tier.NO_ROOT, "需要开「全部文件访问」"),
        Tool("security.login", "替用户登录图书馆/教务（要本机存过密码）", Effect.WRITE, Tier.NO_ROOT),
        Tool("file.batch", "一次调用执行多个文件操作（数组）", Effect.WRITE, Tier.NO_ROOT),
        Tool("app.calendar", "校历：第几周、这周起止", Effect.READ, Tier.NO_ROOT),
        Tool("file.watch", "改动前备份工作区清单", Effect.WRITE, Tier.NO_ROOT),
        Tool("file.restore", "对比备份清单，报出丢了的文件", Effect.READ, Tier.NO_ROOT),
        Tool("device.hostname", "本机 IP / 网络接口", Effect.READ, Tier.NO_ROOT),
        Tool("net.ping", "探测某主机端口是否连得上", Effect.READ, Tier.NO_ROOT),
        Tool("app.gradequery", "按课程名查单科成绩", Effect.READ, Tier.NO_ROOT),
        Tool("app.examtomorrow", "明天有没有考试", Effect.READ, Tier.NO_ROOT),
        Tool("file.sync", "工作区 ↔ 下载目录 单向复制", Effect.WRITE, Tier.NO_ROOT),
        Tool("phone.longpress", "长按屏幕（坐标或按文字找）", Effect.WRITE, Tier.A11Y),
        Tool("phone.scroll", "按比例滚动屏幕（up/down/left/right）", Effect.WRITE, Tier.A11Y),
        Tool("ai.summarize", "长文本规则压缩（省 token）", Effect.READ, Tier.NO_ROOT),
        Tool("task.add", "加一个定时任务（到点提醒或替你提问）", Effect.WRITE, Tier.NO_ROOT),
        Tool("task.agent", "定时跑一个工具（结果发通知，锁屏也执行）", Effect.WRITE, Tier.NO_ROOT),
        Tool("task.list", "列定时任务与下次触发时间", Effect.READ, Tier.NO_ROOT),
        Tool("app.appsize", "列已装应用与安装包体积（可筛名字）", Effect.READ, Tier.NO_ROOT),
        Tool("app.uninstall", "卸载应用（弹系统确认框）", Effect.WRITE, Tier.NO_ROOT),
        Tool("app.extractapk", "把某个应用的安装包提取到下载目录", Effect.WRITE, Tier.NO_ROOT),
        Tool("app.install", "安装本地 apk（弹系统安装器）", Effect.WRITE, Tier.NO_ROOT),
        Tool("net.fetch", "多线程分段下载，回保存路径（默认落 Download）", Effect.WRITE, Tier.NO_ROOT),
        Tool("app.open", "打开本应用内的某一页（课表/图书馆/校园跑入口/设置…）", Effect.READ, Tier.NO_ROOT),
        Tool("phone.deeplink", "打开深链，如 bilibili:// …（可带 pkg 兜底）", Effect.WRITE, Tier.A11Y),
        Tool("app.xueshi", "学时：汇总；给 text 则解析活动通知（apply=true 才入库）", Effect.WRITE, Tier.NO_ROOT),
        Tool("app.runstats", "闪动校园跑了多少次：今天跑没跑 + 最近记录与有效里程", Effect.READ, Tier.NO_ROOT),
        Tool("app.xxtgrades", "学习通课程清单（成绩要查教务：学习通没开放成绩接口）", Effect.READ, Tier.NO_ROOT),
        Tool("cal.ics", "把课表导出成 .ics（可导入系统日历）", Effect.WRITE, Tier.NO_ROOT),
        Tool("file.renameRule", "批量重命名：先预览(apply=false)，再执行(apply=true)", Effect.WRITE, Tier.NO_ROOT),
        Tool("file.search", "工作区全文搜索：回「文件:行号 那一行」", Effect.READ, Tier.NO_ROOT),
        Tool("log.export", "把诊断信息（网络日志/审计/崩溃/版本）打包成 zip，回路径", Effect.WRITE, Tier.NO_ROOT),
        Tool("office.new", "新建空 docx/xlsx/pptx", Effect.WRITE, Tier.NO_ROOT),
        Tool("office.doc", "把若干行写进 Word（# 开头当标题）", Effect.WRITE, Tier.NO_ROOT),
        Tool("office.sheet", "把二维数据写进 Excel（首行当表头）", Effect.WRITE, Tier.NO_ROOT),
        Tool("office.slides", "生成 PPT（每页标题 + 要点）", Effect.WRITE, Tier.NO_ROOT),
        Tool("office.read", "读 docx/xlsx/pptx 的文字", Effect.READ, Tier.NO_ROOT),
        Tool("office.toPdf", "把 docx/xlsx/pptx 的文字排成 PDF（Word→PDF）", Effect.WRITE, Tier.NO_ROOT),
        Tool("office.toWord", "PDF→Word：本机做不了（会如实说明）", Effect.READ, Tier.NO_ROOT),
        Tool("doc.list", "列出内置文档（协议 + 攻略）", Effect.READ, Tier.NO_ROOT),
        Tool("doc.search", "在全平台协议文档里搜关键词（回文件:行号）", Effect.READ, Tier.NO_ROOT),
        Tool("doc.read", "读某一份协议文档的一段", Effect.READ, Tier.NO_ROOT),
        Tool("cookie.list", "列出本机存着的各平台登录态（默认打码）", Effect.READ, Tier.NO_ROOT),
        Tool("cookie.get", "取某个平台的凭据；raw=true 且授权是信任/免授权才给明文", Effect.READ, Tier.NO_ROOT),
        Tool("event.add", "加事件规则：有通知/电量低/充电/亮屏/开机/网络切换时提醒或记下来", Effect.WRITE, Tier.NO_ROOT),
        Tool("event.list", "列事件规则与触发次数", Effect.READ, Tier.NO_ROOT),
        Tool("event.remove", "删除或暂停事件规则", Effect.WRITE, Tier.NO_ROOT),
        Tool("task.remove", "删除或暂停定时任务", Effect.WRITE, Tier.NO_ROOT),
        Tool("app.credit", "已修学分 / 本学期学分（培养方案要求多少学校不给）", Effect.READ, Tier.NO_ROOT),
        Tool("app.ranking", "专业排名（教务接口不给，会说清）", Effect.READ, Tier.NO_ROOT),
        Tool("app.notice", "抓校园门户的通知/新闻列表", Effect.READ, Tier.NO_ROOT),
        Tool("app.library", "图书馆借阅（要图书馆登录，没登会说清）", Effect.READ, Tier.NO_ROOT),
        Tool("app.card", "一卡通余额（没有公开接口，会说清）", Effect.READ, Tier.NO_ROOT),
        Tool("app.next", "现在该干什么：在上课/还剩多久/下一节几点", Effect.READ, Tier.NO_ROOT),
        Tool("app.free", "当前节次哪间教室空着", Effect.READ, Tier.NO_ROOT),
        Tool("remind.add", "加一个系统提醒（交给系统时钟）", Effect.WRITE, Tier.NO_ROOT),
        Tool("remind.list", "本应用记着的提醒", Effect.READ, Tier.NO_ROOT),
        Tool("device.storage", "内部/共享存储剩多少、最占地方的目录", Effect.READ, Tier.NO_ROOT),
        Tool("device.apps", "装了哪些应用（可按名字筛）", Effect.READ, Tier.NO_ROOT),
        Tool("device.brightness", "读/改屏幕亮度（改要改系统设置权限）", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.volume", "读/改媒体音量", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.clipboard", "读剪贴板（前台才读得到）", Effect.READ, Tier.NO_ROOT),
        Tool("device.clipboardSet", "把一段文本写进剪贴板（写完回读确认）", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.sensor", "读一次传感器（加速度/重力/陀螺/光照/距离/磁场/气压/计步）", Effect.READ, Tier.NO_ROOT),
        Tool("device.flashlight", "开/关手电筒（闪光灯）", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.toast", "弹一条系统提示（Toast）", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.vibrate", "振动一下（时长 20-2000ms）", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.notifyPost", "发一条本地通知", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.speak", "用系统 TTS 念一段话", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.keepScreen", "让屏幕常亮 1-10 分钟（可关）", Effect.WRITE, Tier.NO_ROOT),
        Tool("tool.pluginList", "看用户自写的工具插件", Effect.READ, Tier.NO_ROOT),
        Tool("tool.pluginAdd", "加/改一个自写工具（需设置里允许）", Effect.WRITE, Tier.NO_ROOT),
        Tool("tool.pluginDel", "删掉一个自写工具", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.sensors", "列这台设备有哪些传感器", Effect.READ, Tier.NO_ROOT),
        Tool("device.dnd", "开/关勿扰（all/priority/none/alarms；要勿扰权限）", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.ringer", "铃声模式：normal/vibrate/silent（改完回读）", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.media", "音量细调：stream=media/ring/alarm/call，percent 或 delta", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.notify", "读最近通知（要通知使用权，会说清）", Effect.READ, Tier.NO_ROOT),
        Tool("device.notifyList", "列最近可操作的通知（要通知使用权）", Effect.READ, Tier.NO_ROOT),
        Tool("device.notifyOpen", "点开某条通知（key 从 notifyList 来）", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.notifyReply", "直接回复某条通知（仅支持 RemoteInput 的应用）", Effect.WRITE, Tier.NO_ROOT),
        Tool("file.dedupe", "按大小+MD5 查重复文件", Effect.READ, Tier.NO_ROOT),
        Tool("file.sort", "按扩展名批量归类到子目录", Effect.WRITE, Tier.NO_ROOT),
        Tool("file.renameBatch", "批量改名（正则替换或加前缀编号）", Effect.WRITE, Tier.NO_ROOT),
        Tool("file.grep", "在文本文件里搜关键词（回文件名+行号）", Effect.READ, Tier.NO_ROOT),
        Tool("file.top", "体积最大的 N 个文件", Effect.READ, Tier.NO_ROOT),
        Tool("file.zipread", "直接读压缩包里某个文本条目（不解压）", Effect.READ, Tier.NO_ROOT),
        Tool("file.ziplist", "列压缩包里的条目（不解压）", Effect.READ, Tier.NO_ROOT),
        Tool("file.hash", "算文件哈希（MD5/SHA-1/SHA-256）", Effect.READ, Tier.NO_ROOT),
        Tool("net.read", "把网页抓成纯文本", Effect.READ, Tier.NO_ROOT),
        Tool("net.news", "工大新闻列表", Effect.READ, Tier.NO_ROOT),
        Tool("net.share", "分享文件（弹系统分享面板）", Effect.WRITE, Tier.NO_ROOT),
        Tool("memory.set", "记住一条偏好", Effect.WRITE, Tier.NO_ROOT),
        Tool("memory.get", "读记住的偏好（不给 key 就全列）", Effect.READ, Tier.NO_ROOT),
        Tool("file.rename", "给工作区里的文件改名（同一目录）", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.info", "读现在的时间/日期/电量/充电/网络/机型", Effect.READ, Tier.NO_ROOT),
        Tool("app.gpa", "算加权平均绩点、已修学分、挂科门数", Effect.READ, Tier.NO_ROOT),
        Tool("app.progress", "现在上到第几节、还剩多久下课、下一节几点", Effect.READ, Tier.NO_ROOT),
        Tool("file.stat", "查一个文件/目录的大小、权限、修改时间、路径", Effect.READ, Tier.NO_ROOT),
        // 文件卡片（2026-12-03 用户要求「AI 决定是否引用卡片，作为工具类」）：
        // 回答里只写路径不再自动生成卡片，模型要显式调这个工具，卡片才会挂在回答下面。
        Tool(
            "card.show",
            "把文件/图片作为卡片显示在回答下面（用户要点开、要看图时才用；path 用绝对路径）",
            Effect.READ, Tier.NO_ROOT, "path 必须是本机真实存在的绝对路径"
        ),
        Tool("file.du", "递归统计一个目录占多少空间（工作区或整盘）", Effect.READ, Tier.NO_ROOT),
        Tool(
            "file.abs",
            "整盘读写任意绝对路径（list/read/write/append/mkdir/delete/copy/move）",
            Effect.WRITE, Tier.NO_ROOT, "需要用户在设置里开「所有文件访问」并授权"
        ),
        Tool("file.write", "写/改工作区文件", Effect.WRITE, Tier.NO_ROOT, "需要先选工作区"),
        Tool("file.move", "在工作区里移动/改名", Effect.WRITE, Tier.NO_ROOT, "需要先选工作区"),
        Tool("file.mkdir", "在工作区里新建文件夹", Effect.WRITE, Tier.NO_ROOT, "需要先选工作区"),
        Tool("file.copy", "复制工作区里的文件（可复制进子目录）", Effect.WRITE, Tier.NO_ROOT, "需要先选工作区"),
        Tool("media.list", "列出相册里的照片/视频（只读，不删）", Effect.READ, Tier.NO_ROOT),
        Tool("media.scan", "按口径挑照片：截图 / 最早的 / 最大的（只读）", Effect.READ, Tier.NO_ROOT,
            "需要「照片和视频」权限"),
        Tool("media.delete", "请求删除上一步挑中的照片（系统确认框，用户点删除才真删）", Effect.WRITE,
            Tier.NO_ROOT, "需要「照片和视频」权限"),
        Tool("media.count", "数一下相册里现在还有多少张", Effect.READ, Tier.NO_ROOT, "需要「照片和视频」权限"),
        Tool("file.delete", "删工作区文件", Effect.WRITE, Tier.NO_ROOT, "需要先选工作区"),
        Tool("file.zip", "压缩工作区文件", Effect.WRITE, Tier.NO_ROOT, "需要先选工作区"),
        Tool("file.unzip", "解压工作区文件", Effect.WRITE, Tier.NO_ROOT, "需要先选工作区"),
        Tool("shell.run", "跑一段 sh 脚本（免 root，白名单命令）", Effect.WRITE, Tier.NO_ROOT,
            "需要在设置里打开「允许执行脚本」"),
        Tool("shell.runFile", "跑工作区里的 .sh 脚本文件", Effect.WRITE, Tier.NO_ROOT,
            "需要在设置里打开「允许执行脚本」"),
        Tool("net.download", "下载网络文件到下载目录", Effect.WRITE, Tier.NO_ROOT),
        Tool("apk.install", "安装下载好的 APK", Effect.WRITE, Tier.NO_ROOT, "会弹系统安装确认"),
        Tool("phone.open", "打开某个应用/页面", Effect.WRITE, Tier.A11Y, "按应用名或包名；需要无障碍档"),
        Tool("phone.screen", "读当前屏幕上的文字", Effect.READ, Tier.A11Y, "需要无障碍服务"),
        Tool("phone.wait", "等某个字出现在屏幕上（最多 15 秒）", Effect.READ, Tier.A11Y, "需要无障碍服务"),
        Tool("phone.shot", "截一张当前屏幕（存到手机里，W 开机密码/银行页截不到）", Effect.WRITE, Tier.A11Y,
            "需要无障碍服务 + Android 11 以上"),
        Tool("phone.look", "一步看清界面：截图 + 读出屏幕上所有文字（图会作为附件给模型）", Effect.READ, Tier.A11Y,
            "需要无障碍服务 + Android 11 以上"),
        Tool("phone.tap", "点屏幕上的某个控件", Effect.WRITE, Tier.A11Y, "需要无障碍服务"),
        Tool("phone.type", "往当前输入框写字", Effect.WRITE, Tier.A11Y, "需要无障碍服务"),
        Tool("phone.swipe", "滑动屏幕（翻页/拖动）", Effect.WRITE, Tier.A11Y, "需要无障碍服务"),
        Tool("phone.back", "按一次系统返回", Effect.WRITE, Tier.A11Y, "需要无障碍服务"),
        // ── 8.32.0：地图 / 流程 / 值守 / 协议提交 / 多模态 / 绘图与音频 / 反推提示词 ──
        Tool("app.map", "软件导航图：有哪些页面、有哪些工具（可按关键词筛）", Effect.READ, Tier.NO_ROOT),
        Tool("flow.add", "记一条跨应用流程（名字 + 步骤），以后能重跑", Effect.WRITE, Tier.NO_ROOT),
        Tool("flow.list", "列已记下的跨应用流程", Effect.READ, Tier.NO_ROOT),
        Tool("flow.remove", "删掉一条流程", Effect.WRITE, Tier.NO_ROOT),
        Tool("flow.run", "取出某条流程，按步骤一步步执行（会先给计划）", Effect.READ, Tier.NO_ROOT),
        Tool("watch.add", "加一条值守规则：某时段盯某应用的关键词通知", Effect.WRITE, Tier.NO_ROOT,
            "需要系统里的「通知使用权」"),
        Tool("watch.list", "列值守规则与命中次数", Effect.READ, Tier.NO_ROOT),
        Tool("watch.remove", "删一条值守规则", Effect.WRITE, Tier.NO_ROOT),
        Tool("watch.report", "值守报告：最近记到的通知", Effect.READ, Tier.NO_ROOT),
        Tool("protocol.list", "协议文档里的提交类接口：哪些已接通、哪些没接通", Effect.READ, Tier.NO_ROOT),
        Tool("protocol.submit", "直接提交数据（学习通签到 / 闪动自由跑；其余如实说没接通）", Effect.WRITE,
            Tier.NO_ROOT),
        // ── 校园平台读/签（2026-12-02）──
        Tool("xxt.signList", "学习通：列待签到的活动（课名、类型、活动 id）", Effect.READ, Tier.NO_ROOT,
            "需要先登录学习通"),
        Tool("xxt.signInfo", "学习通：看某次签到的要求（地点、坐标、范围）", Effect.READ, Tier.NO_ROOT,
            "需要 activeId"),
        Tool("xxt.signNow", "学习通：替他签到（可带经纬度与地址）", Effect.WRITE, Tier.NO_ROOT,
            "需要 activeId；位置签到要坐标"),
        Tool("xxt.login", "学习通：用账号密码登录并保存会话（密码只用于这一次）", Effect.WRITE, Tier.NO_ROOT),
        Tool("xxt.signByRoom", "学习通：按教室坐标签到（教室要先在 room.geo 教过）", Effect.WRITE, Tier.NO_ROOT,
            "需要教室号"),
        Tool("room.geo", "教室 → 经纬度：教一次、查一下（不传坐标就列出已知）", Effect.WRITE, Tier.NO_ROOT),
        Tool("device.geo", "读本机当前经纬度（系统最近一次定位）", Effect.READ, Tier.NO_ROOT),
        Tool("wanxiao.rooms", "完美校园：列某个学号绑定的房间", Effect.READ, Tier.NO_ROOT),
        Tool("wanxiao.bind", "完美校园：选定要查的房间", Effect.WRITE, Tier.NO_ROOT),
        Tool("wanxiao.power", "完美校园：查宿舍电费（余额/今天用量）", Effect.READ, Tier.NO_ROOT),
        Tool("pangguai.nearby", "胖乖：查附近店铺/设备（可给经纬度）", Effect.READ, Tier.NO_ROOT,
            "需要先登录胖乖"),
        Tool("pangguai.devices", "胖乖：查某个店铺里的设备", Effect.READ, Tier.NO_ROOT),
        Tool("pangguai.sendCode", "胖乖：发登录验证码", Effect.WRITE, Tier.NO_ROOT),
        Tool("pangguai.login", "胖乖：验证码登录（token 加密保存）", Effect.WRITE, Tier.NO_ROOT),
        // ── 改文件进阶（2026-12-02：diff / 回收站 / 检查点 / 编码 / 包内改）
        Tool("file.patch", "按 unified diff 改文件（可 dryRun 先看差量）", Effect.WRITE, Tier.NO_ROOT,
            "需要 name 与 diff"),
        Tool("file.trash", "把工作区文件移进回收站（不直接抹掉）", Effect.WRITE, Tier.NO_ROOT),
        Tool("file.trashList", "看回收站里有什么", Effect.READ, Tier.NO_ROOT),
        Tool("file.trashRestore", "从回收站恢复一个文件", Effect.WRITE, Tier.NO_ROOT),
        Tool("checkpoint.save", "给工作区文件存一份检查点（动手前快照）", Effect.WRITE, Tier.NO_ROOT),
        Tool("checkpoint.list", "列出最近的检查点", Effect.READ, Tier.NO_ROOT),
        Tool("checkpoint.restore", "从检查点还原文件", Effect.WRITE, Tier.NO_ROOT),
        Tool("file.readEnc", "按正确编码读文本（UTF-8/GBK/UTF-16），并说明是什么编码", Effect.READ, Tier.NO_ROOT),
        Tool("file.writeEnc", "按指定编码写文本（UTF-8/GBK/UTF-16，可选 BOM）", Effect.WRITE, Tier.NO_ROOT),
        Tool("file.zipwrite", "改压缩包里的一条文本（重新打包）", Effect.WRITE, Tier.NO_ROOT),
        // ── 目标 / 待办 / 技能 / 工作流 / 后台作业（2026-12-02 C1–C8）
        Tool("goal.set", "定一个跨天的目标（可拆步骤）", Effect.WRITE, Tier.NO_ROOT),
        Tool("goal.status", "看当前目标与进度", Effect.READ, Tier.NO_ROOT),
        Tool("goal.step", "把目标某一步标成做完", Effect.WRITE, Tier.NO_ROOT),
        Tool("goal.clear", "清掉当前目标", Effect.WRITE, Tier.NO_ROOT),
        Tool("todo.add", "加一条待办", Effect.WRITE, Tier.NO_ROOT),
        Tool("todo.list", "看待办清单", Effect.READ, Tier.NO_ROOT),
        Tool("todo.done", "把某条待办标成做完", Effect.WRITE, Tier.NO_ROOT),
        Tool("todo.clear", "清掉已做完的待办", Effect.WRITE, Tier.NO_ROOT),
        Tool("skill.save", "存一个技能（带参数的提示词 + 建议工具）", Effect.WRITE, Tier.NO_ROOT),
        Tool("skill.list", "列出技能", Effect.READ, Tier.NO_ROOT),
        Tool("skill.show", "看某个技能的模板", Effect.READ, Tier.NO_ROOT),
        Tool("skill.run", "按技能执行（填参数）", Effect.WRITE, Tier.NO_ROOT),
        Tool("skill.delete", "删一个技能", Effect.WRITE, Tier.NO_ROOT),
        Tool("workflow.run", "按依赖顺序跑一串工具（可 dryRun 预览）", Effect.WRITE, Tier.NO_ROOT),
        Tool("job.start", "把只读/下载任务放后台跑", Effect.WRITE, Tier.NO_ROOT),
        Tool("job.list", "看后台作业", Effect.READ, Tier.NO_ROOT),
        Tool("job.output", "看某个后台作业的结果", Effect.READ, Tier.NO_ROOT),
        Tool("job.kill", "停掉后台作业", Effect.WRITE, Tier.NO_ROOT),
        Tool("ai.health", "测一下模型服务连不连得上、多少毫秒", Effect.READ, Tier.NO_ROOT),
        Tool("mcp.save", "配一个 MCP 端点（http JSON-RPC，token 加密存）", Effect.WRITE, Tier.NO_ROOT),
        Tool("mcp.list", "看 MCP 端点提供了哪些工具", Effect.READ, Tier.NO_ROOT),
        Tool("mcp.call", "调用 MCP 的一个工具", Effect.WRITE, Tier.NO_ROOT),
        Tool("qr.make", "把一段文字生成二维码 PNG 放进工作区", Effect.WRITE, Tier.NO_ROOT),
        Tool("qr.decode", "识别图片里的二维码/条码（不占相机）", Effect.READ, Tier.NO_ROOT),
        Tool("cal.add", "打开系统日历并预填事件（用户自己点保存）", Effect.WRITE, Tier.NO_ROOT),
        Tool("file.pdf", "看 PDF 页数/页面大小，可把某页渲染成 PNG", Effect.WRITE, Tier.NO_ROOT),
        Tool("prompt.save", "存一条提示词预设（额外规则）", Effect.WRITE, Tier.NO_ROOT),
        Tool("prompt.list", "列出提示词预设", Effect.READ, Tier.NO_ROOT),
        Tool("prompt.use", "启用/取消一条提示词预设", Effect.WRITE, Tier.NO_ROOT),
        Tool("media.probe", "看音视频：时长/尺寸/响度走势，视频还能抽帧当附件", Effect.READ, Tier.NO_ROOT),
        Tool("web.browse", "打开网页并读成文字（可走系统浏览器或直接抓取）", Effect.WRITE, Tier.NO_ROOT),
        Tool("web.feed", "像真人一样刷信息流：连续上滑 N 次并把看到的内容收集起来", Effect.WRITE, Tier.A11Y,
            "需要无障碍服务"),
        Tool("draw.image", "画图：柱状/折线/饼图/流程图 → PNG", Effect.WRITE, Tier.NO_ROOT),
        Tool("audio.make", "生成音频：提示音/旋律/节拍器/白噪声 → WAV", Effect.WRITE, Tier.NO_ROOT),
        Tool("video.make", "生成视频：图片序列 + 字幕 → MP4（H.264，无配音）", Effect.WRITE, Tier.NO_ROOT),
        Tool("project.check", "工程体检：认类型、查缺文件、给电脑上的打包命令（不代编）", Effect.READ, Tier.NO_ROOT,
            "要给工程目录的绝对路径"),
        Tool("prompt.back", "反推提示词：从文字/图片特征/音视频元数据生成可复用的提示词", Effect.READ, Tier.NO_ROOT),
        Tool("file.writeMany", "一次写多个文件（files 数组）", Effect.WRITE, Tier.NO_ROOT, "需要先选工作区"),
        Tool(
            "file.multi",
            "一次改多个文件：新建/写入/追加/改内容/删除/移动/复制/建目录（可 dryRun 先预览）",
            Effect.WRITE, Tier.NO_ROOT, "需要先选工作区；绝对路径要开「所有文件访问」"
        ),
        Tool("file.zipopen", "把压缩包临时解到缓存目录，直接读里面的文件（不落工作区）", Effect.READ, Tier.NO_ROOT),
        Tool("file.invalid", "找出/清掉 (invalid) 这类系统兜底文件（delete=true 才删）", Effect.WRITE, Tier.NO_ROOT,
            "需要先选工作区"),
        Tool("agent.spawn", "子代理：把几个小问题并行问一遍（最多 8 个，可设置）", Effect.READ, Tier.NO_ROOT),
        Tool("sys.file", "读写系统任意文件", Effect.WRITE, Tier.ROOT, "需要 ROOT")
    )

    /**
     * 当前设置下 AI 能用的工具。
     *
     * 三条规则的顺序：**模式**（普通模式一个都不给）→ **档位**（不够就看不到）→ **授权**（全拒就不给写）。
     */
    /** 当前生效的插件工具（用户自写），提示词与白名单都从 [PluginRegistry] 取。 */
    fun pluginTools(): List<Tool> = PluginRegistry.enabled().map {
        Tool(
            it.name,
            it.title + (if (it.desc.isBlank()) "" else "（" + it.desc + "）"),
            if (it.write) Effect.WRITE else Effect.READ,
            Tier.NO_ROOT
        )
    }

    fun availableTools(
        mode: Mode,
        tier: Tier,
        permission: Permission,
        shellOn: Boolean = false,
        /** 「让用户做选择」这个工具是否开着（2026-12-01 用户要求可关）。 */
        askOn: Boolean = true,
        /** 子代理开关（关了 `agent.spawn` 就不在名单里）。 */
        subAgentsOn: Boolean = true,
        /** 被关掉的工具域（2026-12-02 H6）：`phone`、`net` 这种前缀。 */
        disabledDomains: Set<String> = emptySet(),
        /**
         * **被逐个关掉的工具名**（2026-12-03，技能/工具管理器里的复选框）。
         *
         * 与 [disabledDomains] 并存：域开关是「整组一下关掉」，这里是一颗一颗关。
         * 关掉的工具**根本不进名单、也不写进提示词** —— 与 shell / ask 同一规矩，
         * 不是"给了再拦"（那样模型会反复去调一个注定失败的工具）。
         */
        disabledTools: Set<String> = emptySet(),
        /** 计划模式（2026-12-14）：只给只读工具，写的一个都不出现。 */
        planMode: Boolean = false
    ): List<Tool> {
        if (mode == Mode.NORMAL) return emptyList()
        val order = listOf(Tier.NO_ROOT, Tier.A11Y, Tier.ROOT)
        val myLevel = order.indexOf(tier)
        val builtin = TOOLS.filter { t ->
            // 脚本执行是单独开关：没开就**根本不出现**在名单里（不是给了再拦）
            if ((t.name == "shell.run" || t.name == "shell.runFile") && !shellOn) return@filter false
            if (t.name == "ask.user" && !askOn) return@filter false
            if (t.name == "agent.spawn" && !subAgentsOn) return@filter false
            // 单颗开关（管理器里勾掉的）
            if (disabledTools.contains(t.name)) return@filter false
            // 计划模式：写工具根本不进名单（给了再拦会让模型反复试）
            if ((planMode || PlanMode.cached()) && t.effect == Effect.WRITE) return@filter false
            // 域级开关：`phone.*` 被关就整组不出现（不是给了再拦）
            if (disabledDomains.isNotEmpty() &&
                disabledDomains.contains(t.name.substringBefore('.'))
            ) return@filter false
            order.indexOf(t.minTier) <= myLevel &&
                !(permission == Permission.DENY && t.effect == Effect.WRITE)
        }
        // 用户自写的插件工具（2026-12-02）：只读/写按插件自己的标记，域开关按 `my` 前缀一并生效
        val plugins = if (disabledDomains.contains("my")) emptyList()
        else pluginTools().filterNot { disabledTools.contains(it.name) }
        return builtin + plugins
    }

    /** 这次调用要不要先问用户（纯判定）。 */
    /**
     * 这一步要不要先问用户。
     *
     * **2026-12-03 用户要求：只有调用真机（`phone.*` / `device.*`）才确认。**
     * 以前任何 `Effect.WRITE` 都要问，于是写工作区文件、改学习通签到状态也弹框，
     * 一次任务被确认十几次。现在：
     * - `phone.*`（点屏幕、输入、滑动、装/开应用）与 `device.*`（音量、亮度）→ 问；
     * - 其它写操作（文件、网络提交、xxt 签到）→ **不问，直接做**；
     * - `TRUST` 一律不问；`DENY` 时写工具根本不在白名单，走不到这里。
     */
    fun needsConfirm(tool: Tool, permission: Permission): Boolean = when (permission) {
        Permission.TRUST -> false
        Permission.DENY -> false
        Permission.ASK -> tool.name.startsWith("phone.") || tool.name.startsWith("device.")
    }

    /**
     * 系统提示词。
     *
     * 写清三件事：能用哪些工具、调用怎么标、**做不到的别装**。
     */
    fun promptFor(
        mode: Mode,
        tier: Tier,
        permission: Permission,
        workspace: String,
        deepThink: Boolean,
        webSearch: Boolean,
        /** 脚本开关（开了才把 shell.* 写进提示词）。 */
        shellOn: Boolean = false,
        /** 「让用户做选择」是否开着。 */
        askOn: Boolean = true,
        /** 子代理开关（关掉时 agent.spawn 不出现）。 */
        subAgentsOn: Boolean = true,
        /** 精简版：工具索引只列名字（2026-12-02 提速）。 */
        slim: Boolean = false,
        /** 被逐个关掉的工具名（2026-12-03）。 */
        disabledTools: Set<String> = emptySet(),
        /** 计划模式（2026-12-14）：提示词里加一段「只读、先出方案」。 */
        planMode: Boolean = false
    ): String {
        // **五段结构**（2026-12-03 用户要求压缩 50%–70%）：角色/规则/工具索引/输出/按需文档。
        // 长内容（手机 SOP、文件整理、办公细节、校园登录、功能清单）全部外置到
        // assets/protocol/攻略-*.md，用 doc.read 现查现用，不占常驻 token。
        val sb = StringBuilder()
        sb.append("# 角色与硬约束\n")
        sb.append("你是「河南HAUT」的智能体。学生问什么答什么，答不上来说答不上来。\n")
        sb.append("模式 ").append(mode.label).append("；能力 ").append(tier.label)
        sb.append("；授权 ").append(permission.label)
        if (workspace.isNotBlank()) sb.append("；工作区 ").append(workspace)
        sb.append("。\n")
        sb.append(if (deepThink) "- 这次要深度思考：先结论，再理由与步骤。\n" else "- 先结论，尽量短。\n")
        if (webSearch) sb.append("- 允许联网，引用要注明来源。\n")
        sb.append("- 只调下表工具，别的名字视为不存在；不编造工具没返回的数据；做不到就说做不到。\n")
        sb.append("- 本机事实（电量、时间、网络、通知、文件、课表）先调工具再回答，不凭印象。\n")
        if (mode == Mode.NORMAL) {
            sb.append("- 普通模式不调任何工具；必须查数据时让用户切到 Pro 模式。\n")
            // 2026-12-11 修：模拟器截图里它答「AI 模型运行在云端，读不到设备电量」——
            // 普通模式确实不调工具，但把「没开工具」说成「跑在云端、没有能力」是假话：
            // 这个应用是本机装的，Pro 模式下 `device.info` 就能读到电量。
            sb.append("- 问到本机情况（电量、时间、网络、通知、文件、课表）时，直说「切到 Pro 模式我能直接查」，")
            sb.append("不许说「我运行在云端」「我无法访问设备」这类话。\n")
            return sb.toString()
        }
        val tools = availableTools(mode, tier, permission, shellOn, askOn, subAgentsOn, disabledTools)
        if (tools.isEmpty()) {
            sb.append("- 当前没有可用工具。\n")
            return sb.toString()
        }

        sb.append("\n# 工具调用与决策规则\n")
        sb.append("- 格式：单独一段围栏 ```tool\\n{\"tool\":\"名字\",\"args\":{}}\\n```，一轮一个。\n")
        sb.append("- 查询（课表/成绩/文件/文档…）直接用工具，不要 plan。\n")
        sb.append("- 多步写操作先用 ```plan 列 3–6 步，用户点「开始执行」后再做；失败也发 plan 说明补救。\n")
        sb.append("- 会改动真机的 phone.* / device.* 先确认；用户允许后继续拿到结果。\n")
        sb.append("- app.dayplan 开头的「明天（周三）」就是结论，照它说，别自己换算星期几。\n")
        sb.append("- 整理/移动/改名类请求必须真的调工具，不能只给计划。\n")
        if (askOn) sb.append(
            "- 缺关键信息或有两个以上合理做法 → ask.user{question,options}（2–4 个具体选项），别用文字反问。\n"
        )
        sb.append("- 操作手机：做一步看一步（look→一个动作→wait→look），失败换 desc/id，不连点。\n")
        sb.append("- 用户说「记住」用 memory.set；跨天目标 goal.set/step；零碎事 todo.add。\n")
        sb.append("- 一次提问最多 ").append(AgentLoop.MAX_ROUNDS).append(" 步；做不完就说卡在哪。\n")
        if (subAgentsOn) sb.append("- 互不相干的小事可 agent.spawn{tasks:[…]}（≤8，只读工具）。\n")
        if (shellOn) sb.append("- 脚本：file.write 写 .sh，再 shell.runFile；小命令 shell.run。\n")

        sb.append("\n# 工具索引\n")
        if (slim) {
            tools.chunked(6).forEach { row ->
                sb.append("- ").append(row.joinToString("、") { it.name }).append("\n")
            }
        } else {
            for (t in tools) {
                sb.append("- ").append(t.name).append(' ').append(shortText(t.title, 20))
                if (t.effect == Effect.WRITE && (t.name.startsWith("phone.") || t.name.startsWith("device."))) sb.append("【确认】")
                sb.append("\n")
            }
        }

        sb.append("\n# 输出格式\n")
        sb.append("- 结论先行；代码用 ```语言 围栏；小标题 ##，列表 -，强调 **粗**。\n")
        sb.append("- 不贴网页源码/CSS；联网内容自己读成一句话。\n")
        sb.append("- 文件写路径；要用户点开就 card.show{path}，只提名字别调它。\n")
        sb.append("- 只有写操作计划才用 ```plan，查询/解释/闲聊不用。\n")

        sb.append("\n# 按需加载（先 doc.read 再答，别把长文塞进回答）\n")
        sb.append("- 手机操作SOP → doc.read{doc=\"攻略-手机操作SOP.md\"}\n")
        sb.append("- 文件整理格式 → doc.read{doc=\"攻略-文件整理格式.md\"}\n")
        sb.append("- 办公工具 → doc.read{doc=\"攻略-办公工具.md\"}\n")
        sb.append("- 校园平台登录 → doc.read{doc=\"攻略-校园平台登录.md\"}\n")
        sb.append("- App 功能 FAQ → doc.read{doc=\"攻略-App功能FAQ.md\"}\n")
        return sb.toString()
    }

    /** 工具索引里的用途截断（省常驻 token）。 */
    private fun shortText(s: String, n: Int): String {
        val head = s.substringBefore("（").trim()
        if (head.length in 4..n) return head
        if (s.length <= n) return s
        return s.take(n).trimEnd('（', '，', '、', '/', '…', '：', '+', ' ') + "…"
    }


    /** 一次工具调用。 */
    data class Call(val tool: String, val argsJson: String)

    /**
     * 从回答里解析工具调用块。
     *
     * 只认 ```` ```tool ```` 围起来的 JSON，且 `tool` 字段必须在白名单里；
     * 其余一律忽略（**不猜**：模型写错格式就当它没调用）。
     */
    /**
     * **一次把回答里所有的工具调用都解析出来**（2026-12-01 用户要求「等 AI 完全思考后才会进行操作」）。
     *
     * 以前每轮只取第一个调用：模型一口气说了三件事，也得一轮一轮来，既慢又容易被打断。
     * 现在：一次解析出 N 个（上限 6 个，防止模型灌一屏），**排在流式回答结束之后**顺序执行。
     */
    fun parseCalls(answer: String, allowed: List<Tool>): List<Call> {
        if (answer.isBlank() || allowed.isEmpty()) return emptyList()
        val out = ArrayList<Call>()
        val re = Regex("```tool\\s*([\\s\\S]*?)```")
        for (m in re.findAll(answer)) {
            val one = parseCall("```tool" + m.groupValues[1] + "```", allowed) ?: continue
            if (out.none { it.tool == one.tool && it.argsJson == one.argsJson }) out.add(one)
            if (out.size >= 6) break
        }
        // 没有围栏时退回老逻辑（单条）
        if (out.isEmpty()) parseCall(answer, allowed)?.let { out.add(it) }
        return out
    }

    /**
     * **一轮里能连着执行几个调用**（2026-12-02 用户要求「允许一次调用多个工具，提升效率」）。
     *
     * 规则很简单，但理由要说清：
     * - **手机动作**（`phone.*`）永远只做第一个 —— 用户要的「看一步走一步」就是它，
     *   一口气点三下等于闭着眼睛操作；
     * - `ask.user` 会弹卡片等人，也必须是这一轮唯一一个（后面的一起停下来等）；
     * - 其余（读数据、写文件、画图…）最多 **4 个**：再多一个回答里塞不下，
     *   而且模型经常把同一个动作写两遍（解析那层已经去重，这里再夹一道）。
     */
    fun pickBatch(calls: List<Call>): Int {
        if (calls.isEmpty()) return 0
        var n = 0
        for (c in calls) {
            if (c.tool.startsWith("phone.") || c.tool == "ask.user") {
                return if (n == 0) 1 else n
            }
            n++
            if (n >= 4) break
        }
        return n.coerceAtLeast(1)
    }

    fun parseCall(text: String, allowed: List<Tool> = TOOLS): Call? {        val re = Regex("```tool\\s*([\\s\\S]*?)```")
        val body = re.find( text )?.groupValues?.get(1)?.trim() ?: return null
        val o = runCatching { org.json.JSONObject(body) }.getOrNull() ?: return null
        val name = o.optString("tool").trim()
        if (name.isEmpty()) return null
        if (allowed.none { it.name == name }) return null
        val args = o.optJSONObject("args")
        return Call(name, args?.toString() ?: "{}")
    }

    /** 「让用户选」的一次请求。 */
    data class Ask(val question: String, val options: List<String>)

    /**
     * 解析 `ask.user` 的参数（纯逻辑，可单测）。
     *
     * 认 `question` + `options` 数组；**少于 2 个选项就当没问**（回 null），
     * 免得界面上出现只有一颗「好」的假选择。选项最多留 4 个、每个截 20 字，防模型写小作文。
     */
    fun parseAsk(argsJson: String): Ask? {
        val o = runCatching { org.json.JSONObject(argsJson) }.getOrNull() ?: return null
        val q = o.optString("question").trim()
        val arr = o.optJSONArray("options") ?: return null
        val opts = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val t = arr.optString(i).trim()
            if (t.isNotEmpty()) opts.add(if (t.length <= 20) t else t.take(20) + "…")
            if (opts.size >= 4) break
        }
        if (q.isEmpty() || opts.size < 2) return null
        return Ask(q, opts)
    }

    /** 调用时给人看的一句：`正在查课表…`。 */
    fun progressText(tool: String): String {
        val t = TOOLS.firstOrNull { it.name == tool }
        return if (t == null) "正在执行 $tool…" else "正在" + t.title + "…"
    }
}

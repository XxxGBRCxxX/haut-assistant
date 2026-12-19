package com.haut.assistant.ui

import com.haut.assistant.BuildConfig

/** 关于页使用的参考项目与历史版本日志，数据与页面分开维护。 */

internal val REFERENCE_PROJECTS = listOf(
    "明途助手（工作区内项目）—— 开屏节奏与无障碍交互设计参考。",
    "AneryCoft/course_helper —— 学习通课程 cpi、签到与活动列表参数参考。",
    "FEFKNCQ/xuexitong-plus —— 学习通章节树、knowledge/cards 与 mArg 任务点解析参考。",
    "LnYo-Cly/ChaoXingAutoSign、yuban10703/chaoxingsign —— 签到接口流程参考。",
    "其他校园平台协议来自公开页面、协议文档与实测记录，仅用于只读兼容。"
)

internal val VERSION_LOGS: List<Pair<String, List<String>>>
    get() = listOf(
        updateTitle(BuildConfig.VERSION_NAME) to UPDATE_LOG.take(UPDATE_LOG_CURRENT),
        "9.78.51" to listOf(
            "快递扫描只认快递短信，外卖扫描只认外卖短信。",
            "快递识别结果改成卡片列表，与外卖页样式一致。",
            "新增运营商短信扫描，按流量话费套餐分类显示。",
            "完美校园缴费改为打开官方页面，不再使用过期票据。",
            "U校园支持账号原生登录，书架选课并保存追踪课程。",
            "统一登录新增U校园密码，课程详情补上签到任务。",
            "我的页学习通收件箱改为显示最新一封邮件。",
            "我的页新增图书馆预约借阅请假违纪场地考试等卡片。",
            "我的页新增节日节气体测BMI狐友热门下载校历卡片。",
            "我的页右上角可隐藏添加和调整顺序，默认全显示。",
            "校园网已连未登录时自动登录，信息中心显示刷新进度。",
            "AI通话修复重复编码，更多页新增工具分类并调整体育。",
        ),
        "9.78.50" to listOf(
            "电费按小时缓存，宿舍水电可手动刷新立即更新。",
            "学习通课程、签到活动、作业考试和收件箱按小时缓存。",
            "学习通各页与更多组件都支持手动刷新，失败时显示旧缓存。",
            "开屏动画换成收敛进度，总时长压到零点三秒以内。",
            "水电与学习通缓存补编解码测试，筛选和空值不丢数据。"
        ),
        "9.78.49" to listOf(
            "开屏动画压缩到零点三秒，移除今天怎么过与更多页追踪条。",
            "快递短信扫描后在下方列出识别明细，扫到就能看到。",
            "U 校园加入统一登录入口，课程改为从最近入口选择读取。",
            "消息中心新增搜索、时间排序与按日期分组显示。",
            "更多页改按学习校园生活体育分类，可折叠并长按拖动排序。",
            "新闻通知宣讲双选会与站内检索合并成信息中心，天气独立。",
            "校内数据整点缓存一小时，减少反复请求与等待。",
            "狐友热门支持搜索、热度时间排序和下一页加载。",
            "学习通课程可单独打开，只拉这一门的作业考试与任务点。",
            "门户公开信息学工档案改原生协议页，AI 对话与悬浮球自动换票。",
            "AI 通话支持自动登录、截图语音与屏幕共享，语音不再回录。"
        ),
        "9.78.48" to listOf(
            "开屏动画与关于页分区上线，体测支持 Cookie 登录。",
            "快递页改版与快递100 Key、U 校园只读追踪、请假销假本机演练。",
            "新增校园/图书馆入口与完美校园 H5 加密下单，学习通活动补 57。"
        ),
        "9.78.47" to listOf(
            "校园跑按本人计入记录计次并修复记录页状态显示，新增校园资讯与校招日历。",
            "开屏动画、体测 Cookie 登录、关于页分区、快递100 Key 与 U 校园追踪等能力补入。"
        ),
        "9.78.46" to listOf(
            "学习通课程扫描补上 cpi、enc、openc 与新版作业/考试/章节入口，修复 20 门课待办扫不到。",
            "任务点改为读取章节树 id=cur数字 与 knowledge/cards 的 mArg 附件 JSON。",
            "扫描签到先查活动详情补课程号与班级号，并携带 fid 与 appType=15。"
        ),
        "9.78.45" to listOf(
            "学习通扫描兼容新版作业/考试/任务点入口，新增逐门进度、扫描签到与收件箱分页。",
            "校园网认证门户允许明文访问，修复没有用户名时的流量读取并自动换算单位。",
            "校园跑次数兼容汇总与有效记录计数、字符串状态与小数距离。"
        ),
        "9.78.44" to listOf(
            "体测中心支持录入原始数据、计算 BMI 并显示总分与折线图。",
            "我的页新增水电、天气、校园网、学习通、快递、外卖、考试与下一节课信息卡。",
            "课表完整课程名换行、空教室分页筛选、狐友热门头像与配图详情。"
        ),
        "9.78.43" to listOf(
            "用真实会话复核体测 H5 查询链路，修复总分浮点显示误差。",
            "补全工大体质监测协议中的 checkLogin 与 Cookie 查询说明。"
        ),
        "9.78.42" to listOf(
            "体测中心接入工大体质监测登录与历年成绩查询。",
            "完美校园支持短信验证码登录，趣智校园支持只读余额查询。"
        )
    )

/** 功能分组：只改变展示分类，不改变 FEATURES 的顺序与介绍图前十六格的一致性。 */
internal fun groupedFeatures(): List<Pair<String, List<String>>> {
    val learning = mutableListOf<String>()
    val campus = mutableListOf<String>()
    val library = mutableListOf<String>()
    val account = mutableListOf<String>()
    for (line in FEATURES) {
        when {
            line.contains("图书馆") || line.contains("图书") || line.contains("座位") ||
                line.contains("预约") || line.contains("违约") || line.contains("封禁") -> library += line
            line.contains("账号") || line.contains("登录") || line.contains("凭据") ||
                line.contains("自动登录") -> account += line
            line.contains("校园") || line.contains("桌面小组件") || line.contains("局域网") -> campus += line
            else -> learning += line
        }
    }
    return listOf(
        "教务与学习" to learning,
        "校园生活与服务" to campus,
        "图书馆与空间" to library,
        "账号与工具" to account
    ).filter { it.second.isNotEmpty() }
}

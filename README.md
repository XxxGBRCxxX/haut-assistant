# 工大小助手

> 河工大学生的教务与校园助手，带一个会动手的 AI

![platform](https://img.shields.io/badge/platform-Android-22c55e) ![stack](https://img.shields.io/badge/stack-Kotlin-94a3b8) ![stack](https://img.shields.io/badge/stack-Jetpack%20Compose-94a3b8) ![stack](https://img.shields.io/badge/stack-Room-94a3b8) ![stack](https://img.shields.io/badge/stack-OkHttp-94a3b8)

![工大小助手](docs/screenshots/01.png)

## 简介

面向河南工业大学学生的第三方教务与校园助手，Kotlin + Compose 原生实现。用统一身份认证登进正方教务后，课表、成绩与绩点、考试安排、图书馆借阅与座位预约都能在手机上办；近期主体扩成内置「工大 AI」，用一句话调本地工具查教务、管文件、建定时任务。学习通、闪动校园、iTEST 等平台只读汇总到学习仪表盘，统一登录把多平台账号收进一张表；新增狐友今日热门、今天怎么过、体测中心、校园网一键登录与消息中心规则引擎；快递查询支持多家驿站与快递公司的取件码本机保存、全屏大字查看和消息中心联动，短信自动识别取件码/出库码/快递单号与美团/饿了么/京东外卖配送跟进。纯本地执行、无中转服务器，当前 9.80.50（唯一完整版，只保留这一份最新安装包）。支持完美校园密码与短信验证码登录、App 内官方缴费页、快递官方网页登录、趣智校园只读查询与中国大学 MOOC 原生公开课程搜索；体测中心接入工大体质监测历年体测成绩查询。界面统一为现代简约卡片风格。新增我的页面常用信息卡片、体测原始数据与 BMI 折线图、狐友图文详情、取件码大图与登录页自动收起、空教室分页筛选搜索；学习统计更名为数据中心。本版补入开屏动效与关于页分区、体测 Cookie 登录、快递页改版与快递100 Key、U 校园只读课程追踪、我的页信息占位懒加载、请假销假本机演练、校园/图书馆入口及完美校园 H5 加密下单；协议文档新增校内入口与学工演练，并补全完美校园 H5 支付附录。本批新增信息中心（新闻、通知、宣讲会、双选会、消息与站内检索合并）并按小时缓存，天气独立；消息中心支持搜索、排序与日期分组，更多页支持一级分类、折叠与长按拖拽，狐友热门可搜索排序翻页，学习通课程可单独拉取作业、考试与任务点，U 校园改为统一登录入口与课程入口 GUI 选择，门户/信息公开/学工档案改原生协议页，AI 对话、悬浮球与通话支持自动换票重试、语音、截图与共享屏幕。本批把电费（宿舍水电、仪表盘、我的页水电卡与更多页组件）和学习通课程、签到活动明细、单课作业/考试/任务点、收件箱统一接入一小时缓存，支持页内与入口手动刷新，失败回退旧数据并显示缓存时间；开屏换成总时长 285ms 的单进度线收束动画。本批新增快递/外卖短信分离扫描与运营商短信、U校园 SSO 登录与书架选课、我的页 13 类新卡片及可编辑布局、校园网自动登录、信息中心刷新进度、学习通课程签到任务与完美校园官方缴费兜底。本批接入读者服务协议页，重构胖乖店铺→设备预约并联动我的页，统一登录并发化，学习通签到按钮与 U校园任务点进度，我的页支持长按编辑与相似分组，新增四六级查询和考证日历提醒。本批修复四六级配置编码，刷题宝典支持导入学习通导出助手题库与 Web 同款筛选、随机种子和判分规则，新增后台提醒守护与设置自检，并清理 GitHub 旧版本仅留最新。本批重构 AI 语音与视频通话，支持实时转文字、停顿自动提交、朗读打断与续听、视频抓拍与屏幕共享截图附件，修复无法对话并复用 AI 悬浮窗上下文。本批将整个应用 UI 控件、布局与主题统一为 HautSchedule 风格：种子色 #4F6BED、24dp 卡片、纯 surface 顶栏与页面底、16dp 输入框、12dp 筛选标签、72dp 底部导航。本批完善 AI 通话视频与屏幕共享：视频按 EXIF 转正与 1024px 压缩上传，屏幕共享改用 MediaProjection 授权与前台截屏服务，上传失败显示真实原因并按需走 WebVPN。本批启动逐批推进：第一批视觉统一参考 youwu，在 HautSchedule 大圆角体系上改为暖纸底配纯白卡片、纯黑底配石墨卡片；校园分组卡与入口行统一成标准共用件，课表去掉整页渐变，悬浮导航收轻并补细描边。本批为第二批：快递页新增驿站分组取件码、已取落盘与最近快递筛选；抢课页新增余量/已满筛选、排序与余量统计；快递、抢课任务、冲突规则与取件身份码页统一为紧凑顶栏与纸面卡片。本批完成学习通签到、待办、图书馆预约、预约助手、自动校园跑、AI 设置、通知中心视觉统一，并新增校园网一键连接器：无 Wi-Fi 先打开 WLAN 并请求 STU_HAUT，已连接未认证直接认证，所有请求绑定校园 Wi-Fi 网络。本批（9.79.1）补齐校园网一键连接（自动打开 WLAN、连接 STU_HAUT、未认证直接提交认证并绑定 Wi-Fi 套接字）、全平台自动统一登录与消息中心结果、学习通任务点转义与中文状态解析、个人主页缓存回退与 iTEST/U校园进度、读者主页四项独立读取、完美校园等外部网页独立浏览器页，并完成个人主页与更多页的圆角卡片、图标底片和紧凑排版收口；9.79.1 修复考试安排表格横向截断并在更多页增加考试安排查询入口；9.79.3 取消 Alpha / Beta 分版，统一包名与完整功能，只保留这一份最新安装包；本版 9.79.5 新增考试标签页、数据中心筛选、待取件与考试桌面小组件、更多设置、快递去重与狐友时间修复；本版 9.79.6 为工大 AI 新增 9 个本地快答技能，改进取件码登录确认与权限体检体验。

**要点**

- 请求直接从手机发往学校系统，不经第三方中转，账号密码不出本机。
- 一个账号一套会话，Cookie 按路径最长优先，漏挂就全发不出去。
- AI 侧不止会聊：工具调用、先计划后执行、定时任务与通话转写都接进来了。
- 单测 4548 项、358 个测试类，解析、绩点与消息规则这类纯逻辑层都能脱离设备跑。
- 9.31 起输入区可按住说话，松手转文字发出，AI 正忙时自动排队。
- 快递查询集中在 ExpressProtocol，可配置快递100 customer/key 签名查询；快递页不再收纳取件码，菜鸟身份码单独保留。
- 统一登录、个人页信息卡、现代简约卡片与课表玻璃样式已统一收口。
- 信息中心按小时缓存新闻、通知、校招、消息与站内检索；AI 对话与悬浮球在票失效后自动换票重试。
- 电费、学习通课程签到作业与收件箱统一按小时缓存，支持手动刷新与失败回退；开屏动画总时长 285ms。
- 快递与外卖短信分离扫描与运营商短信
- U校园 SSO 登录与书架选课
- 我的页卡片可编辑布局
- 读者服务协议直读
- 胖乖店铺与设备预约
- 统一登录并发
- U校园任务点进度
- 考证日历与四六级
- 刷题宝典导入与判分
- 后台提醒守护
- 四六级编码修复
- AI 通话实时转写与续听
- AI 通话打断与画面附件
- 无法对话修复
- HautSchedule 视觉统一
- 24dp 大圆角卡片
- 纯色无阴影顶栏
- 通话视频压缩上传
- 屏幕共享录制权限
- 纸面与石墨主题
- 统一分组卡与入口行
- 驿站分组取件码
- 搜索与余量筛选
- 校园网一键连接
- 学习通与通知中心视觉统一

## 功能（共 237 项）

### 课表与时间（7）

- **周课表网格** — 从教务拉本学期课表画成周网格，横竖各一个滚动状态互不抢手势，一屏放下七天，进页面自动滚到本周那一列。
- **手动增删改课** — 课块能新建、编辑、删除，周次与单双周自己填；改的只是本机数据，不回传教务，课块上只写课程名与学分学时。
- **上课时间引擎** — 十一节固定时刻表：上午八点半、下午两点半、晚上七点半开课；大课间与第十到十一节之间的间隔可调，也能按单课覆盖。
- **全部课程** — 列出这学期选的每一门课，包括没排进课表的；标出理论课与特殊课并写清为什么算特殊课，可以按课程名搜索。
- **课程详情** — 页首放大地点、时间与老师，下面是完整字段；课程性质取自成绩表，班级那一栏只认用户备注并标出处，不猜。
- **桌面小组件** — 两张原生卡片：两格课表卡与今日课卡，显示当前课、下一节与剩余时间，点一下进课表，开机与升级后自动刷新。
- **校历与课表角标** — 把教务校历事件解析后存进本机数据库，按月份分组列出，课表表头带角标，点开看当天事件详情。

### 提醒与通知（6）

- **课前提醒** — 每门课单独开关与提前分钟数，排的是系统闹钟而不是轮询，开机后自动重排，改时间规则会跟着重算。
- **上课倒计时** — 通知栏常驻一条：今天第几节、下一节几点、还剩多久，正在上课就报这节课还剩多少；今天没课就写没课。
- **自动签到** — 被闹钟叫醒后按规则判断要不要签：开关关着、会话过期、刚跑过、夜里不打扰时段一律跳过，并说清是哪一种。
- **消息中心** — 通知都收进主页右上角铃铛的收件箱：按类别筛、单条删除、未读数，点开回到对应页面，划掉也不会丢。 规则引擎按关键词分高/普通/低优先级；免打扰时段普通与低优先级只进收件箱，取件码、外卖即将送达与电费欠费等仍提醒。
- **定时任务** — 到点说一句话或替我跑一句提问，用精确闹钟排在锁屏省电下也准；没授准点闹钟权限就退化成不精确并如实说明。
- **事件触发规则** — 别的应用弹通知、电量低、插拔电、亮熄屏、开机、网络切换时触发动作，靠系统广播与通知使用权，不需要 root。

### 教务查询（6）

- **教务十六个页面** — 学籍、学业预警、旷课预警、公选课学分、最近使用、新闻公告、首页各区、评价未提交数、毕设与学分确认时间等十六页都读出来排成表。
- **教务菜单与入口** — 教务里的页面菜单从教务首页真 HTML 解析，不写死；教务已从底部栏挪进更多页，界面写清去处，一个功能只留一个入口。
- **个人信息解析** — 多策略抠姓名、学号、班级、学院与入学照片，命中即停；照片按类型依次试，认出教务的占位头像会直说没照片。
- **登录凭据** — 按域分组看教务、图书馆与智慧空间三处会话，点开才显示、标红提示敏感、可复制；清一处只清这一处。
- **工大新闻与天气** — 抓学校与教务处的公开列表页加上天气，抓不到就写清是连不上、对面拒绝还是页面改版，不拿暂无数据糊过去。
- **请假与违纪** — 请假、离校、纪律三条先走协议读表（纪律用学校自己的查询接口，空记录也敢说没有），读不到就切官方网页；原生页一个写请求都没有，提交动作永远只在网页那一层发生。

### 成绩与学业（5）

- **成绩查询** — 按学期筛选、给成绩做标记、算平均绩点，可导出成绩单的 PDF 与图片，学期与课程性质跟着成绩表走。
- **数据中心** — 最近几天的上课时长与各学期绩点变化画成折线，另有阶段进度条与分钟标注；原学习统计更名为数据中心，导出标题同步更新，图表能导出成图片。
- **学时统计** — 按学院的第二课堂认定办法算学时与学分，六大类要求、学期与毕业差额都列出来；超三学时的条目只提示不拦截。
- **粘贴导入学时** — 把活动清单粘进来批量导入，逐条选类别与学时、带截图存本机；导出成 Excel 交上去，判不出类别的单独放一栏。
- **我的页面信息卡片** — 我的页面先用占位卡展示宿舍水电、今日天气、校园网流量、今日日期、下一节课、学习通收件箱、最新 iTEST 考试、最新快递、最新外卖与 U 校园课程，各来源完成后逐块回填；U 校园卡显示追踪课程或未设置状态。

### 图书馆（9）

- **图书检索** — 智能检索只留封面、作者与馆藏位置，高级检索带字段、匹配、排序与筛选；一本书的详情分六块展示。
- **馆藏与还书提醒** — 馆藏位置、借阅趋势与电子版二维码都能看，快到期时提醒还书；图书馆登录态与教务分开，各一份 Cookie。
- **约座位** — 按馆舍、楼层、区域方位多选筛选，只看能约的；座位图一格一个座位并写几号桌几位，连坐能约两到四个。
- **我的预约** — 座位与研讨间分开列，按签到、违约、取消分类可折叠；能取消，已结束的记录能删掉也能恢复。
- **图书馆签到** — 在我的里签到、临时离开、回到座位与签退，签到前请你开蓝牙；服务器原话照实显示，不说成网络问题。
- **违约与自动取消** — 显示距离违约还剩多少分钟并每秒倒计时，可在剩五、十、三十分钟时替你退掉，省下一次违约与可能的封禁。
- **预约助手** — 按每周几或某一天到点自动约座位，只在七点半到二十二点之间动手，约成功后还能续约，失败写原因。
- **座位提醒** — 开始前与结束前各可提前几分钟提醒，一条预约最多两个闹钟，档位自选也能关掉，开机后重新排。
- **预约与预约助手视觉统一** — 图书馆预约页与预约助手新增说明卡，保留座位筛选、自动预约任务与闹钟。

### 学习通（9）

- **学习通待办** — 学习通课程与待办：课程参数补 cpi/v=2 与新版隐藏域，作业区分 workEnc/stuenc，考试走小写标准入口；任务点按真实章节树 cur 编号与 mArg 抽取附件，逐门显示扫描进度与失败原因；支持扫描二维码签到，先查活动详情补课程班级号，二维码提交带 enc、fid 与 appType；收件箱独立分页。
- **签到与待办视觉统一** — 签到页与课程待办页改为紧凑顶栏、英雄卡和圆角表面卡，保留原有签到、课程与待办读写流程。
- **作业导出带图片** — 题干只有图片时按图出题干，选项图片跟着选项走，Word 嵌入图片，题库 JSON 写 Markdown 图片。
- **导出页显示图片** — 作业导出页显示题干图与各选项图，缺图会提示哪张没下载到。
- **学习记录解析** — 新增 xxt/XxtStudyRecord.kt（XxtStudyRecord、XxtTaskCount、XxtStudyRecordParse）：plainText 去标签解实体，parsePage 按标签抓任务点/排名/完成率/在线学习/课程积分/签到八项/六类学习任务/发帖回帖获赞，pEnc 三种写法，parseIds 读 stucoursemiddle 隐藏字段（testNum、workNum、aiEvaluateReachCount、videoTestFinish、taskNum 与在线考试 right-rate）。
- **学习记录接口与页面** — 新增 net/api/XxtStudyRecordApi.kt（两批 RequestFanOut 并发 + NeedLogin/Rejected 判定 + 登录过期提示）；XxtCourseDetailScreen 加「学习记录」第 5 枚筛选标签与 XxtRecordBlock/XxtRecordData/XxtRecordCard/XxtRecordCell 四张卡；协议文档 02 §九 补三个入口、四个 stat2 接口、页面文字标签与边界。
- **课程扫描并入学习记录** — XxtWorkScreen 在 courseParams → 作业/考试/任务点之后，按主机限流并发调 XxtStudyRecordApi(api.cookieHeader()).fetch(courseId, classId, p.cpi.ifBlank { c.cpi }, p.enc.ifBlank { p.stuenc })；单门课失败只记失败清单。CourseRow 新增 studyRank / studyPercent / studyDone / studyTotal / studySigns / studyRate / studyNote 并同步 encodeWorkLoad / decodeWorkLoad；课程卡多一行「学习记录：排名 第 N 名 · 完成率 X% · 任务点 a/b · 签到 N 条 · 出勤率 Y%」，失败用错误色显示原因；汇总加「学习记录 N 门」。
- **学习记录实测与守门** — 用真实会话验证 stat2-ans.chaoxing.com 的 index + job / point（POST 表单）/ ai-evaluate-stat / groupTask 全部 200（job 例 studentCount=120 / jobRank=1 / jobPer=0，point 例 ponits=0 / activeLimit=300；之前 403 是缺 Referer）；新增 ui/XxtWorkRecordScanTest 3 项；协议文档 02 §9.4 改实测口径并新增 §9.5 并入扫描的字段说明。
- **学习记录任务点与课程分数修复** — XxtStudyRecord 新增 score / testAvg 字段；fillJob 只写 taskDone / taskTotal / rank / percent；新增 fillTest（quiz 计数与 testAvgScore）、fillWork、fillVideoTest、fillSelfExam、fillSign、fillScore 六个解析；parsePage 补「N 次 章节学习次数」正则；XxtStudyRecordApi 统计接口扩到 10 个（job/point/ai/group/test/work/videoTest/self-exam/sign/score），仍走 RequestFanOut 每主机 8 路上限；XxtWorkScreen 的 CourseRow 新增 studyScore 并随缓存保存。

### 场馆与自习（4）

- **抢场地** — 看羽毛球馆与乒乓球馆的时段与余量，点一下真约；允许真提交默认关着，号变了把分享链接粘进来就能认。
- **场地预约计划** — 按星期与时刻定计划，到点提醒并把预约页推到眼前；提交要过学校的滑块码，所以不替你提交。
- **自习找空教室** — 教务全校空闲教室接口按学期、星期与节次读取全校教室排课结果，显示校区、教学楼、楼层与座位数；支持分页、校区 / 楼栋 / 楼层筛选和关键词搜索。接口字段尚待真账号复核，失败时不拿本机反推冒充全校结果。
- **全校空闲教室** — 教务全校空闲教室接口按学期、星期与节次读取全校教室排课结果，显示校区、教学楼、楼层与座位数；支持分页、校区 / 楼栋 / 楼层筛选和关键词搜索。接口字段尚待真账号复核，失败时不拿本机反推冒充全校结果。

### 生活服务（8）

- **宿舍水电** — 查宿舍电费与水费，欠费时记一条消息并发通知；页面自己记学号，帮室友查不用重新登录。
- **校园网状态** — 校园网认证与流量查询：兼容校园网门户登录并读取在线时长、流量合计与今日记录，流量自动换算 B/KB/MB/GB/TB；已连校园网时无需重复登录，流量卡片在我的页面与校园网页面展示。
- **流量月报** — 服务器只给累计量，月报靠本机采样差算；本月样本不足两条就说还没攒够，不拿零冒充这个月没用流量。
- **快递查询** — 填五家平台的 key，一个单号按顺序接力查；单号先按规则认公司，认不出让你在界面上选，不硬塞默认公司。
- **胖乖设备** — 看洗衣机、吹风机等设备忙闲，空出来就记一条消息并提醒一次；页面不写已预约，因为并没有替你占住。
- **校园地图** — 内置学校自己的三维地图站，站内跳转留在应用内，加载失败给再试一次与用浏览器打开两条路。
- **常用电话与校园应用** — 学校常用电话一页可直接拨；常用软件按格子排，装了直接拉起，没装走应用商店，商店也没有才开网页。
- **附近商家只读** — 内嵌美团外卖网页，自己登录选地址，只读商家与菜品，不加购不下单。

### AI 助手（8）

- **工大 AI 对话** — 接学校的 AI 通道，回答保留 Markdown，LaTeX 公式与 HTML 片段都能渲染，回答下面可复制、朗读、重试、分享。
- **语音与视频通话** — 点麦克风把输入区换成按住说话，松手转字发出去；通话页有呼吸圈，视频与共享屏幕都在同一页。
- **AI 操作手机** — 能点屏幕、长按、滚动、开深链、调亮度音量手电筒、读传感器与剪贴板，写操作要逐项授权并弹确认。
- **AI 文件与 Python** — 读写工作区、批量改名、全文搜索、压缩解压都在工具里，另有 Python 工具可跑一段脚本用现成小库发请求。
- **技能与工具插件** — 技能可增删启停，插件像 mod 一样自己写工具（文本、HTTP、shell、串联），加载即用，插件统一前缀防自递归。
- **MCP 与子代理** — 能接 MCP 服务当工具，也能派子代理跑独立任务，思考与调工具的每一步都在回答下就地展开可点开。
- **悬浮球** — 悬浮球长按直接说话，点开是状态气泡；工具名单跟着设置里的档位与开关同步，未登录时点它直接去登录。
- **提示词与上下文** — 能力表只在新会话注入一次，长内容外置成攻略按需读，设置里能预览真正注入的提示词与上一轮的字数。

### 文件与传输（5）

- **文件小工具** — 浏览、预览、压缩解压、文本转 PDF 都在这一页；解压会挡目录穿越与压缩炸弹，不安全的条目跳过并计数。
- **全部文件访问** — 要清理手机或整理文件夹才需要开共享存储权限，得跳系统设置手动开；不开也不影响课表成绩这些。
- **局域网传文件** — 在这页起一个临时服务，同网段另一台设备的浏览器打开就能下载；白名单整串比对文件名，目录穿越没有落点。
- **下载器** — 多线程分段下载：小文件单流、慢连接拆段、每段重试与字节数校验；右上角有下载管理器看进度与速度。
- **扫一扫与分享码** — 扫码与生成二维码共用一套，扫码页连着相机预览逐帧识别；分享码能把课表或文件发给同学。

### 导出与分享（2）

- **导出 PDF 与图片** — 课表、成绩、教务信息与数据中心都能出 PDF 或图片，本周课表与全部课表各一份，全部课表带周次列。
- **软件介绍图** — 介绍图在应用内按一千零八十乘一千六百二十出图，含能做什么的清单与免责声明，分享给同学就是这一张。

### 账号与安全（6）

- **统一登录与多平台会话** — 一张表管理教务、学习通、闪动校园、胖乖与 iTEST 的账号、登录状态与记住开关；密码用 Keystore 加密只存本机，iTEST 账号与 AI 配置分开保存。
- **多账号隔离** — 多账号的课表、凭据与缓存各自分开；Cookie 按域名、路径、名字三元组存，同名时最长路径优先。
- **自动登录** — 可记住教务密码，掉线时替你自动登录一次；说密码不对就彻底停手，开关旁写着这样做的风险原文。
- **操作审计与日志** — 本地的写操作与网络请求都记下来可查，日志页能筛能导出，失败带原因码，隐私字段先脱敏。
- **权限体检** — 一页列清每个权限干什么用、缺了哪几项，逐项给去允许的按钮；另有能力自检与无障碍检查当场说结果。
- **校外 WebVPN** — 校外自动走学校的 WebVPN 中转，校内直连更快；票据过期会补登一次再重试，补不上就直说要重登。

### 设置与外观（3）

- **主题与外观** — 主题色与深浅色可跟随系统，课表跨昼夜自动换配色；卡片大圆角、底栏浮动，宽屏左右两栏各自滚动。
- **设置与关于** — 通知、闹钟、工具域、库与登录都在设置里分块；关于页列能做什么、最近更新与已知限制，版本号从构建信息读。
- **Xposed 模块骨架（实验）** — 接入 LSPosed/Xposed API 编译期依赖、模块元数据与独立拦截类，目前仅记录加载日志以验证模块生效。

### 快递物流（8）

- **快递单号查询** — 输入单号自动识别快递公司并显示物流轨迹，状态以快递公司原文为准，失败时区分未登录、被拒、空包与网络问题。
- **取件码与出库码** — 菜鸟驿站、妈妈驿站、兔喜生活、丰巢柜与各家快递公司都能记，按驿站 + 码去重，只保存在本机。
- **取件码一键大图** — 点卡片、取件码或淘宝身份码打开全屏大字 / 大图，长码按 10 字一行最多 3 行；淘宝取件页已有登录态时自动收起登录 WebView。
- **物流消息中心联动** — 物流有新进展或快递公司变化时写入消息中心并提醒，点击回到快递页面。
- **短信识别取件码与出库码** — 只在本机解析系统短信，提取取件码 / 出库码、尾号与快递单号，写入本机取件码本与消息中心；原文不上传，带验证码或校验码的短信不猜单号。
- **外卖配送跟进** — 解析美团、饿了么、京东外卖配送短信，列出平台、预计送达快照、取餐地点与骑手联系方式；三家均无免登录公开订单接口，不伪造实时位置。
- **淘宝取件码大图与登录页自动收起** — 淘宝取件的身份码与取件码支持点击查看大图；网页已有登录 Cookie 时自动隐藏登录界面，取件页扫码登录完成后也自动收起。
- **快递页改版与快递100 Key** — 快递页聚焦单号查询、短信扫描与历史记录，移除取件码收纳和官方登录查件；可填写快递100 customer/key 走签名查询，菜鸟身份码保留在独立页面。

### 学习平台（8）

- **只读学习仪表盘** — 学习通、闪动校园、iTEST 等平台集中只读汇总；iTEST 接入统一认证，失败区分未登录、被拒、空包、字段变更与网络问题。
- **iTEST 只读概览** — 统一登录里用独立 iTEST 账号走学校 SSO 换票并读取只读概览；入口即状态，不再单独放登录表单；不做明细、答题或提交。
- **雨课堂只读课程** — 内嵌雨课堂网页自己登录，只读课程列表、教师与学期。
- **智慧树只读课程** — 内嵌智慧树页面登录，从页面读取课程链接与显示进度。
- **WeLearn 只读课堂** — 内嵌 WeLearn 登录，读课程与单元完成进度，我的页显示摘要卡片。
- **统一网页登录** — 美团外卖、WeLearn、智慧树、雨课堂、学信网登录收进统一登录，Cookie 加密保存与退出。
- **五平台协议登录** — WeLearn 密码加密提交、学信网/美团表单提交、智慧树/雨课堂扫码轮询，统一登录页发起。
- **协议登录设置** — 记住协议登录账号开关、退出全部协议登录，设置在更多 → 账号。

### 界面与体验（3）

- **现代简约界面** — 快递、外卖跟进、仪表盘、课表与学习页面统一成现代简约卡片设计：分区间距清楚、主要数值靠前，失败与空态都单独成块。
- **课表整名显示** — 课表课程卡按完整课程名换行显示，窄列也能看清「高等数学B（一）」「无机及分析化学」等长课名。
- **开屏动画与关于页分区** — 启动改为图标弹入、标题与副标题错峰上浮的开屏动画；关于页按软件功能、参考项目和各版本更新日志分区展示。

### 日程与成长（2）

- **今天怎么过** — 把今日课表与消息中心合成一条时间线；没有内容就明说今天没有安排。
- **体测中心** — 录入身高、体重、肺活量、立定跳远、坐位体前屈、引体/仰卧、50 米与耐力跑等原始数据，自动计算 BMI、各项目得分与总分并显示折线图；也可用工大体质监测账号登录查询历年成绩，总分按一位小数展示。

### 狐友（1）

- **今日热门** — 免登录只读河南工业大学圈子，支持查看用户头像、配图缩略图、帖子详情和图片大图；不点赞、不评论、不转发。

### 校园网络（1）

- **校园网一键连接** — 校园网认证与流量查询：兼容校园网门户登录并读取在线时长、流量合计与今日记录，流量自动换算 B/KB/MB/GB/TB；已连校园网时无需重复登录，流量卡片在我的页面与校园网页面展示。

### 学习资源（3）

- **工大体质监测成绩查询** — 体测中心内用学号、体测系统密码与图形验证码登录工大体质监测 H5，登录后可切换年份查看总分、等级与 7 项原始成绩；只读查询，不修改分数。
- **趣智校园只读查询** — 更多页可登录趣智校园查钱包、账号、一卡通余额与学校项目信息；手机号加密码登录，不打开水阀、不充值、不提交订单。
- **中国大学 MOOC 公开搜索** — 更多页支持原生搜索中国大学 MOOC 公开课程，显示课程名、学校与学期；点击后可打开官方搜索页，不接入自动学习或答题。

### 学习与工具（4）

- **学习通扫描与收件箱分页** — 学习通课程与待办：课程参数补 cpi/v=2 与新版隐藏域，作业区分 workEnc/stuenc，考试走小写标准入口；任务点按真实章节树 cur 编号与 mArg 抽取附件，逐门显示扫描进度与失败原因；支持扫描二维码签到，先查活动详情补课程班级号，二维码提交带 enc、fid 与 appType；收件箱独立分页。
- **体测 Cookie 登录** — 体测中心保留账号密码登录，同时支持粘贴会话 Cookie 保存并直接查询历年成绩。
- **U校园只读课程追踪** — 更多页新增 U 校园课程追踪：填写 Resource ID 读取课程列表，勾选要追踪的课程；只读展示学习状态，不进入课程也不提交学习进度。
- **U 校园统一登录与课程入口** — 统一登录加入 U 校园状态与网页登录入口；课程页不再手填 Resource ID，改为从最近访问的课程入口用 GUI 选择读取并勾选追踪。

### 校园与网络（7）

- **校园网流量与校园跑修复** — 校园跑：始终翻页拉取本人全部跑步记录，按 sunRunRecordStatus/recordStatus/status 判定计入成绩（兼容字符串、数字、布尔），并与服务端汇总取较大值；记录页「计入成绩」判定同步修复，首屏记录失败且无可用汇总时明确报错而不是显示 0 次。记录页对字符串状态也能正确显示「计入成绩」。
- **校园资讯聚合与校招日历** — 新增「校园资讯」：免登录聚合教务处、学工部、团委、校医院、后勤、图书馆、信息化办与校级通知，并提供就业网宣讲会、双选会列表；点击卡片打开学校公开原文，抓取失败时按来源显示具体原因。
- **请假销假本机演练** — 请假与节假日页面支持按起止时间试算天数、展示精简三步流程，并可对本机已批准记录模拟销假；只做算法演示，不向学校提交任何写请求。
- **校园门户与图书馆读者中心** — 新增学工个人信息/荣誉/工作证明、校园门户、信息公开与图书馆读者中心（证件、借阅、到期、历史、违约）入口。
- **完美校园 H5 加密下单** — 完美校园缴费接入 H5 加密服务：可用登录 token/outid/openid 请求 placeorder，成功时显示二维码或尝试跳转支付页；真实支付需要完美校园官方 H5 会话。
- **门户与学工原生协议页** — 校园门户公告/应用目录、信息公开列表改为 APP 内只读解析页面；学工个人信息、个人画像与工作证明通过只读协议页展示，需登录或失效时明确提示。
- **快递短信识别明细** — 快递短信扫描后在页面下方列出识别到的取件码、快递单号、外卖状态与地点等明细，统计不再孤立显示。

### 信息与检索（2）

- **信息中心与独立天气** — 把河工大新闻、通知、宣讲会、双选会、消息中心与站内检索合并为一个信息中心，支持关键词搜索与类型筛选；数据按小时缓存，天气拆成独立页面。
- **就业平台聚合** — 国家大学生就业服务平台（24365）招聘会与学校宣讲会、双选会的就业聚合。

### 界面与效率（6）

- **更多页分类折叠与拖拽** — 更多页改为学习/校园/生活/体育一级分类及二级分组，分组标题可点击折叠，长按后上下拖动调整顺序并保存到本机，移除重复与次要入口。
- **电费与学习通小时缓存** — 电费、学习通课程、签到活动、作业考试、任务点与收件箱按小时缓存；进入先读缓存，页内刷新或一键查全部立即联网，失败回退并标明时间。
- **0.3 秒内开屏动画** — 冷启动开屏换成单进度线收束，入场 200ms、停顿 20ms、淡出 65ms，总时长 285ms，不再等待其它延迟。
- **校园网自动登录与刷新进度** — 已连接但未认证且保存账号密码时自动登录；信息中心刷新时显示当前步骤与进度。
- **我的页可编辑卡片布局** — 新增图书馆预约/借阅、请假违纪、节日节气、场地提醒、考试、胖乖设备、体测/BMI、狐友、下载进度、校历等卡片；右上角可隐藏、添加与调序。
- **我的页长按编辑与分组** — 信息卡片支持长按隐藏/显示，相似卡片按学习、校园、日期、健康等分组。

### 消息与工具（1）

- **消息中心搜索与排序** — 消息中心新增搜索、最新/最早排序、按日期分组、类型筛选与未读统计，保留规则弹窗和清空/已读/删除操作。

### 校园与学习（2）

- **狐友热门搜索排序翻页** — 狐友今日热门支持按正文或作者搜索、按热度或时间排序，并可分批加载下一页；只读展示，不点赞、不评论、不转发。
- **学习通课程单独扫描** — 学习通课程列表可进入单门课程，只请求这一门课程的章节参数、作业、考试与任务点并分标签展示。

### AI 与语音（2）

- **AI 对话与悬浮窗发送修复** — AI 对话发送按钮不再因票为空被禁用，发送前自动登录并在失败时说明原因；悬浮球与通话共用凭据库并自动换票重试，异常时复位忙碌状态。
- **AI 通话语音与屏幕共享** — 通话模式在思考与朗读期间暂停语音识别，朗读结束再恢复监听；退出屏幕共享按钮可点击，拍照与截屏走同一自动换票链路。

### 校园（3）

- **短信分类与运营商短信** — 快递扫描只认快递/取件码短信、外卖只认外卖短信；新增流量/话费/套餐/提醒运营商短信页，全部本机解析。
- **胖乖店铺与设备预约联动** — 胖乖页先列店铺再列设备，移除页内登录与底部导航；预约写入本机看护设备并在我的页显示。
- **学信网与校园地图** — 学信网学籍学历与学校 GIS 地图在应用内网页内打开，不跳官网。

### 学习（6）

- **U校园原生登录与选课** — 接入 SSO 密码登录与我的书架协议，统一登录可填 U校园密码，课程页按教材与班级选课追踪。
- **读者服务协议页** — 图书馆借阅、即将到期、历史、违规与证书改为客户端协议直读，保留官方网页兜底。
- **学习通签到与 U校园进度** — 课程详情可读取签到要求并提交真实签到；U校园追踪可看课程树、任务点完成数与百分比。
- **四六级成绩与考证日历** — 新增四六级当次成绩查询与考试阶段提示；考证日历覆盖普通话、计算机等级、教资、考研、会计、学科竞赛与驾照自定义提醒。
- **刷题宝典导入与选择器** — 支持导入学习通题目导出助手题库，章节、知识点、难度筛选，按题型定量、随机种子与得分统计。
- **四六级编码修复** — NEEA 配置严格按 UTF-8 解码并兼容 GB18030，修复四六级页面中文乱码。

### 效率与工具（1）

- **统一登录并发** — 统一登录改为并发请求各平台并汇总结果，图书馆等会话写回各自存储。

### 系统（2）

- **后台提醒守护** — 应用退到后台仍由系统闹钟与后台任务发提醒，支持重启重建、自检与一键重新安排。
- **检查更新镜像回退** — 检查更新与下载先直连，失败改用 gh-proxy 镜像重试。

### AI（7）

- **AI 通话实时转写与续听** — 语音或视频通话中开口即实时转文字，停顿自动提交给 AI，朗读结束后自动继续监听下一句。
- **AI 通话打断与画面附件** — 朗读时可开口打断并立即提交新问题，思考中重发最新一句；视频抓拍与屏幕共享截图自动作为附件。
- **无法对话修复** — 清除旧停止标记、修复麦克风授权回调与端上识别回退，过滤 TTS 回声并复用悬浮窗提示词、工具与上下文。
- **通话视频压缩上传** — 视频附件：按 EXIF 转正，长边缩到 1024px、JPEG 80 后上传，失败如实提示。
- **屏幕共享录制权限** — 屏幕共享改为申请系统录制屏幕权限（MediaProjection），由前台服务持续取最新帧，答问时截取当前屏幕。
- **上传失败原因与重试** — AI 附件上传改用详细结果：区分未登录、WAF、401/403/413、空文件与网络异常，按需走 WebVPN 重试。
- **思考块修复与调用算法层** — AiChatScreen 展开过程时不再同时渲染两套步骤；新增 ai/CallAlgo.kt：canonicalArgs 键序归一去重、repairBody 修尾逗号/注释/单引号/裸换行、looseCall 认「工具名 + JSON」写法、cycleOf 判 ABAB/ABCABC 打转；AgentSpec.parseCall/parseCalls 接入，对话循环与悬浮球都加了打转判定。

### 界面（13）

- **HautSchedule 视觉统一** — 默认种子色 #4F6BED 的完整 Material 3 深浅色板，纯 surface 页面底与无阴影顶栏，分区标题简洁化。
- **24dp 大圆角卡片** — 卡片统一 24dp 圆角、20dp 内边距、surfaceContainerLow 底色与细描边；弹窗 28dp、输入框 16dp、筛选标签 12dp。
- **统一底部导航与控件** — 底部导航 72dp 高、surfaceContainer 容器与胶囊指示器；全应用输入框、筛选标签、裸卡片与开关统一配色和形状。
- **纸面与石墨主题** — 浅色改为暖纸底配纯白卡片，深色改为纯黑配石墨层次，卡片与页面底拉开明度差。
- **统一分组卡与入口行** — 校园功能页分组卡统一为纸面圆角卡，功能入口统一为 64dp 标准行。
- **课表与悬浮导航** — 课表页去掉整页渐变并给加号让位；悬浮导航圆角更克制、阴影减半、补细描边与胶囊选中态。
- **页面过渡动画** — 进入页面、返回上一级与切 Tab 都有配套的滑动淡入动画。
- **图标与功能对应** — 65 个 24×24 描边形状、74 条精确标题映射与 29 条关键词兜底，请假是门、离校是行李箱、快递是包裹、刷题是铅笔、校园网是 WiFi。
- **标签页常驻与错开预热** — 五个底部标签页常驻组合只切透明度，启动后每 140ms 预组一页，不再一帧建五页。
- **AI 聊天页可见才轮询** — 登录票 1.5 秒轮询只在页面可见时运行，切到别的页不再后台空转。
- **更多页少重建** — 功能分组与每组入口按 key 记忆，搜索框每打一个字不再重造 75 个入口与闭包。
- **悬浮导航栏按实测高度让位** — Shell 用 onSizeChanged 量出悬浮栏高度，Tab 页容器 padding(bottom = floatNavInset)；键盘弹起或关掉悬浮栏时归零，AI 页删掉重复的 aiFloatNavPad。
- **开屏动画重做与两枚开关** — HautSplash 只留 LOGO 弹出动画（无文字、无整屏淡出）；深色主题夜空渐变 + 120 颗星点，浅色主题云层到地面的渐变 + 5 团云；Prefs 新增 splashStars/splashClouds 并在设置外观里各给一枚开关。

### 快递（2）

- **驿站分组取件码** — 按快递公司与驿站分组显示待取件码，可复制取件码并标记已取，状态写入本机记录。
- **统计主卡与最近筛选** — 快递页顶部汇总在途与待取件数量，最近快递支持全部/在途/已签收筛选与运单号复制。

### 抢课（1）

- **搜索与余量筛选** — 抢课支持课程关键词搜索、全部/有余量/已满/有上课时间筛选，并按余量与课程名排序。

### 校园网（1）

- **一键连接与自动认证** — 自动打开 WLAN 并连接 STU_HAUT；已连接未认证时直接提交认证，探活和认证绑定 Wi-Fi 套接字避免蜂窝抢路由。

### 设置（2）

- **AI 设置与通知中心** — AI 设置分组改为圆角选项卡和分段标题；通知中心增加紧凑顶栏、横向滚动筛选与圆角消息卡。
- **清理临时缓存** — 更多设置卡新增 GdLinkRow「清理临时缓存」，调 ClearCache.run(ctx) 并显示「已清掉 N 项临时文件」，不动账号、课表与成绩。

### 校园地图（15）

- **校园二维地图** — 两校区自绘平面图，楼栋编号、比例尺、双指缩放与点选。
- **真实路网** — OSM 实测道路、水系、桥梁、球场、绿地与建筑多边形。
- **校内导航** — 四种出行方式的路线规划、预计时间与分步指引。
- **实时定位与朝向** — 系统定位显示我的位置、精度圈与纸飞机朝向，可作为起点并自动匹配校区。
- **三路线导航模式** — 自动给出三条路线手动选择，导航模式按行程语音播报并支持手动切步。
- **绿色步行路网** — 补出成网步道并用绿色虚线绘制，自行车可通行，汽车仍只走车行道。
- **实时速度与预计到达** — 导航中显示当前速度与预计到达时刻，规划路线时标出到达时刻。
- **步道重做** — 接驳步道只接最近主路，不穿楼、不穿水系、不彼此交叉。
- **浅色纸面地图** — 浅蓝灰底、白色主路、绿色虚线步道与柔和水系，楼栋在道路下层。
- **楼栋对位修正** — 手工楼栋按手绘锚点平滑映射并避让道路，机电工程学院与 7 号楼惟明楼合并去重。
- **片区标注** — 新增生活区、教学区、体育运动区与湖区标注，提前显示完整楼名。
- **手绘路网** — 莲花街车行路网按学校平面图重排，道路不穿过楼栋与湖水，全路网连通。
- **景明广场** — 蓝色长条区域按实际占地绘成广场，放大一级显示名称。
- **校区尺寸实算** — 校界宽高改由经纬跨度实算（莲花街 1314.1×930.1 m、嵩山路 331.7×467.0 m）。
- **同名楼合并** — 德园D区与勤园E区各两栋合成一个地点，地图上只标一次名字。

### 更多页（2）

- **频率排序** — 按使用次数排序功能入口，保留手动拖动顺序。
- **长按卡片排序** — 新增 ui/MoreOrder.kt（编码/解码/应用顺序/换位）；MoreScreen 同组条目长按浮起成卡片，上下拖动交换次序，写入 more_layout/entry_order，组标题长按拖动保留。

### 学工系统（2）

- **请假真提交** — 请假可填表提交给学校，并按状态撤回或删除，走学校自己的请假接口。
- **节假日离校登记** — 节假日去向可登记与撤回，日期与地址按学校前端校验。

### 课表（2）

- **课程详情提醒与颜色** — 课程详情可设置上课前提醒、提前分钟数和课表颜色，默认显示今天这门课。
- **数据源多选** — 教务、移动门户、学习通三个课表数据源可分别开关。

### 培养方案（1）

- **材料学院 2025 版** — 八个学期课程按学期切换查看，含课程代码、性质与学时学分。

### 刷题宝典（2）

- **作业导出题库 JSON** — 导出的作业题可存成题库 JSON，再导入刷题宝典或别的刷题工具。
- **题库管理** — 新建空题库、追加去重、撤销上次追加与删除本机题库。

### 更新下载（1）

- **代理节点下载** — 更新安装包按代理节点依次下载，进度与当前节点实时显示。

### 学工（1）

- **请假申请页** — 加号悬浮球进入发起请假页，学生信息自动填，日期时间选择器，字段自动保存。

### 导出（2）

- **作业题干改读 qtContent** — parseQuestion 新增 qtContentOf 按标签深度配对截取，先读 qtContent 的文字与图片作题干，读不到才退回 Zy_TItle；cleanStem 把只剩题号的内容清成空串。
- **选项图比题干图小一档** — OfficeCore.ParaImage 新增 maxWidthPx/maxHeightPx；Word 选项图上限 220×150，预览选项图 150×96dp，题干图仍 240dp。

### AI 算法（3）

- **步数用完自动续跑** — AgentLoop 新增 AUTO_CONTINUE_MAX=2、AUTO_CONTINUE_STEPS=6、shouldAutoContinue、continuedBudget、autoContinueNote；AiChatScreen.runAgent 与 AiBallOverlay.loop 在 !done 且最后一步调了工具时自动加 6 步再跑，最多 2 次。
- **快用完提醒与预算口径** — AgentLoop.nearLimitHint（剩 1–2 步）插进 query；stepHead(round, roundLimit) 与 answerOnExhausted(finalAnswer, round) 按实际预算显示；AgentSpec 能力表说明续跑；AgentLoopTest +4 项（394 类 / 4804 项）。
- **AI 去除步数上限** — AgentLoop.MAX_ROUNDS 改为 UNLIMITED（Int.MAX_VALUE），新增 isUnlimited()；canContinue() 不限时恒真，stepHead() 只写「第 N 步」，exhausted() 不再提步数用完；ThinkMode.maxRounds() 两模式都返回不限；AiChatScreen.runAgent 与 AiBallOverlay.loop 删掉 roundLimit/自动续跑/收尾提醒；AgentSpec 能力表改为「不设步数上限」；AgentLoopTest 与 SensorThinkTest 同步调整（394 类 / 4802 项）。

### UI 重构（13）

- **AiChatParts.kt 拆出** — 把 Toggle、decodeThumb、looksServerConvId、splitFiles、TraceTimelineCard、TraceStepCard、ArrowDown、PromptPreviewDialog 8 个函数从 AiChatScreen.kt 拆到 ui/AiChatParts.kt（private → internal），主文件 6483 → 6159 行。
- **AiChatDialogs.kt 拆出** — AiImageViewerDialog、AiQueueDialog、AiApprovalDialog、AiRenameConversationDialog、AiDeleteConversationDialog 五个弹窗改为 internal 顶层函数；改名与删会话的云端逻辑仍在页面，弹窗只管界面与回调。新增 ui/AiChatSplitTest.kt（3 项）守住拆分与主文件行数（395 类 / 4805 项）。
- **AiChatHelpers.kt 拆出** — dayGroupOf(ts, now, dayMs)、plainAnswerOrText、modeOf/tierOf/permOf、stepsOf(raw) 改为 internal 顶层函数；删除全仓无人调用的 thumbOf 缩略图代码；新增 ui/AiChatHelpersTest.kt（5 项）；AiChatScreen.kt 5965 → 5920 行（396 类 / 4810 项）。
- **AiChatPanels.kt 拆出** — AiSearchHitsDialog、AiTokenPasteDialog、AiConversationsDialog 三个弹窗改为 internal 顶层函数放在独立文件；AiChatDialogs.kt 只留五个弹窗（346 行）；AiChatSplitTest 扩到 4 项（396 类 / 4811 项）。
- **设计系统 v2** — Tokens.kt 增 20/32dp 间距与圆角新档；Theme.kt 换浅色 12 组、深色 22 组色板与主色 2F5BFF；GdUi 重写顶栏/分节/卡片/入口行/空态/错误态/子分页；Shell 底导与悬浮栏改圆角胶囊；ScheduleStyleTest 按新口径断言（396 类 / 4811 项）。
- **课表页视觉重做** — WeekGrid 课块 16dp 圆角+1.5dp 轻阴影、边框 0.16、格线 0.55、内边距 5/3；活动/日程/预约/考试块统一 12dp 圆角；列头今天格圆角底；WeekToolbar 换 22dp 圆角白卡+细描边+投影，NoticeStrip/ConflictStrip 18dp 圆角；新增 TimetableStyleTest 4 项（397 类 / 4815 项）。
- **我的/更多/设置三页视觉统一** — ProfileScreen 10 处 Card 统一 MaterialTheme.shapes.medium + surfaceContainerLowest + 1dp 投影，ProfileInfoTile 改 GdRadius.card 实心，ThemeModeToggle 图标改 onSurface（浅色下原本白得看不见）；MoreScreen 搜索框 RoundedCornerShape(GdRadius.field)、FilterChip 改 GdRadius.pill + 主色选中底、分组标题 titleSmall；SettingsScreen 四处手写 Row+GdSwitch（显示课间休息、后台守护、考试通知、成绩通知）换 GdSwitchRow，FilterChip 改胶囊；新增 ScreensStyleTest 3 项（398 类 / 4818 项）。
- **学习通家族视觉统一** — XxtScreen/XxtWorkScreen/XxtCourseDetailScreen/xxt/QuickPlacePane 四份文件 9 处卡片统一 MaterialTheme.shapes.medium + surfaceContainerLowest + 1dp 投影；FilterChip 改 GdRadius.pill、OutlinedTextField 改 GdRadius.field、徽标改 GdRadius.chip；新增 XxtScreensStyleTest 2 项（399 类 / 4820 项）。
- **运动健康家族视觉统一** — RunFreePage/RunDataScreen/RunRecordPage/RunGradePage/RunPauseFields/RunShapePicker/RunSpoofPage/FitnessManualBlock/runninglog/RunningLogScreen 九份文件统一卡片与形状令牌；新增 RunScreensStyleTest 2 项（400 类 / 4822 项）。
- **登录图书馆场馆网关视觉统一** — UnifiedLoginScreen/lib/LibBookPane/lib/LibSearchPane/lib/BookAssistantPane/lib/LibBookSeatDialog/lib/LibHomeScreen/LibDueScreen/ReserveScreen/VenueGrabCard/VenueBookScreen/FreeRoomScreen/PortalScreen/CampusNetScreen/CampusPhoneScreen 十四份文件统一形状令牌与卡片样式；新增 LoginLibVenueStyleTest 3 项（401 类 / 4825 项）。
- **学习通学业课表AI残页视觉统一** — XgxtNativeScreen/XsScreen/TikuScreen/AiChatScreen/XsExportPane/CourseEditScreen/TiceBlock/NetLogScreen/AutoPanels/ScheduleEditDialog/InfoQueryScreen/ExamCalendarScreen/A11yCheckScreen/SearchAggScreen/MessageCenterPane/GrabScreen/GrabConflictScreen/DownloaderScreen/CetScoreScreen/AiToolManager 二十份文件统一形状令牌与卡片样式；新增 LearnTrackAiStyleTest 3 项（402 类 / 4828 项）。
- **零散页面与公共小件收尾** — AccountsScreen/AiBallOverlay/AiChatDialogs/AiChatPanels/AiChatParts/AllCoursesScreen/CampusInfoScreen/CampusMapScreen/CourseTimeScreen/DashboardScreen/DdlCenterScreen/ExamCenterScreen/ExpressScreen/FaceCollectScreen/HuyouHotScreen/HuyouScreen/ImageExportScreen/InfoCenterScreen/InfoDetailScreen/JwHomeScreen/JwMenuScreen/MarkdownText/MoreWidgets/NewsWeatherScreen/PangguaiFreeBar/PangguaiScreen/PermCheckScreen/PlatformStatusScreen/ProfileDetailScreen/QuzhiScreen/RemindersScreen/SchoolAppsScreen/ShopDevicesPane/StatsScreen/StudentCardAuth/TakeoutScreen/ThemeScreen/TimeRuleScreen/TimetableScreen/TodayScreen/TraceStepList/TransferScreen/UnipusScreen/UtilitiesScreen/WeatherScreen/XgxtProfileScreen/XsPasteScreen/common/CaptchaImage/common/TapFeedback 四十九份文件统一形状令牌与卡片样式；新增 MiscScreensStyleTest 3 项（403 类 / 4831 项）。
- **顶栏标题与铃铛修正** — GdUi.kt 顶栏标题 start 内边距按 onBack 判 16dp/4dp；MsgBell.kt 铃铛图标改用 MaterialTheme.colorScheme.onSurface；新增 TopBarPolishTest 2 项（404 类 / 4833 项）。

### U校园（2）

- **U校园挂时长** — 新增 campus/UnipusStudyPlan.kt（分段计划：任务多均匀抽样、总时长久多轮轮播、±18% 随机权重、总和守恒）、campus/UnipusStudyFrames.kt（/userActivities Socket.IO 帧构造与应答解析）、platform/UnipusStudyApi.kt（OkHttp WebSocket）、campus/UnipusStudyRunner.kt（每秒推进 + StateFlow + Prefs 持久化）、ui/UnipusStudyCard.kt；新增 UnipusStudyPlanTest 16 项（405 类 / 4849 项）。
- **挂时长握手修复** — 连接 URL 补上 EIO=3&transport=websocket（缺参数时 engine.io 在 WS 流里回 HTTP 400 文本，被 OkHttp 判成 Control frames must be final.）；新增 20 秒一次的 2 心跳与 44 被拒提示。

### 协议登录（1）

- **WeLearn 新版 SSO 与美团** — ProtocolLogin.kt 重写 WeLearn 流程：prelogin 拿 returnUrl/rturl → POST /idsvr/account/login（账号+加密密码+ts）→ 处理 code=100 图形验证码（/captcha?info=&c=sso&s=l 取 image/sign）与短信验证（LoginVerifyCode/Produce 与 /Consume）；美团提交表单 hidden 字段，Yoda 风控 101190 如实回报。

### 平台（1）

- **学信网内嵌与下线雨课堂智慧树** — ChsiScreen 改回 WebView 内嵌登录；删 RainClassroom.kt / Zhihuishu.kt / 两个页面 / 路由 / 更多页入口 / 协议登录二维码 / WebLoginCenter 的 Spec 与提示，ALL 只剩 WeLearn 与美团。

### 完美校园（3）

- **H5 电费下单** — WanxiaoH5.placeOrderArgs 支持两套字段（余额 payType=2；微信 payType=1 + host=1 + openid + channel=1）；orderOf 解析 payForm.orderNo/payMsg；parseReply 内层 result!=0 直接报错；RechargeDialog 新增「按 H5 协议下单」「打开支付链接」。
- **登录会话 sessionId、一卡通 token 重试与充话费弹框** — WanxiaoLogin.Session 增加 sessionId，新增 deepString / parseSession 与 smsSession；Prefs 新增 wanxiaoSession/setWanxiaoSession，UnifiedLoginRunner 与 UnifiedRelogin 两条登录路径都写入。WanxiaoOneCard 请求带 Referer，新增 tokenRejected / tokenCandidates / cardInfo(tokens)，UtilitiesScreen pullOneCard 用候选 token 重试并可换 token 查明细。SchoolAppsScreen 充话费认不出运营商时 AlertDialog 手选移动/联通/电信。协议文档 §十 补记。
- **WanxiaoOneCard 布尔 _result 与 data 回退** — WanxiaoOneCard.kt：新增 private fun succeeded(inner) 认 Boolean true / Number 非 0 / "1" / "true"；parseCard、parseTrades、parseClaims 改用它；bodyOf(payload) 无 body 时取 payload.optJSONObject("data")；KDoc 记 2026-12-30 实测（user.token 4001、握手 session 可用、WX_BASE_INFO 是 data 信封）。

### 查询（1）

- **分享与脱敏分享** — 新增 export/DocText.kt 与 ui/common/ShareActions.kt（ShareText.payload/share/shareWithHint 与 ShareButtons 组件），15 个查询页接入；Redact 脱敏手机号与长数字。

### 网络（1）

- **并发限流 RequestFanOut** — 新增 net/RequestFanOut.kt（RequestLimit 64/8/32 常量、run 协程信号量、blocking 线程池、保序）；SharedHttp 同源使用常量；UnipusProgress/CampusInfo/InfoCenter/DdlCenter/HomeworkCheck/XxtWork/FreeRoom/CloudHaut/InfoList/PortalApi/ChaoxingTimetable/XgxtClient 等改并发扇出。

### 外观（3）

- **启动动画重做** — HautSplash.kt 重写：渐变底 + LOGO 回弹（easeOutBack）+ 三圈光环 + 扫光 + 标题副标题 + 退场缩放；SplashTimeline 纯函数与 SplashOverlayTest 6 项守端点。
- **课表布局修复** — WeekLayout 课间行高 20/22/24dp、表头 52dp；WeekGrid 课间标签与列头垂直居中、字号 8sp、窄列课块副标题只留地点、滚动底部留白。
- **开屏动画与减弱动效开关** — Prefs 新增 splashOn / reduceMotion（默认 true / false）；Shell 新增 MotionPref，reduce 时转场用 EnterTransition.None togetherWith ExitTransition.None、tabAlpha 与悬浮导航淡入淡出时长归零；MainActivity 开屏初值 = splashOn && !reduceMotion；SettingsScreen 外观卡两个 GdSwitchRow。

### 性能（1）

- **热路径正则提为文件级常量** — AiText / MathText / CampusFeedText / ExpressCore / SmsParser / OfficeCore 里每次调用新建的 Regex("…") 字面量提为文件级 RX_n 常量（共 55 个），带 RegexOption 的保持原样；学习通课程列表与课程扫描列表加稳定 key。

### 测试（6）

- **MotionSettingsTest 守护** — 新增 ui/MotionSettingsTest 7 项，源码断言 Prefs 开关、Shell MotionPref 与零时长转场、SettingsScreen 两个开关加清理缓存、MainActivity 开屏初值、UnipusStudyCard 生命周期收集、6 个文件 RX_1 只出现一次、课程列表 key。
- **XxtStudyRecordParseTest 扩充** — 新增 fillTest / fillWork / fillVideoTest / fillSelfExam / fillSign / fillScore / parsePage 在线学习 / 接口清单 8 项，共 18 项；XxtWorkRecordScanTest 加 studyScore 字段与「课程分数」摘要断言。
- **WanxiaoSessionTest 9 项** — 覆盖 parseSession 深找、user.token 优先、deepString 数组、tokenCandidates 去重、tokenRejected 判据、两条登录路径写 session 的源码断言、一卡通 Referer+候选重试接线、充话费弹框断言；全量 414 个测试类 / 4922 项测试通过。
- **SplashOverlayTest 增项** — 新增 splash_can_be_switched_off_and_start_skips_it，校验设置页开关与 MainActivity 启动判读；全量 414 个测试类 / 4923 项测试通过。
- **WeLearnApiTest 11 项与协议文档** — 新增 app/src/test/java/com/haut/assistant/net/api/WeLearnApiTest.kt 11 项（两端真实回包、0 起 unitidx、显式 index、隐藏过滤、ret≠0 抛错、页面接线守卫）；protocol/23-扩展平台只读协议与内嵌读取.md §3 补 6 个接口实测回包与字段；全量 415 个测试类 / 4934 项测试通过。
- **WanxiaoOneCardTest 10 项 / WanxiaoSessionTest 10 项** — 新增 3 项：布尔 _result 卡解析（张三/余额 0/状态 1）、布尔 _result 的流水与补助（flag 1 → 支出 50 元、补助空列表）、WX_BASE_INFO data 信封（河南工业大学/43）；WanxiaoSessionTest 加 bindEcardInfo 数组里 outid=202600000001 深找一项；protocol/04-完美校园协议.md 加 §10.1 端到端复验记录；全量 415 个测试类 / 4938 项测试通过。

### 课表与开屏（1）

- **开屏绘制层取进度 + 课表磨砂玻璃** — HautSplash.kt 删除组合层 val p = clock.value，改为 graphicsLayer 与 Canvas draw 内读取；新增 TimetableGlass.kt（TimetableGlass 的 timetableBackdrop / timetableGlass）供周表底色与工具条使用。

### 更多 / 请假（1）

- **更多页去账号页与打开应用入口、请假离校加号** — MoreScreen 去掉 MORE_TAB_ACCOUNT 分页，MoreAccountPane 并入 SettingsScreen 的账号分类；删除 openAppOrHint 及打开学习通 App / 打开趣智校园 App 条目，UtilitiesScreen 撤下「打开完美校园客户端」。XgxtNativeScreen 请假与节假日离校列表的 FAB 打开个人请假表单页；请假/离校结果同步进 XgxtHoliday，TimetableOverlay 把学校节假日区间画进课表日期备注（TimetableOverlayTest 11 项）。

### 悬浮球 AI（1）

- **全局悬浮球独立面板对话** — FloatingBallService 新增 askFloating 通道与面板（问/说/收起），用 Prefs.aiWebToken / SecureStore 与 AiChat 通道完成问答，不再依赖页面内 AiBallOverlay 浮层；AiBallOverlay 轮询 Prefs.ballOn 与 ballScope 反映设置变化；设置里切换全局作用域时补权限回调（LifecycleEventObserver ON_RESUME）。

### 开屏（1）

- **开屏时间线提速与关闭开关守护** — HautSplash.kt 的 SplashTimeline.TOTAL_MS 1050→600，EXIT_FROM 注释尾段改为 ≈96ms；SettingsScreen 的「开屏动画」说明改约 0.6 秒；SplashOverlayTest 时长区间收为 400..1200，并新增「开屏可关且启动跳过开屏层」源码断言（MainActivity 的 Prefs.splashOn 与 if (splash.value)）。

### WeLearn（2）

- **WeLearnApi 统计接口与字段** — WeLearnApi.kt：Course 加 scid/type/taskcount；Unit 加 unitname 且 0 起下标；Leaf 加 number/learntime/learncount/completetime/islimited/enablereview；新增 General（total/finish/hour/minute/average）、Score（all/rank/scoscore/taskTest/taskHomework/discuss/note/AnnounceScore/MaterialScore/taskCompleteOnTime 等分项与统计时间）、Device（app/web%）；fetchGeneral / fetchScore / fetchDevice 三个 GET；parse* 均先判 ret。
- **WeLearnScreen 统计卡与并发小节** — WeLearnScreen.kt：课程展开后读 general/score/device；片段请求改 RequestFanOut.run(visibleUnits)；新增总览卡、综合成绩排名卡、设备占比行与小节元信息行（学习 hh:mm:ss · N 次 · 完成于 · 限时）；任务点取 taskcount 解析。

### 脱敏（1）

- **公开产物脱敏（9.80.50）** — 更新日志、README、协议文档（04-完美校园、23-扩展平台只读）、源码注释与单测夹具里的姓名、学号、手机号、密码、令牌换成张三/李四/王五、202600000001~3、13800138001、demo-password 与占位 UUID；本地运行时会话文件不在公开仓库内，保留不动。个人站 index.html、p/haut-assistant.html、_gen/projects.json、site_meta 与 GitHub 公开仓库 README/docs 同步替换。

### 发布（1）

- **旧 APK 重建与旧 release 撤下** — 旧 APK 的 assets/protocol/ 里仍带真实账号文本（zip 扫描 6 处），9.80.50 重建后扫描 0 命中；发布新版本后删掉 v9.80.49 这个 body 含学号的 release。

## 截图

<details>
<summary>展开全部 9 张</summary>

![截图 2](docs/screenshots/02.jpg)

![截图 3](docs/screenshots/03.jpg)

![截图 4](docs/screenshots/04.jpg)

![截图 5](docs/screenshots/05.jpg)

![截图 6](docs/screenshots/06.jpg)

![截图 7](docs/screenshots/07.jpg)

![截图 8](docs/screenshots/08.jpg)

![截图 9](docs/screenshots/09.jpg)

</details>

## 技术栈

`Kotlin` `Jetpack Compose` `Room` `OkHttp` `jsoup`

## 直接下载

成品挂在 GitHub Release（不进 Git 历史）：[haut-assistant-9.80.50.apk](https://github.com/XxxGBRCxxX/haut-assistant/releases/tag/v9.80.50)（31,727,295 字节 / 30.3 MB）

```
SHA256  f3f3590fed07923e6c469a797b658fbeb4999e082abfc22209dd42c21db16686
```

更新于 2026-12-30（文件在仓库里最后一次变化的时间）。

打不开 GitHub 时把下载地址套一层镜像：`https://gh-proxy.com/` + 原地址（服务器直出）。

Android 8.0 以上直接安装；只保留最新版安装包。

## 快速开始

**环境**

Android 8.0+（minSdk 24），JDK 17 + Android SDK 34。`gradlew` 已带，无 IDE 也能构建。

**构建**

```
cd <本仓库>
gradlew assembleDebug
# 产物 app/build/outputs/apk/debug/app-debug.apk
```

**设计稿**

`design/` 下有界面渲染脚本与效果图，改界面前先看 `docs/ui-contract.md`。

**AI 能力**

内置「工大 AI」走 OpenAI 兼容接口，key 在应用内「设置」里填，不写进代码。

## 参考项目

本项目在设计与实现过程中参考了以下开源项目与技术资料：

- [OkHttp](https://github.com/square/okhttp)
- [jsoup](https://jsoup.org/)
- [Room 持久化库](https://developer.android.com/jetpack/androidx/releases/room)
- [CameraX](https://developer.android.com/media/camera/camerax)
- [Coil 图片加载](https://coil-kt.github.io/coil/)
- [ZXing](https://github.com/zxing/zxing) — 单一完整版；教务正方、移动门户与学习通三渠道课表合并去重。
- [Zolohacker/EasyRun](https://github.com/Zolohacker/EasyRun) — 刷课脚本 EasyRun（批量执行与进度上报思路参考）
- [MetaQiu/xxtSignApi](https://github.com/MetaQiu/xxtSignApi) — 学习通签到签名接口（签到模块协议参考）
- [HEDBS/chaoxing-sign](https://github.com/HEDBS/chaoxing-sign) — 超星签到协议实现（位置/二维码签到对照）
- [3425734131/GoodSign](https://github.com/3425734131/GoodSign) — 签到实现参考
- [jaydenxiao2016/JEasyCheck](https://github.com/jaydenxiao2016/JEasyCheck) — Android 版本检查与更新弹窗框架参考
- [GinsMooc](https://github.com/ginnnnnncc/GinsMooc) — 学习通 / MOOC 自动学习与题库参考项目，仅作个人页资料收录；HAUT 未接入自动答题

感谢原作者的公开工作。

## 引用的资源与接口

- [教务系统](https://jwglxt.haut.edu.cn)
- [统一身份认证](https://mapp.haut.edu.cn/cas/login)
- [学校 WebVPN](https://webvpn.haut.edu.cn)
- [图书馆（智慧空间）](https://libspace.haut.edu.cn)
- [校园地图](https://gis.haut.edu.cn/#/)
- [工大 AI](https://chat.haut.edu.cn)
- [学工系统（请假与违纪）](https://xgxt.haut.edu.cn)
- [宿舍水电（万校园）](https://xqh5.17wanxiao.com)
- [学习通签到页](https://mobilelearn.chaoxing.com)
- [快递 100 接口](https://api.kuaidi100.com)
- [天气接口（Open-Meteo）](https://api.open-meteo.com)
- [QQ 群入口](https://qm.qq.com/q/4OQImGYN9K)
- [工大体质监测](https://tzjc.haut.edu.cn)
- [中国大学 MOOC](https://www.icourse163.org)

## 关于 Vibe Coding

功能由人按真实痛点点名，AI 写 Compose 界面、解析逻辑与单测，人上真账号走查并在交接文档里记门禁数字与「还没验到什么」，红了先判断哪边错。

> 本项目的开发方式属于 Vibe Coding：由人确定方向、结构与验收标准，AI 承担大量具体编码与排查，人负责逐项核对、跑通、改口径。代码按"能跑通、说得清"的标准交付，不假装是流水线工程。

## 现状与已知不足

9.80.50：公开产物脱敏——更新日志、README、协议文档、源码注释与单测夹具里的真实姓名、学号、手机号、密码与会话 token 统一换成占位示例；个人站与公开仓库同步替换，旧安装包重建；全量 415 个测试类 / 4938 项单测通过。

## 交流

QQ 群：**1131347924**

<img src="assets/qq-group.png" width="240" alt="QQ 群二维码">

## 声明

- 本项目为个人学习与自用工具，代码仅供交流参考，请自行评估在你所在环境中的合规性。
- 仓库内不含任何真实账号、密钥、题库或他人隐私数据；示例配置中的凭据均为占位符。
- 与项目无关的第三方平台、商标、接口归各自所有者。


<!-- kit:footer -->

---

## 许可证

本仓库以 **MIT** 许可发布，见 [LICENSE](LICENSE)。转载、二次开发请保留版权声明。

## 反馈

- 问题与建议：本仓库 Issues
- 交流群：QQ 群 **1131347924**（[一键加群](https://qm.qq.com/q/6AIIn87Luo)）
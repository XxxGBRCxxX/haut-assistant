package com.haut.assistant.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.BuildConfig
import com.haut.assistant.export.PromoImage
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection

/**
 * 关于页：这东西是什么、能做什么、最近更新了什么、数据从哪来、数据去了哪里、哪些事它做不到、
 * 用了谁的开源库。
 *
 * ## 为什么要一个 ViewModel 参数
 * 这是二级页，顶部要有返回箭头，而返回箭头要 [androidx.compose.ui.Modifier] 之外的
 * 导航栈（[Nav]）。导航栈挂在 [RootViewModel] 上（`vm.nav`），所以二级页统一接
 * `vm`；本页除此之外**不读任何状态** —— 没有账号也能照常打开。
 *
 * ## 这一页的文案纪律
 * 每块说明最多两句：一句话说不完的说明，就是还没想清楚。每条只回答四件事之一
 * —— 这是什么 / 数据从哪来 / 存不存本机 / 怎么用；重复的话、比喻、替自己辩解的话一起删。
 * 「已知限制」里写的每一条都必须是**真做不到**的事，不许写成营销话术；「能做什么」用
 * [FEATURES]，每一条都得在源码里对得上（照 README「需求条目 → 落点」那张表列，
 * 表上没有的就不写）。
 * 「能做什么」与「最近更新」的数字、分享话术、免责声明都搬去了 [AboutText.kt]，
 * 与更多页共用一份 —— 改文案只改那一个文件，这一页只负责把它们摆出来。
 * 「数据与隐私」里写的每一条都在源码里有对应实现（`CredentialVault`、`SessionRepo`、本地课表表）。
 * 拿不准的一律不写 —— 关于页写错了比不写更糟，用户是拿它当依据的。
 */
@Composable
fun AboutScreen(vm: RootViewModel) {
    val ctx = LocalContext.current

    // 本页的入口只有设置页一处（更多页原来那行已删）。返回箭头走 [Nav.back]，
    // 所以从设置页进来就回设置页、从别处进来就回别处 —— 不再另加一颗「回设置」的路标。
    GdBackPage(nav = vm.nav, title = "关于") { inner ->
        com.haut.assistant.ui.common.PageScrollHost("关于") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
                Spacer(Modifier.height(24.dp))

                // ---------------------------------------------------- 图标 / 名字 / 版本
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 用矢量图标占位：AGP 8 起 R.mipmap.x 不能写进 const val，
                    // 而这里的图标只是页面上的一个标识，不走清单里的启动图标
                    Icon(
                        imageVector = Icons.Filled.School,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("HAUT", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(4.dp))
                    // 版本号只有一个真源：BuildConfig（取 app/build.gradle 的 versionName / versionCode），
                    // 编译类型与最低支持的 Android 版本也同样能从工程里对上，不另写一份手抄的数字。
                    // 这一句的措辞与更多页页脚那一行**是同一份** —— 走 AboutText.kt 的 versionLine。
                    Text(
                        text = versionLine(
                            BuildConfig.VERSION_NAME,
                            BuildConfig.VERSION_CODE,
                            buildTypeText(BuildConfig.DEBUG)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "最低支持 Android 8.0（minSdk 26）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // ---------------------------------------------------- 这是什么
                GdSection("这是什么")
                Paragraph(
                    "HAUT是面向河南工业大学在校生的第三方教务辅助工具：" +
                        "看课表、查成绩、查教务信息、按自己定的规则抢课。"
                )
                // 第二段交给 AboutText.kt 的 DISCLAIMER_TEXT：更多页页脚用的也是那一句，
                // 两页共用一份，改一处两页一起改。段落样式由 Paragraph 沿用本节原来的写法。
                Paragraph(DISCLAIMER_TEXT)

                // ---------------------------------------------------- 软件功能（按板块）
                // 前十六条与介绍图一一对应；这里只做分类展示，不改 AboutText 里的原始顺序。
                GdSection("软件功能")
                for ((group, items) in groupedFeatures()) {
                    Text(
                        group,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                    for (line in items) {
                        Bullet(line)
                    }
                }

                // ---------------------------------------------------- 参考项目
                GdSection("参考项目")
                Paragraph("协议与界面的公开资料只用于理解接口和字段，应用不代替学校作任何结论。")
                for (line in REFERENCE_PROJECTS) {
                    Bullet(line)
                }

                // ---------------------------------------------------- 各版本更新日志
                GdSection("各版本更新日志")
                for ((version, items) in VERSION_LOGS) {
                    Text(
                        version,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                    for (line in items) {
                        Bullet(line)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Paragraph("更早的更新记录保留在 README 与 docs 文档里。")

                // ---------------------------------------------------- 数据来源
                GdSection("数据来源")
                Paragraph(
                    "数据来自河南工业大学教务系统，登录走学校的统一身份认证；" +
                        "应用自己没有云端账号体系，也没有第二个数据来源。"
                )
                // 第六批加的图书馆这条线：书与座位的数据其实来自学校的两套系统，
                // 它们不是本应用的后端 —— 这条界限不说清，用户会以为是我们自己存的书目。
                Paragraph(
                    "图书馆的书目、馆藏与座位数据来自学校的图书检索系统与图书馆空间预约系统，" +
                        "用的是学校那套统一身份认证；两个系统各登各的，登录状态互不通用。"
                )

                // ---------------------------------------------------- 数据与隐私
                GdSection("数据与隐私")
                Paragraph(
                    "账号密码用 Android Keystore 里的密钥加密（AES-256-GCM）之后存在本机，" +
                        "明文不落盘；教务 Cookie 按账号分开存，退出登录只清当前这个账号的那一份。"
                )
                Paragraph(
                    "自己在本机改过的课表（加课、改时间、备注）只存在本机数据库里，不会提交回教务系统。" +
                        "加密挡的是「文件被拷走」：它挡不住拿到 root 权限、能在这台手机上以本应用身份运行代码的人。"
                )
                // 第六批的图书馆：两套系统各有一条自己的登录态，和教务那份一样按账号分开存本机，
                // 三者互不影响 —— 这一点关于页必须说，不然「为什么又让我登一次」会反复被问。
                Paragraph(
                    "图书馆的书目检索系统与空间预约系统各有一条自己的登录状态，也按账号分开存在本机、" +
                        "用同一套本机加密；它与教务那份是三件独立的东西，一份过期不会带着另外两份一起掉。"
                )

                // ---------------------------------------------------- 已知限制
                GdSection("已知限制")
                Bullet(
                    "教务页面结构一改，成绩、教务信息这类页面的解析就可能失效；" +
                        "那种时候应用会把失败的原因原文显示出来，而不是拿旧数据糊弄。"
                )
                Bullet(
                    "抢课的冲突校验在教务服务端，本机无法预判，只能等服务端回话并把返回的原文显示出来。"
                )
                Bullet(
                    "选课用的动态参数每次请求都要重新获取（教务每次都会换），所以没法缓存加速，" +
                        "抢课时的首次请求会明显慢一点。"
                )
                // 图书馆这条线的如实的话。2026-10-15 夜里那一批把「只能在云上工大里签到」这条改掉了：
                // 签到现在应用内就能做（走平台公开的那几个接口），但它**还没在开馆时段真签成过**，
                // 所以这里说的是「能点、结果照平台说」，不是「保证签得上」。
                Bullet(
                    "图书馆的签到要不要走到馆内、开蓝牙或定位，是平台说了算：应用会把请求发出去、" +
                        "把平台的原话显示出来（签到前会顺手请你在系统里打开蓝牙）。但这条成功分支" +
                        "还没在开馆时段验证过，所以它是「试一次」，不是承诺。"
                )
                Bullet(
                    "图书馆的预约要在学校的平台上真约成一次才算数：2026-10-15 在模拟器上真约成过一次" +
                        "（约上之后又取消了，没占着座位），提交的请求里少写一个秒数平台就会回绝，" +
                        "所以这里说的是那条路真的通、不是猜的。"
                )
                Bullet(
                    "座位提醒是这台手机上的闹钟：到点响一声叫你去签到。签到这一步在「我的」里也能做" +
                        "（成不成看平台与定位），手机没给精确闹钟权限时提醒可能晚几分钟。"
                )
                // 2026-10-15 夜里那一批新增的三条：倒计时与自动取消的边界、蓝牙这件事做不到的那一半、
                // 抢课在非选课期到底会不会自己抢（我们只敢说到确定的那部分）。
                Bullet(
                    "「离违约还剩多少分钟」那条倒计时按平台的规矩算（开始后 65 分钟内不签到记违约），" +
                        "自动取消也按这个时刻动手；但平台那边的秒数与我们这台手机的钟可能差几十秒，" +
                        "真取消时以平台回的为准。"
                )
                Bullet(
                    "签到前请你在系统里打开蓝牙这件事，应用做不到替你开（Android 6.0 起只能弹那个确认框）；" +
                        "自动签到跑的时候人在别的页面、弹不出框，所以它只会在通知里如实报蓝牙当时的状态。"
                )
                Bullet(
                    "抢课任务在非选课时间段到底是被教务挡住、还是会一直重试，本应用只知道教务那句话怎么说" +
                        "（页面会照抄给你），不知道你是不是真的会被拦，也不知道学校的选课时间表。"
                )
                // 第八批自己验出来的两条：精确闹钟是系统里的一项授权（不是我们不发），校园地图的三维画布
                // 要靠 WebView 真跑 WebGL，模拟器里那片是空白的。
                Bullet(
                    "「到点就提醒」要系统给这项应用「闹钟和提醒」的权限（Android 12 起默认不给）：" +
                        "不给也能提醒，只是可能比设定时间晚几分钟。应用内目前不会主动带你去开，去系统的" +
                        "「应用信息 → 闹钟和提醒」里开一下最准。"
                )
                Bullet(
                    "校园地图是内置的学校网页：三维画布要有 WebGL 才画得出来，模拟器里那片是空白的，" +
                        "页面上其它内容（搜索、楼层、数据）照常。"
                )
                // 本批（2026-10-15）自己验出来的三条：图书馆那几个写操作只把参数形状验过、
                // 闹钟这件事的边界（强行停止 / 省电策略）、以及自动签到那份「意愿」的性质。
                Bullet(
                    "图书馆那几颗按钮（签到、临时离开、回到座位、签退、取消预约）走的是学校平台的接口，" +
                        "参数已经核对过，但成功那一步还没在开馆时段验证过（闭馆前后平台连座位图都不给查）。" +
                        "所以它们现在是「试一次」：平台回什么，界面上就照实显示什么。"
                )
                Bullet(
                    "预约助手与「到点没来就取消」都是这台手机上的闹钟在跑：应用被强行停止、或者被系统的" +
                        "省电策略压着的时候，可能会晚一点甚至不跑；重启或升级之后，要等你下次打开应用才重新排上。"
                )
                Bullet(
                    "自动签到只在你打开那个开关的时候才试一次，能不能签上还取决于平台与定位，" +
                        "没签上会照实告诉你。"
                )

                // ---------------------------------------------------- 开源许可与致谢
                GdSection("开源许可与致谢")
                Paragraph("这个应用站在下面这些开源项目上，在此致谢：")
                Spacer(Modifier.height(6.dp))
                for (lib in OPEN_SOURCE_LIBS) {
                    Text(
                        text = "· $lib",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "以上项目各自的许可证以它们的官方仓库为准。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(32.dp))
        }
        }
    }
}

/** 一段正文。关于页里到处是这种东西，行距与段间距集中在这里。 */
@Composable
private fun Paragraph(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    )
}

/** 「能做什么」与「已知限制」里的一条。用一个小圆点起头，逐条清点，不写成一大段。 */
@Composable
private fun Bullet(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text("•", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.size(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/**
 * 实际用到的开源库。**只列真的在 `app/build.gradle` 里的**，
 * 凑数会把这一页的可信度一起赔进去。
 */
private val OPEN_SOURCE_LIBS = listOf(
    "Kotlin",
    "Jetpack Compose（Material 3）",
    "OkHttp",
    "Room",
    "DataStore",
    "Coil",
    "jsoup"
)



// 「能做什么」那一大串（现在是 26 条，前 16 条与介绍图一一对应）与那段分享话术原来写在这里，现在搬去了 `AboutText.kt`，
// 与更多页共用一份（理由见那个文件顶部的说明，验收线是
// `AboutTextTest.分享话术与免责声明两页只留一份`）。

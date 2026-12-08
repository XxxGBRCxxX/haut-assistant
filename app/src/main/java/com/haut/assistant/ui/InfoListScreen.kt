package com.haut.assistant.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.model.InfoPage
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.InfoApi
import com.haut.assistant.net.api.InfoPages
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdInfoCardRow
import com.haut.assistant.ui.common.GdLoading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale

/**
 * 教务信息查询的入口页：列出教务首页那几块面板（[InfoPages.ALL]），每页都能看到「最近一次拉取时间」。
 *
 * ## 为什么清单来自 [InfoPages] 而不是写死在这里
 * 这些页的 `gnmkdm` 在不同学院/年级会变，而且**有的账号菜单上根本没有这一项**
 * （2026-10-13 真账号实测：2026 级新生的菜单上没有旷课预警、公选课学分）。清单只有一处，
 * 改的时候不会漏掉某个引用点；「没有这一项」由 [InfoPages.MISSING_HINT] 这条消息统一认。
 *
 * ## 「全部刷新」为什么一次打一个、不并发
 * 打的都是同一台正方，教务在选课期间对并发很敏感；串行最多慢几秒，
 * 被风控挡掉是几分钟都恢复不了的。**任何一个失败都要如实报出来**，
 * 而「这个账号没有这一项」要单独说 —— 它既不是成功也不是失败，用户重试一万次也没用。
 */
@Composable
fun InfoListScreen(vm: RootViewModel) {
    val nav = vm.nav
    val accountId = vm.ui.accountId
    val session = vm.sessions.current()

    // 落库的页面（用来显示每页的最近拉取时间）
    var pages by remember { mutableStateOf<List<InfoPage>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    // 刷新之后让「最近拉取时间」立刻跟着变
    var refreshKey by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    // 刷新结果汇总。空串 = 这一轮还没点过刷新
    var summary by remember { mutableStateOf("") }
    var summaryBad by remember { mutableStateOf(false) }
    // 这一轮刷新里「教务里没有这一项」的页（key）。它不是失败，但也不能装作拉到了：
    // 2026-10-13 真账号实测，2026 级新生的菜单上没有旷课预警/公选课学分这几项。
    var missingKeys by remember { mutableStateOf<Set<String>>(emptySet()) }

    // 相对时间要自己往前走：不 tick 的话「刚刚拉取」会一直是刚刚
    var nowTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowTick = System.currentTimeMillis()
        }
    }

    LaunchedEffect(accountId, refreshKey) {
        pages = withContext(Dispatchers.IO) { vm.repo.info.all(accountId) }
        loaded = true
    }

    val scope = rememberCoroutineScope()

    /** 逐个拉四个页面。返回时把成功/失败都写进 summary。 */
    suspend fun refreshAll() {
        val s = session
        if (s == null) {
            summary = "还没登录，先登录再刷新"
            summaryBad = true
            return
        }
        refreshing = true
        summary = ""
        summaryBad = false
        var ok = 0
        var needLogin = false
        val missing = LinkedHashSet<String>()
        val failed = ArrayList<String>()
        withContext(Dispatchers.IO) {
            for (page in InfoPages.ALL) {
                val outcome = runCatching { InfoApi(s).fetch(page.key, page.path, page.title) }
                    .getOrElse { NetResult.Failed(it.message ?: it.javaClass.simpleName, it) }
                val got = outcome.valueOrNull()
                if (got != null) {
                    runCatching { vm.repo.info.save(got, accountId) }
                        .onSuccess { ok++ }
                        .onFailure { failed.add("${page.title}（取到了但存不进本机：${it.message ?: "未知错误"}）") }
                } else if (InfoPages.isMissing(outcome.message(""))) {
                    // 菜单上没有这一项：不算失败，也不能算成功 —— 单独数、单独说
                    missing.add(page.key)
                } else {
                    when (outcome) {
                        is NetResult.NeedLogin -> needLogin = true
                        else -> Unit
                    }
                    failed.add("${page.title}（${outcome.message("拉取失败")}）")
                }
            }
        }
        refreshing = false
        missingKeys = missing
        // 这一轮真的从教务拉到了至少一页 —— 「最近一次同步」就该往前走。
        // 一页都没拉到（全失败 / 全是没有这一项）就不动它：那是失败，不是同步过。
        if (ok > 0) vm.touchSync()
        val total = InfoPages.ALL.size
        summary = buildString {
            append("$total 个页面里 $ok 个刷新成功")
            if (missing.isNotEmpty()) {
                append("，${missing.size} 个这个账号的教务里没有（")
                append(missing.mapNotNull { k -> InfoPages.byKey(k)?.title }.joinToString("、"))
                append("）")
            }
            if (failed.isNotEmpty()) append("，${failed.size} 个失败：" + failed.joinToString("；"))
        }
        summaryBad = failed.isNotEmpty()
        refreshKey++
        // 需要重新登录：把人引到登录页，**不自动重登**（密码可能已经改了）
        if (needLogin) {
            vm.onNeedLogin("登录已过期，请重新登录")
            nav.push(Route.UnifiedLogin)
        }
    }

    GdBackPage(
        nav = nav,
        title = "教务信息",
        actions = {
            if (refreshing) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            } else {
                IconButton(onClick = { scope.launch { refreshAll() } }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "全部刷新")
                }
            }
        }
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            when {
                session == null -> GdEmpty(
                    title = "还没登录教务系统",
                    hint = "教务信息要登录之后才能查。登录用的是学校统一身份认证的学号和密码。",
                    action = {
                        OutlinedButton(onClick = { nav.push(Route.UnifiedLogin) }) { Text("去登录") }
                    }
                )

                !loaded -> GdLoading("正在读本机缓存的教务信息")

                pages.isEmpty() -> Column(Modifier.fillMaxSize()) {
                    if (summary.isNotBlank()) SummaryLine(summary, summaryBad)
                    Box(Modifier.fillMaxSize()) {
                        GdEmpty("还没有教务信息", "点上面的刷新从教务系统拉取")
                    }
                }

                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                ) {
                    // 先交代这一列是什么、从哪儿来，再是刷新结果
                    Text(
                        text = listNote(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                    if (summary.isNotBlank()) SummaryLine(summary, summaryBad)
                    for (page in InfoPages.ALL) {
                        val fetchedAt = pages.firstOrNull { it.key == page.key }?.fetchedAt ?: 0L
                        val miss = page.key in missingKeys
                        GdInfoCardRow(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            onClick = {
                                nav.push(Route.InfoDetail(page.key, page.title, page.path))
                            }
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(page.title, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    describe(page.key) + "\n" +
                                        (if (miss) "教务里没有这一项：这个账号的菜单上找不到它"
                                        else "最近拉取：" + fetchedAgo(fetchedAt, nowTick)),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 刷新结果那一行。失败要说清是哪几页失败，所以用 error 色单独占一行。 */
@Composable
private fun SummaryLine(text: String, bad: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

/**
 * 这一页能查到什么。写清楚是为了让用户知道点进去该期待什么。
 *
 * 认不出这个 key（教务新加的页）就回空串 —— 编一句「教务系统里这一页的内容」，
 * 等于替教务说了它没说过的话。
 */
internal fun whatYouGet(key: String): String = when (key) {
    "student_info" -> "学号、姓名、学院专业、班级、入学时间与教务照片"
    "user_info" -> "教务首页上的个人信息：姓名、学号、学院。学籍页打不开时用它兜底"
    "warn_study" -> "学业预警等级与每学期的学分情况"
    "warn_truant" -> "旷课记录与累计旷课学时"
    "elective_credit" -> "公选课各模块的要求学分与已获学分"
    else -> ""
}

/** 列表上那一行小字：认不出这个 key 时兜一句「教务系统里这一页的内容」。 */
private fun describe(key: String): String =
    whatYouGet(key).ifEmpty { "教务系统里这一页的内容" }

/**
 * 详情页顶上那一行「这是什么、从哪儿来」。
 *
 * 教务**未必给页面标题**：给不了就如实说「教务没给这一页标题」，不拿路径或者
 * 「学生信息」编一个出来；后半句来自 [whatYouGet]，认不出的 key 就只说来源。
 */
internal fun pageSourceLine(page: InfoPage): String {
    val t = page.title.trim()
    val head = if (t.isEmpty()) {
        "来源：教务系统（教务没给这一页标题）"
    } else {
        "来源：教务系统里的「" + t + "」"
    }
    val what = whatYouGet(page.key)
    return if (what.isEmpty()) head else head + " · 这一页能查到：" + what
}

/** 列表顶上那一行：这一列是什么、从哪儿来、「最近拉取」是谁的时间。 */
internal fun listNote(): String =
    "这一列就是教务系统（正方）菜单上的入口，点一行进去看那一页的内容；" +
        "「最近拉取」是这台手机最后一次从教务拿到它的时间。"

/**
 * 最近一次拉取时间，说成中文相对时间。
 *
 * 没拉过回「还没查过」——**不许回「0 秒前」或者今天的时间**：
 * 没查过和刚查过对用户是两件事，说错了会让人以为数据是新的。
 */
internal fun fetchedAgo(fetchedAt: Long, now: Long): String {
    if (fetchedAt <= 0L) return "还没查过"
    val diff = now - fetchedAt
    if (diff < 0L) return "刚刚"
    val minute = 60_000L
    val hour = 60L * minute
    val day = 24L * hour
    return when {
        diff < minute -> "刚刚"
        diff < hour -> "${diff / minute} 分钟前"
        diff < day -> "${diff / hour} 小时前"
        diff < 2L * day -> "昨天"
        else -> {
            val c = Calendar.getInstance()
            c.timeInMillis = fetchedAt
            String.format(
                Locale.US,
                "%d-%02d-%02d %02d:%02d",
                c.get(Calendar.YEAR),
                c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH),
                c.get(Calendar.HOUR_OF_DAY),
                c.get(Calendar.MINUTE)
            )
        }
    }
}

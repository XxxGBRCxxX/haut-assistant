package com.haut.assistant.ui.xueshi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.ui.common.GdSubBar
import com.haut.assistant.xueshi.XsBook
import com.haut.assistant.xueshi.XsCategory
import com.haut.assistant.xueshi.XsClassify
import com.haut.assistant.xueshi.XsEntry
import com.haut.assistant.xueshi.XsProfile
import com.haut.assistant.xueshi.XsMonth
import com.haut.assistant.xueshi.XsRule
import com.haut.assistant.xueshi.XsTerm
import com.haut.assistant.xueshi.XsStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 第二课堂学时统计（2026-11-08 新增）。
 *
 * ## 页面结构（与学习通 / 图书馆一样用底部标签栏）
 * 1. **概览** —— 总学时、距 120 学时还差多少、六大类各多少（实时计算）；
 * 2. **记录** —— 一条一条列出来，点开改、右侧删；
 * 3. **新增** —— 表单：分类 / 名称 / 学时 / 证明人 / 备注 / 日期 / 截图 + **粘贴通知自动判类型**；
 * 4. **导出** —— 汇总表（xlsx）与整包（zip，结构照用户给的 `材料2606钱姚敏29学时.zip`）。
 *
 * ## 数据放在哪
 * `filesDir/xueshi/acct_<账号>.json`（见 [XsStore]），截图拷进 `filesDir/xueshi/img/`。
 * 与账号绑定：换账号看到的是各自的记录，不会混。
 *
 * ## 明确不做的事
 * - **不联网**：学时不来自任何接口，全在本机记；
 * - **不替用户改分类**：通知判不准就写「无法确定」，让人自己选；
 * - **不编学时**：认定表的数字只在「认定标准」页展示给人看，不自动填进记录。
 */
private val XS_TABS = listOf("概览", "记录", "新增", "导出", "标准")

@Composable
fun XsScreen(nav: com.haut.assistant.ui.Nav) {
    val ctx = LocalContext.current
    val accountId = remember { Prefs.curAccountId(ctx) }
    var tab by remember { mutableStateOf(0) }
    var book by remember { mutableStateOf(XsStore.load(ctx, accountId)) }
    var notice by remember { mutableStateOf("") }
    // 本学期：与课表页同一个 Semester（含第一周周一），学期区间靠它推
    val semester = remember { Prefs.semester(ctx, accountId) }
    // 教务写着的学期最后一天（校历页拉过一次才有）；没拉过就退回 20 周估算
    val termEnd = remember { Prefs.termEndOf(ctx, accountId) }
    val termStart = remember { Prefs.termClockStartOf(ctx, accountId) }

    fun refresh() {
        book = XsStore.load(ctx, accountId)
    }

    fun save(next: XsBook) {
        XsStore.save(ctx, accountId, next)
        book = next
    }

    GdBackPage(nav = nav, title = "学时统计") { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.weight(1f)) {
                when (tab) {
                    0 -> XsOverviewPane(book, semester.copy(startDate = termStart), termEnd)
                    1 -> XsEntriesPane(
                        book = book,
                        onDelete = { e ->
                            XsStore.deleteImages(ctx, e)
                            save(book.copy(entries = book.entries.filter { it.id != e.id }))
                            notice = "已删掉「" + e.title + "」"
                        }
                    )
                    2 -> XsAddPane(
                        ctx = ctx,
                        book = book,
                        onSave = { e ->
                            val next = book.copy(entries = book.entries + e)
                            save(next)
                            notice = "已添加「" + e.title + "」" + XsRule.hoursText(e.hours) + " 学时，总计 " +
                                XsRule.hoursText(next.totalHours) + " 学时"
                            tab = 1
                        }
                    )
                    3 -> XsExportPane(
                        ctx = ctx,
                        book = book,
                        onProfile = { p -> save(book.copy(profile = p)); notice = "表头信息已保存" },
                        onNotice = { notice = it },
                        // 导入之后要整本落盘（记录 + 表头一起），只存表头会把新记录丢掉
                        onBook = { next -> save(next); notice = "已导入到记录里" }
                    )
                    else -> XsRulesPane()
                }
            }
            if (notice.isNotBlank()) {
                Text(notice, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            GdSubBar(titles = XS_TABS, icons = listOf(Icons.Filled.EventNote, Icons.Filled.List, Icons.Filled.Add, Icons.Filled.Info, Icons.Filled.Description), selected = tab, onPick = { tab = it })
        }
    }
}

// ────────────────────────── 标准（认定办法原文） ──────────────────────────

/**
 * 认定办法（离线副本）。
 *
 * assets 里那份 HTML 是从学院发的 docx 转出来的，**三张表原样保留**：
 * 六大类每学期最低要求、学时认定表（九个级别 × 四档奖项）、学生干部学时。
 * 用 WebView 而不是把条款拆成 Compose 控件，是因为表格在手机上只有真渲染出来才对得上号。
 */
@Composable
private fun XsRulesPane() {
    androidx.compose.ui.viewinterop.AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            android.webkit.WebView(ctx).apply {
                settings.javaScriptEnabled = false
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                loadUrl("file:///android_asset/xueshi_rules.html")
            }
        }
    )
}

// ────────────────────────── 概览 ──────────────────────────

@Composable
private fun XsOverviewPane(book: XsBook, semester: com.haut.assistant.data.model.Semester, termEnd: String = "") {
    val total = book.totalHours
    val termHours = XsTerm.hoursInTerm(book, semester.startDate, termEnd)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        // 总计
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("总学时", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(XsRule.hoursText(total), style = MaterialTheme.typography.displaySmall)
                    Text(
                        "  学时（" + XsRule.credits(total) + " 学分）",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { XsRule.progress(total) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (XsRule.remaining(total) > 0)
                        "毕业要求 " + XsRule.hoursText(XsRule.HOURS_FOR_GRADUATION) + " 学时，还差 " +
                            XsRule.hoursText(XsRule.remaining(total)) + " 学时"
                    else
                        "已经够 " + XsRule.hoursText(XsRule.HOURS_FOR_GRADUATION) + " 学时（4 学分）了",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        // ── 本学期进度（用户 2026-11-08：每学期 15 学时；学期区间从校历/课表的开学日推）──
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("本学期", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(XsRule.hoursText(termHours), style = MaterialTheme.typography.headlineMedium)
                    Text(
                        " / " + XsRule.hoursText(XsTerm.TERM_HOURS) + " 学时",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { XsTerm.progress(termHours) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    XsTerm.termLine(book, semester, termEnd),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        GdSection("六大类分布")
        for ((cat, hours) in book.hoursByCategory()) {
            val count = book.of(cat).size
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(cat, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(
                    XsRule.hoursText(hours) + " 学时（" + count + " 条）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }
        val unknown = book.entries.count { XsCategory.normalize(it.category) == XsCategory.UNKNOWN }
        if (unknown > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                "有 " + unknown + " 条还是「无法确定」：导出时它们会单独放一栏，别当成某一类交上去。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(Modifier.height(12.dp))
        // **按月份查看**（2026-11-30 用户要求）：材料是按月交的，老师也按月催，
        // 「这个月攒了几学时」比「本学期共多少」更贴近实际用法。
        GdSection("按月份看")
        val months = XsMonth.group(book.entries)
        if (months.isEmpty()) {
            Text(
                "还没有记录。加一条（填上日期）之后，这里会按月汇总。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            for (m in months) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(m.label, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            XsMonth.lineOf(m, XsTerm.TERM_HOURS),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // 这个月占本学期的比例，一条细进度条（没有学期基准就不画）
                    if (XsTerm.TERM_HOURS > 0) {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { (m.hours / XsTerm.TERM_HOURS).coerceIn(0.0, 1.0).toFloat() },
                            modifier = Modifier.width(64.dp)
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
            val undated = months.firstOrNull { it.key == XsMonth.NO_DATE }
            if (undated != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "有 " + undated.count + " 条没写日期，归在「没写日期」那一栏 —— 补上日期才会算进某个月。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        GdSection("建议的最低要求（认定办法表 0）")
        for ((cat, credits) in XsRule.MIN_CREDITS) {
            val have = book.of(cat).sumOf { it.hours }
            val need = credits * XsRule.HOURS_PER_CREDIT
            Text(
                cat.substring(0, minOf(6, cat.length)) + "… 建议 " + XsRule.hoursText(need) + " 学时，现在 " +
                    XsRule.hoursText(have) + " 学时" + if (have >= need) " ✓" else "",
                style = MaterialTheme.typography.bodySmall,
                color = if (have >= need) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ────────────────────────── 记录 ──────────────────────────

@Composable
private fun XsEntriesPane(book: XsBook, onDelete: (XsEntry) -> Unit) {
    var pending by remember { mutableStateOf<XsEntry?>(null) }
    if (book.entries.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                "还没有任何学时记录。点下面的「新增」，把活动名、学时、截图填进去；" +
                    "也可以直接粘贴老师发的通知，让它先判个类型。",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    } else {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            items(book.entries, key = { it.id }) { e ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.title.ifBlank { "（没写活动名）" }, style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                e.category + " · " + XsRule.hoursText(e.hours) + " 学时" +
                                    (if (e.date.isNotBlank()) " · " + e.date else "") +
                                    (if (e.witness.isNotBlank()) " · 证明人 " + e.witness else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (e.images.isNotEmpty()) {
                                Text(
                                    "有 " + e.images.size + " 张截图",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(onClick = { pending = e }) {
                            Icon(Icons.Filled.Delete, contentDescription = "删除这一条")
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    pending?.let { e ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("删掉这一条？") },
            text = { Text("「" + e.title + "」" + XsRule.hoursText(e.hours) + " 学时，连同它的截图一起删掉。删了找不回来。") },
            confirmButton = {
                TextButton(onClick = { onDelete(e); pending = null }) { Text("删掉") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("算了") } }
        )
    }
}

// ────────────────────────── 新增 ──────────────────────────

@Composable
private fun XsAddPane(
    ctx: android.content.Context,
    book: XsBook,
    onSave: (XsEntry) -> Unit
) {
    var category by remember { mutableStateOf(XsCategory.UNKNOWN) }
    var title by remember { mutableStateOf("") }
    var hours by remember { mutableStateOf("") }
    var witness by remember { mutableStateOf("") }
    var done by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var date by remember {
        mutableStateOf(SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date()))
    }
    var noticeText by remember { mutableStateOf("") }
    var verdictText by remember { mutableStateOf("") }
    val hoursValue = hours.trim().toDoubleOrNull() ?: 0.0
    val warn = if (hours.isBlank()) "" else XsRule.warn(hoursValue, category)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))

        // ── 粘贴通知判类型 ──
        GdSection("从活动通知判类型（可选）")
        OutlinedTextField(
            value = noticeText,
            onValueChange = { noticeText = it },
            label = { Text("把老师发的通知整段粘进来") },
            minLines = 3,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = {
                    val v = XsClassify.classify(noticeText)
                    category = v.category
                    if (v.title.isNotBlank() && title.isBlank()) title = v.title
                    if (v.hintHours != null && hours.isBlank()) hours = XsRule.hoursText(v.hintHours)
                    verdictText = XsClassify.explain(v)
                },
                enabled = noticeText.isNotBlank()
            ) { Text("判断类型") }
        }
        if (verdictText.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(verdictText, style = MaterialTheme.typography.bodySmall)
            Text(
                "判断只是建议：类型、名称、学时都可以改。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ── 分类 ──
        Spacer(Modifier.height(10.dp))
        GdSection("类型")
        for (row in XsCategory.ALL.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                for (c in row) {
                    FilterChip(
                        selected = category == c,
                        onClick = { category = c },
                        label = { Text(c.removeSuffix("类").take(7)) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        FilterChip(
            selected = category == XsCategory.UNKNOWN,
            onClick = { category = XsCategory.UNKNOWN },
            label = { Text(XsCategory.UNKNOWN) }
        )

        // ── 名称 / 学时 / 证明人 ──
        Spacer(Modifier.height(10.dp))
        GdSection("内容")
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("项目内容（活动名称，导出时作文件夹名）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = hours,
                onValueChange = { hours = it },
                label = { Text("学时") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = date,
                onValueChange = { date = it },
                label = { Text("日期") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        if (warn.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(warn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = witness,
            onValueChange = { witness = it },
            label = { Text("证明人（部门）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = done,
            onValueChange = { done = it },
            label = { Text("项目完成情况（备注列，会进 Excel）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = note,
            onValueChange = { note = it },
            label = { Text("自己的备注（不进 Excel）") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(10.dp))
        Text(
            "截图暂时要在「导出」页上传：这一页先把记录存下来，图片单独补也不会丢。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(14.dp))
        Button(
            onClick = {
                onSave(
                    XsEntry(
                        id = "e" + System.currentTimeMillis(),
                        category = category,
                        title = title.trim(),
                        hours = hoursValue,
                        done = done.trim(),
                        witness = witness.trim(),
                        note = note.trim(),
                        date = date.trim()
                    )
                )
            },
            enabled = title.isNotBlank() && hoursValue > 0.0,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (title.isBlank() || hoursValue <= 0.0) "填了名称与学时才能保存" else "保存这条记录") }
        Spacer(Modifier.height(24.dp))
    }
}

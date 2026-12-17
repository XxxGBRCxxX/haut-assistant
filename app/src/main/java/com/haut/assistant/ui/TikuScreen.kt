package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.MathText
import com.haut.assistant.campus.StudyWeb
import com.haut.assistant.campus.TikuBank
import com.haut.assistant.ui.common.GdEmpty
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdInfoCard
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 刷题宝典（2026-12-13，用户要求从「跳浏览器」改成应用内的页）。
 *
 * 题库来自站点 `tiku/` 的那几份 JSON（格式见协议文档第 9 篇），
 * 这里做四件事：**列题库 → 选题 → 作答 → 判对错并摊开解析**。
 *
 * ## 判分的边界
 * 单选 / 多选 / 判断 / 填空自动判（[TikuBank.judge]）；**简答不自动判**，
 * 直接把参考答案摊开让人自己比 —— 理由写在 [TikuBank] 的文档里。
 *
 * ## 这一版没做的
 * 错题本、收藏、背题模式、进度存档都不在内存之外留存：退出这一页就清零。
 * 站点的网页版有完整的这些；应用里先把「随手刷两道」这条路走通，再谈存档。
 */
@Composable
fun TikuScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    var banks by remember { mutableStateOf<List<TikuBank.Bank>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var bank by remember { mutableStateOf<TikuBank.Loaded?>(null) }
    var pick by remember { mutableStateOf<TikuBank.Bank?>(null) }
    var round by remember { mutableIntStateOf(0) }

    LaunchedEffect(round) {
        loading = true
        err = null
        val got = withContext(Dispatchers.IO) { StudyWeb.load(ctx, StudyWeb.MANIFEST) }
        if (got == null) {
            err = "题库清单没取到：现在连不上，也还没有旧的那一份。"
            loading = false
            return@LaunchedEffect
        }
        val list = TikuBank.banks(got.text)
        if (list.isEmpty()) err = "清单读不出题库（站点可能换了格式）。" else banks = list
        loading = false
    }

    // 选了一本之后按需取题目（一份几百 KB，进这一页时不预取）
    LaunchedEffect(pick) {
        val b = pick ?: return@LaunchedEffect
        loading = true
        err = null
        val got = withContext(Dispatchers.IO) { StudyWeb.load(ctx, StudyWeb.bankUrl(b.file)) }
        val text = got?.text
        val parsed = if (text == null) null else TikuBank.load(text)
        if (parsed == null || parsed.questions.isEmpty()) {
            err = "这本题库拉不下来：${b.name}"
        } else {
            bank = parsed
        }
        loading = false
        pick = null
    }

    val loaded = bank
    if (loaded == null) {
        GdPage(title = "刷题宝典", onBack = { vm.nav.back() }) { inner ->
            Column(Modifier.fillMaxSize().padding(inner).padding(horizontal = 14.dp)) {
                when {
                    loading -> GdLoading("正在读题库清单")
                    err != null -> GdError(err!!) { round++ }
                    else -> LazyColumn(contentPadding = PaddingValues(vertical = 10.dp)) {
                        item {
                            Text(
                                "题库来自站点 tiku/，按协议文档第 9 篇的格式；判分在本机做。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        itemsIndexed(banks, key = { _, b -> b.id }) { _, b ->
                            GdInfoCard(onClick = { if (!loading) pick = b }) {
                                Text(b.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    listOfNotNull(
                                        b.subject.takeIf { it.isNotBlank() },
                                        "${b.n} 题"
                                    ).joinToString(" · "),
                                    modifier = Modifier.padding(top = 2.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    PracticeScreen(vm, loaded) { bank = null }
}

@Composable
private fun PracticeScreen(vm: RootViewModel, bank: TikuBank.Loaded, onExit: () -> Unit) {
    val qs = bank.questions
    var index by remember { mutableIntStateOf(0) }
    var chosen by remember { mutableStateOf<Set<String>>(emptySet()) }
    var filled by remember { mutableStateOf<List<String>>(emptyList()) }
    var verdict by remember { mutableStateOf<TikuBank.Verdict?>(null) }
    var correct by remember { mutableIntStateOf(0) }
    var partial by remember { mutableIntStateOf(0) }
    var wrong by remember { mutableIntStateOf(0) }
    val wrongIds = remember { mutableStateListOf<String>() }

    if (qs.isEmpty()) {
        GdPage(title = "刷题宝典", onBack = onExit) { inner ->
            Column(Modifier.fillMaxSize().padding(inner)) {
                // 这里以前用 GdError 并给了个「重试」按钮，可那颗按钮实际是「退出」——
                // 按钮文字与动作对不上（2026-12-14，Alpha 9.78.16 改）。空状态用 GdEmpty，动作如实写。
                GdEmpty(
                    title = "这本题库里没有题目",
                    hint = "题库文件里一条题都没读到。回上一页换一本，或者检查题库格式（见题库格式说明）。",
                    action = {
                        OutlinedButton(onClick = onExit) { Text("回题库列表") }
                    }
                )
            }
        }
        return
    }

    val q = qs[index.coerceIn(0, qs.size - 1)]

    fun reset() {
        chosen = emptySet()
        filled = List(q.blanks.size) { "" }
        verdict = null
    }
    LaunchedEffect(index) { reset() }

    fun submit() {
        val v = TikuBank.judge(q, chosen, filled)
        verdict = v
        when (v) {
            TikuBank.Verdict.CORRECT -> correct++
            TikuBank.Verdict.PARTIAL -> partial++
            TikuBank.Verdict.WRONG -> {
                wrong++
                if (wrongIds.size < 200) wrongIds += q.id
            }
            else -> Unit
        }
    }

    GdPage(
        title = TikuBank.shortName(bank.name),
        onBack = onExit,
        actions = {
            TextButton(onClick = onExit) { Text("题库") }
        }
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).padding(horizontal = 14.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                "第 ${index + 1} / ${qs.size} 题 · ${TikuBank.typeLabel(q.type)}" +
                    if (q.chapter.isNotBlank()) " · ${q.chapter}" else "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
            LinearProgressIndicator(
                progress = { (index + 1f) / qs.size },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            )

            MarkdownText(MathText.pretty(q.stem), Modifier.padding(top = 14.dp))

            when (q.type) {
                "single", "multiple" -> {
                    for (o in q.options) {
                        val on = o.key in chosen
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .background(
                                    if (on) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHighest,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    if (verdict != null) return@clickable
                                    chosen = if (q.type == "single") setOf(o.key)
                                    else if (on) chosen - o.key else chosen + o.key
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                o.key,
                                modifier = Modifier.size(22.dp),
                                fontWeight = FontWeight.Bold,
                                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            MarkdownText(MathText.pretty(o.text), Modifier.weight(1f))
                        }
                    }
                }
                "judge" -> {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for ((key, label) in listOf("T" to "对", "F" to "错")) {
                            val on = key in chosen
                            Button(
                                onClick = { if (verdict == null) chosen = setOf(key) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (on) "✓ $label" else label)
                            }
                        }
                    }
                }
                "blank" -> {
                    for (i in q.blanks.indices) {
                        OutlinedTextField(
                            value = filled.getOrNull(i).orEmpty(),
                            onValueChange = { v ->
                                if (verdict == null) {
                                    val next = filled.toMutableList()
                                    while (next.size <= i) next += ""
                                    next[i] = v
                                    filled = next
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            singleLine = true,
                            label = { Text("第 ${i + 1} 空") }
                        )
                    }
                }
                else -> Unit
            }

            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (verdict == null) {
                    Button(
                        onClick = { submit() },
                        modifier = Modifier.weight(1f),
                        enabled = q.type == "short" || chosen.isNotEmpty() ||
                            (q.type == "blank" && filled.any { it.isNotBlank() })
                    ) { Text(if (q.type == "short") "看参考答案" else "提交") }
                } else {
                    TextButton(
                        onClick = {
                            if (index < qs.size - 1) index++ else onExit()
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (index < qs.size - 1) "下一题" else "刷完了，回题库") }
                }
            }

            val v = verdict
            if (v != null) {
                val tint: Color = when (v) {
                    TikuBank.Verdict.CORRECT -> MaterialTheme.colorScheme.primary
                    TikuBank.Verdict.WRONG -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.tertiary
                }
                Text(
                    TikuBank.verdictLabel(v),
                    modifier = Modifier.padding(top = 14.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = tint
                )
                val ans = TikuBank.answerText(q)
                if (ans.isNotBlank()) {
                    Text(
                        "参考答案：${MathText.pretty(ans)}",
                        modifier = Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (q.analysis.isNotBlank()) {
                    MarkdownText(MathText.pretty(q.analysis), Modifier.padding(top = 8.dp))
                }
            }

            Text(
                "对 $correct · 半对 $partial · 错 $wrong" +
                    if (wrongIds.isNotEmpty()) "（错题 ${wrongIds.size}）" else "",
                modifier = Modifier.padding(top = 16.dp, bottom = 24.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

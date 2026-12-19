package com.haut.assistant.ui.lib

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.XgxtPages
import com.haut.assistant.lib.LibReaderApi
import com.haut.assistant.net.NetResult
import com.haut.assistant.ui.RootViewModel
import com.haut.assistant.ui.Route
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdInfoCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

private val READER_TABS = listOf(
    "lib-reader-home" to "首页",
    "lib-reader-lend" to "在借",
    "lib-reader-expiring" to "即将到期",
    "lib-reader-hist" to "历史",
    "lib-reader-cert" to "证书",
    "lib-reader-violation" to "违规"
)

/**
 * 图书馆读者服务原生协议页。
 *
 * 六个入口对应六份页面，顶部可以互切。所有数据都走 [LibReaderApi]（`/meta-local/opac/users/...`），
 * 使用图书馆已有会话；会话过期时给出登录入口，不把 401 说成“没有记录”。
 */
@Composable
fun LibReaderScreen(vm: RootViewModel, initialKey: String) {
    val initial = if (READER_TABS.any { it.first == initialKey }) initialKey else "lib-reader-home"
    var tab by remember { mutableStateOf(initial) }
    var round by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<NetResult<*>?>(null) }
    var info by remember { mutableStateOf<LibReaderApi.UserInfo?>(null) }
    var rules by remember { mutableStateOf<List<LibReaderApi.CircRule>>(emptyList()) }
    var loans by remember { mutableStateOf<List<LibReaderApi.Loan>>(emptyList()) }
    var loanTotal by remember { mutableStateOf(0) }
    var debts by remember { mutableStateOf<List<LibReaderApi.Debt>>(emptyList()) }
    var debtTotal by remember { mutableStateOf(0) }
    var page by remember { mutableStateOf(1) }
    var statLoans by remember { mutableStateOf<Int?>(null) }
    var statExpiring by remember { mutableStateOf<Int?>(null) }
    var statDebts by remember { mutableStateOf<Int?>(null) }

    val title = READER_TABS.firstOrNull { it.first == tab }?.second ?: "读者服务"

    LaunchedEffect(tab, round) {
        loading = true
        error = null
        val api = vm.lib.reader
        val r: TabLoad = withContext(Dispatchers.IO) {
            when (tab) {
                "lib-reader-home" -> coroutineScope {
                    val a = async { api.info() }
                    val b = async { api.loans(1, 1) }
                    val c = async { api.expiring(1, 1) }
                    val d = async { api.violations(1, 1) }
                    val ir = a.await(); val lr = b.await(); val er = c.await(); val dr = d.await()
                    when {
                        ir !is NetResult.Ok -> TabLoad.Fail(ir)
                        lr !is NetResult.Ok -> TabLoad.Fail(lr)
                        er !is NetResult.Ok -> TabLoad.Fail(er)
                        dr !is NetResult.Ok -> TabLoad.Fail(dr)
                        else -> TabLoad.Home(ir.data, lr.data.total, er.data.total, dr.data.total)
                    }
                }
                "lib-reader-cert" -> coroutineScope {
                    val a = async { api.info() }
                    val b = async { api.circRules() }
                    val ir = a.await(); val cr = b.await()
                    when {
                        ir !is NetResult.Ok -> TabLoad.Fail(ir)
                        cr !is NetResult.Ok -> TabLoad.Fail(cr)
                        else -> TabLoad.Cert(ir.data, cr.data)
                    }
                }
                "lib-reader-lend" -> when (val v = api.loans(page, 50)) {
                    is NetResult.Ok -> TabLoad.Loans(v.data.items, v.data.total)
                    is NetResult.NeedLogin -> TabLoad.Fail(v)
                    is NetResult.Rejected -> TabLoad.Fail(v)
                    is NetResult.Failed -> TabLoad.Fail(v)
                }
                "lib-reader-expiring" -> when (val v = api.expiring(page, 50)) {
                    is NetResult.Ok -> TabLoad.Loans(v.data.items, v.data.total)
                    is NetResult.NeedLogin -> TabLoad.Fail(v)
                    is NetResult.Rejected -> TabLoad.Fail(v)
                    is NetResult.Failed -> TabLoad.Fail(v)
                }
                "lib-reader-hist" -> when (val v = api.history(page, 50)) {
                    is NetResult.Ok -> TabLoad.Loans(v.data.items, v.data.total)
                    is NetResult.NeedLogin -> TabLoad.Fail(v)
                    is NetResult.Rejected -> TabLoad.Fail(v)
                    is NetResult.Failed -> TabLoad.Fail(v)
                }
                "lib-reader-violation" -> when (val v = api.violations(page, 50)) {
                    is NetResult.Ok -> TabLoad.Debts(v.data.items, v.data.total)
                    is NetResult.NeedLogin -> TabLoad.Fail(v)
                    is NetResult.Rejected -> TabLoad.Fail(v)
                    is NetResult.Failed -> TabLoad.Fail(v)
                }
                else -> TabLoad.Fail(NetResult.Rejected(-1, "没有这个读者服务页"))
            }
        }
        when (r) {
            is TabLoad.Home -> {
                info = r.info; statLoans = r.loans; statExpiring = r.expiring; statDebts = r.debts
            }
            is TabLoad.Cert -> { info = r.info; rules = r.rules }
            is TabLoad.Loans -> { loans = r.items; loanTotal = r.total; debts = emptyList() }
            is TabLoad.Debts -> { debts = r.items; debtTotal = r.total; loans = emptyList() }
            is TabLoad.Fail -> error = r.raw
        }
        loading = false
    }

    GdBackPage(
        nav = vm.nav,
        title = "读者服务 · $title",
        actions = {
            TextButton(onClick = { if (tab == "lib-reader-home" || tab == "lib-reader-cert") round++ else { page = 1; round++ } }) {
                Text("刷新")
            }
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item {
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth()
                        .horizontalScroll(androidx.compose.foundation.rememberScrollState())
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    READER_TABS.forEach { (key, label) ->
                        FilterChip(
                            selected = tab == key,
                            onClick = { if (tab != key) { tab = key; page = 1; round++ } },
                            label = { Text(label) }
                        )
                    }
                }
            }
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            val err = error
            if (err != null) {
                item {
                    GdInfoCard {
                        Text("读取失败", style = MaterialTheme.typography.titleMedium)
                        Text(err.message("读者服务读取失败"), style = MaterialTheme.typography.bodySmall)
                        if (err is NetResult.NeedLogin) {
                            Button(onClick = { vm.nav.push(Route.UnifiedLogin) }) { Text("去登录图书馆") }
                        }
                    }
                }
            }
            if (!loading && err == null) {
                when (tab) {
                    "lib-reader-home" -> {
                        item { HomeCard(info, statLoans, statExpiring, statDebts) }
                        item {
                            Text(
                                "在借、即将到期、违规数据均来自图书馆读者中心接口；只读查看。",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    }
                    "lib-reader-cert" -> {
                        item { InfoCard(info) }
                        item {
                            val r = rules
                            if (r.isNotEmpty()) GdInfoCard {
                                Text("适用借阅规则", style = MaterialTheme.typography.titleMedium)
                                r.forEach { rule ->
                                    val line = buildString {
                                        if (rule.name.isNotBlank()) append(rule.name)
                                        if (rule.lendDay.isNotBlank()) append(" · 借期 ").append(rule.lendDay).append(" 天")
                                        if (rule.limitLendCount.isNotBlank()) append(" · 上限 ").append(rule.limitLendCount).append(" 册")
                                    }
                                    if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    "lib-reader-violation" -> {
                        if (debts.isEmpty()) item { EmptyCard("没有查到违约记录") }
                        items(debts) { d -> DebtCard(d) }
                        if (page * 50 < debtTotal) item { MoreButton { page += 1; round++ } }
                    }
                    "lib-reader-lend", "lib-reader-expiring", "lib-reader-hist" -> {
                        if (loans.isEmpty()) item { EmptyCard("没有查到记录") }
                        items(loans) { l -> LoanCard(l, tab == "lib-reader-hist") }
                        if (page * 50 < loanTotal) item { MoreButton { page += 1; round++ } }
                    }
                }
            }
        }
    }
}

private sealed class TabLoad {
    data class Home(
        val info: LibReaderApi.UserInfo,
        val loans: Int,
        val expiring: Int,
        val debts: Int
    ) : TabLoad()
    data class Cert(val info: LibReaderApi.UserInfo, val rules: List<LibReaderApi.CircRule>) : TabLoad()
    data class Loans(val items: List<LibReaderApi.Loan>, val total: Int) : TabLoad()
    data class Debts(val items: List<LibReaderApi.Debt>, val total: Int) : TabLoad()
    data class Fail(val raw: NetResult<*>) : TabLoad()
}

@Composable
private fun HomeCard(info: LibReaderApi.UserInfo?, loans: Int?, expiring: Int?, debts: Int?) {
    GdInfoCard {
        Text(info?.fields?.firstOrNull { it.first == "姓名" }?.second ?: "读者", style = MaterialTheme.typography.titleMedium)
        Text("当前在借：${loans ?: "—"} 册", style = MaterialTheme.typography.bodyMedium)
        Text("即将到期：${expiring ?: "—"} 册", style = MaterialTheme.typography.bodyMedium)
        Text("违约记录：${debts ?: "—"} 条", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun InfoCard(info: LibReaderApi.UserInfo?) {
    GdInfoCard {
        Text("读者证书信息", style = MaterialTheme.typography.titleMedium)
        val f = info?.fields.orEmpty()
        if (f.isEmpty()) Text("没有可显示的读者信息", style = MaterialTheme.typography.bodySmall)
        f.forEach { (k, v) ->
            Text("$k：$v", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun LoanCard(l: LibReaderApi.Loan, history: Boolean) {
    GdInfoCard {
        Text(l.title.ifBlank { "（未命名书目）" }, style = MaterialTheme.typography.titleMedium)
        if (l.author.isNotBlank()) Text(l.author, style = MaterialTheme.typography.bodySmall)
        val line = buildString {
            if (l.loanDate.isNotBlank()) append("借出 ").append(l.loanDate)
            if (l.dueDate.isNotBlank()) append(" · 应还 ").append(l.dueDate)
            if (history && l.returnDate.isNotBlank()) append(" · 归还 ").append(l.returnDate)
        }
        if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.bodySmall)
        if (l.barCode.isNotBlank() || l.callNo.isNotBlank()) {
            Text(
                listOfNotNull(
                    l.barCode.takeIf { it.isNotBlank() }?.let { "条码 $it" },
                    l.callNo.takeIf { it.isNotBlank() }?.let { "索书号 $it" }
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (!history && l.renewTimes.isNotBlank()) {
            Text("已续借 ${l.renewTimes} 次" + if (l.canRenewTimes.isNotBlank()) " · 可续借 ${l.canRenewTimes} 次" else "", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DebtCard(d: LibReaderApi.Debt) {
    GdInfoCard {
        Text(d.title.ifBlank { "违约 / 罚款记录" }, style = MaterialTheme.typography.titleMedium)
        if (d.author.isNotBlank()) Text(d.author, style = MaterialTheme.typography.bodySmall)
        val line = buildString {
            if (d.fineStatus.isNotBlank()) append("罚款状态 ").append(d.fineStatus)
            if (d.voltStatus.isNotBlank()) append(" · 违约状态 ").append(d.voltStatus)
            if (d.amount.isNotBlank()) append(" · 金额 ").append(d.amount)
            if (d.paidAmount.isNotBlank()) append(" · 已缴 ").append(d.paidAmount)
        }
        if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.bodySmall)
        if (d.date.isNotBlank() || d.location.isNotBlank()) {
            Text(listOf(d.date, d.location).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        }
        if (d.note.isNotBlank()) Text(d.note, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun EmptyCard(text: String) {
    GdInfoCard { Text(text, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun MoreButton(onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text("加载更多") }
}

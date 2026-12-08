package com.haut.assistant.ui.lib

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.lib.LibText
import com.haut.assistant.lib.OpacApi
import com.haut.assistant.lib.OpacJson
import com.haut.assistant.lib.OpacQuery
import com.haut.assistant.ui.RootViewModel
import com.haut.assistant.ui.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 图书检索：搜索 + 高级检索 + 筛选。
 *
 * ## 三条线的关系
 * 1. **搜索**：一个关键词，走「关键词」字段（`all`）；
 * 2. **高级检索**：多行「字段 + 操作符 + 词」，行与行之间「并且 / 或者」；
 * 3. **筛选**：结果回来之后，图书馆会给一组 `facetList`（馆藏类型、馆藏地、文献类型、
 *    语种、出版年…），点一下就收窄 —— 筛选值必须是 facet 项的 `code`，不是名字。
 *
 * 三条线最终都拼成同一个请求体（[OpacQuery.body]），所以点任何一处都会重新发一次请求。
 */
@Composable
fun LibSearchPane(vm: RootViewModel) {
    // 「在浏览器里打开图书馆」那颗退路按钮要用它（见下面 LibAsync 的 onBrowse）
    val ctx = LocalContext.current
    var keyword by remember { mutableStateOf("") }
    var advanced by remember { mutableStateOf(false) }
    var terms by remember { mutableStateOf(listOf(OpacQuery.Term("titles", "", "*"))) }
    var logic by remember { mutableStateOf(0) }
    var sortField by remember { mutableStateOf("relevance") }
    var page by remember { mutableStateOf(1) }
    var selected by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    // 点过「搜索」之后才发请求（否则一边打字一边打接口）
    var fired by remember { mutableStateOf(false) }

    /** 当前该发出去的请求体；没点过搜索就是空串（界面显示引导语） */
    fun bodyOf(): String {
        if (!fired) return ""
        val list = if (advanced) {
            terms.mapIndexed { i, t -> if (i == 0) t.copy(logic = 0) else t.copy(logic = logic) }
        } else {
            listOf(OpacQuery.Term("all", keyword))
        }
        if (list.none { !it.isBlank }) return ""
        return OpacQuery.body(list, OpacQuery.filtersOf(selected), page, OpacQuery.DEFAULT_PAGE_SIZE, sortField)
    }

    val body = bodyOf()

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it; page = 1 },
                modifier = Modifier.weight(1f),
                singleLine = true,
                enabled = !advanced,
                label = { Text(if (advanced) "高级检索里填词" else "书名 / 作者 / ISBN") }
            )
            Button(onClick = { page = 1; fired = true }, enabled = !advanced && keyword.isNotBlank()) { Text("搜索") }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton(onClick = { advanced = !advanced; fired = false }) {
                Text(if (advanced) "收起高级检索" else "高级检索")
            }
            Text("排序", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                OpacQuery.SORTS.forEach { s ->
                    FilterChip(
                        selected = sortField == s.key,
                        onClick = { sortField = s.key; page = 1 },
                        label = { Text(s.label) },
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
            }
        }

        if (advanced) {
            AdvancedBlock(
                terms = terms,
                logic = logic,
                onTerms = { terms = it; page = 1 },
                onLogic = { logic = it; page = 1 }
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
                Button(
                    onClick = { page = 1; fired = true },
                    enabled = terms.any { !it.isBlank }
                ) { Text("按这些条件检索") }
            }
        }

        if (body.isBlank()) {
            LibHint("输入关键词点「搜索」；要按题名、责任者、主题等精确找，就展开「高级检索」。\n\n" + loginLine(vm))
        } else {
            // onLogin 只在「失败要重新登录」那一支画；onBrowse 是任意失败态都画的那条退路
            // （在系统浏览器里打开同一个站，见 LibAsync 的 KDoc）
            LibAsync(key = body, note = "正在检索图书馆书目", load = {
                withContext(Dispatchers.IO) { vm.lib.opac.search(body) }
            }, onLogin = { vm.nav.push(Route.UnifiedLogin) }, onBrowse = { libOpen(ctx, OpacApi.HOME_URL) }) { result ->
                val covers = rememberCovers(vm, result.books)
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            LibText.totalLine(result),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    FacetBlock(
                        facets = result.facets,
                        selected = selected,
                        onToggle = { code, value ->
                            val cur = selected[code].orEmpty()
                            val next = if (cur.contains(value)) cur - value else cur + value
                            selected = selected + (code to next)
                            page = 1
                        },
                        onClear = { selected = emptyMap(); page = 1 }
                    )
                    if (result.books.isEmpty()) {
                        LibHint("这一组条件下没有结果。把筛选去掉几个，或者换个词")
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            items(result.books, key = { it.bibId + it.title }) { b ->
                                LibBookRow(b, onOpen = { vm.nav.push(Route.LibDetail(b.bibId, b.title)) }, cover = covers[b.bibId].orEmpty())
                            }
                            item {
                                PagerRow(
                                    page = page,
                                    total = result.total,
                                    onPage = { page = it }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 高级检索：一行一个条件，行与行之间「并且 / 或者」 */
@Composable
private fun AdvancedBlock(
    terms: List<OpacQuery.Term>,
    logic: Int,
    onTerms: (List<OpacQuery.Term>) -> Unit,
    onLogic: (Int) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        terms.forEachIndexed { i, t ->
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OpacQuery.FIELDS.forEach { f ->
                        FilterChip(
                            selected = t.field == f.key,
                            onClick = { onTerms(terms.toMutableList().also { it[i] = t.copy(field = f.key) }) },
                            label = { Text(f.label) },
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = t.value,
                        onValueChange = { v ->
                            onTerms(terms.toMutableList().also { it[i] = t.copy(value = v) })
                        },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text(OpacQuery.fieldLabel(t.field)) }
                    )
                    if (terms.size > 1) {
                        TextButton(onClick = { onTerms(terms.filterIndexed { j, _ -> j != i }) }) { Text("删") }
                    }
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OpacQuery.OPERATORS.forEach { o ->
                        FilterChip(
                            selected = t.operator == o.key,
                            onClick = { onTerms(terms.toMutableList().also { it[i] = t.copy(operator = o.key) }) },
                            label = { Text(o.label) },
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onTerms(terms + OpacQuery.Term("titles", "", "*")) }) { Text("加一行") }
            if (terms.size > 1) {
                Text("行之间：", style = MaterialTheme.typography.bodySmall)
                OpacQuery.LOGICS.forEach { (k, label) ->
                    FilterChip(
                        selected = logic == k,
                        onClick = { onLogic(k) },
                        label = { Text(label) },
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }
        }
    }
}

/** 筛选：图书馆给的 facetList 直接当筛选项（值要用 code，不是名字） */
@Composable
private fun FacetBlock(
    facets: List<OpacJson.Facet>,
    selected: Map<String, List<String>>,
    onToggle: (String, String) -> Unit,
    onClear: () -> Unit
) {
    // 只挑对找书有用的几组，按这个顺序；每组最多画 8 个，多了横向滑
    val order = listOf("holdingTypes", "locations", "libs", "docType", "language", "pubYearFacet", "subjects")
    val shown = order.mapNotNull { code -> facets.firstOrNull { it.code == code } }.filter { it.items.isNotEmpty() }
    if (shown.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val picked = selected.count { it.value.isNotEmpty() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { open = !open }) {
                Text(if (open) "收起筛选" else "筛选" + if (picked > 0) "（已选 $picked 组）" else "")
            }
            if (picked > 0) LibLink("清空筛选") { onClear() }
        }
        if (open) {
            shown.forEach { f ->
                Text(f.name, style = MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    f.items.take(8).forEach { item ->
                        FilterChip(
                            selected = selected[f.code].orEmpty().contains(item.code),
                            onClick = { onToggle(f.code, item.code) },
                            label = { Text("${item.name}（${item.count}）") },
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 下一页 / 上一页。图书馆按页给，翻页就是重新发一次同样的请求、只改 page */
@Composable
private fun PagerRow(page: Int, total: Int, onPage: (Int) -> Unit) {
    val pages = if (total <= 0) 1 else (total + OpacQuery.DEFAULT_PAGE_SIZE - 1) / OpacQuery.DEFAULT_PAGE_SIZE
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = { onPage(page - 1) }, enabled = page > 1) { Text("上一页") }
        Text("第 $page / $pages 页", style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { onPage(page + 1) }, enabled = page < pages) { Text("下一页") }
    }
}

/** 检索结果里的一行（比智能图书馆那行多给出版项与馆藏数，因为这是「挑书」的场景） */
@Composable
fun LibBookRow(book: OpacJson.Book, onOpen: () -> Unit, cover: String = "") {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LibCover(book, Modifier.size(width = 52.dp, height = 72.dp), url = cover)
        Column(Modifier.weight(1f)) {
            Text(
                book.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOf(book.author, book.publisher, book.year).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                book.callnoText.ifBlank { "没有索书号" },
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                book.locationText.ifBlank { "馆藏位置还没拉到" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "馆藏 ${book.itemCount} 册，借过 ${book.circCount} 次",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = onOpen) { Text("简介 · 馆藏 · 趋势 · 二维码") }
        }
    }
}

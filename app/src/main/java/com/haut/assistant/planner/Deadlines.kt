package com.haut.assistant.planner

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * 跨平台 DDL 的纯逻辑模型：编码、排序、到期判断与手动时间解析。
 * 平台没有给截止时间时 dueAt 保持 null，界面照实写「平台未给截止时间」，不拿 0 充当时间。
 */
object Deadlines {

    data class Item(
        val id: String,
        val title: String,
        val source: String,
        val dueAt: Long? = null,
        val done: Boolean = false,
        val detail: String = "",
        val target: String = ""
    )

    private fun enc(s: String): String = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")
    private fun dec(s: String): String {
        val b = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    't' -> b.append('\t')
                    'n' -> b.append('\n')
                    'r' -> b.append('\r')
                    '\\' -> b.append('\\')
                    else -> { b.append(c); b.append(s[i + 1]) }
                }
                i += 2
            } else { b.append(c); i++ }
        }
        return b.toString()
    }

    fun encode(list: List<Item>): String = list.joinToString("\n") { x ->
        listOf(enc(x.id), enc(x.title), enc(x.source), (x.dueAt ?: -1L).toString(),
            if (x.done) "1" else "0", enc(x.detail), enc(x.target)).joinToString("\t")
    }

    /** 坏行直接跳过，不因为一行写坏把整份 DDL 清空。 */
    fun decode(text: String): List<Item> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<Item>()
        for (line in text.lineSequence()) {
            if (line.isBlank()) continue
            val p = line.split('\t')
            if (p.size < 7) continue
            val due = p[3].toLongOrNull() ?: continue
            val id = dec(p[0])
            if (id.isBlank()) continue
            out.add(Item(id, dec(p[1]), dec(p[2]), due.takeIf { it >= 0L }, p[4] == "1", dec(p[5]), dec(p[6])))
        }
        return out.distinctBy { it.id }
    }

    /** 同一 id 以新的为准；新的排前面，结果稳定去重。 */
    fun merge(old: List<Item>, incoming: List<Item>): List<Item> {
        val byId = LinkedHashMap<String, Item>()
        for (x in incoming) byId[x.id] = x
        for (x in old) if (!byId.containsKey(x.id)) byId[x.id] = x
        return sort(byId.values.toList())
    }

    /** 未完成在前；有时间的按时间升序，没时间的排在后面；已完成最后。 */
    fun sort(list: List<Item>): List<Item> = list.sortedWith(
        compareBy<Item> { it.done }
            .thenBy { it.dueAt == null }
            .thenBy { it.dueAt ?: Long.MAX_VALUE }
            .thenBy { it.title }
    )

    fun toggle(list: List<Item>, id: String): List<Item> =
        sort(list.map { if (it.id == id) it.copy(done = !it.done) else it })

    fun remove(list: List<Item>, id: String): List<Item> = list.filterNot { it.id == id }

    fun parseDueOrNull(text: String): Long? {
        val s = text.trim().replace('：', ':')
        if (s.isEmpty()) return null
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone).toLocalDate()
        // 支持 yyyy-MM-dd HH:mm / yyyy/M/d H:mm / yyyy.M.d H:mm
        val full = listOf("yyyy-M-d H:mm", "yyyy/M/d H:mm", "yyyy.M.d H:mm")
        for (pat in full) {
            try { return LocalDateTime.parse(s, DateTimeFormatter.ofPattern(pat)).atZone(zone).toInstant().toEpochMilli() } catch (_: Exception) {}
        }
        // 支持 M月d日 HH:mm / M-d HH:mm / M/d HH:mm（不带年，默认今年，早于今天则明年）
        val md = Regex("""^(\d{1,2})\s*[月./-]\s*(\d{1,2})\s*日?\s+(\d{1,2})[:：](\d{1,2})$""").find(s) ?: return null
        val m = md.groupValues[1].toIntOrNull() ?: return null
        val d = md.groupValues[2].toIntOrNull() ?: return null
        val h = md.groupValues[3].toIntOrNull() ?: return null
        val mi = md.groupValues[4].toIntOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31 || h !in 0..23 || mi !in 0..59) return null
        return try {
            var date = LocalDate.of(today.year, m, d)
            if (date.isBefore(today)) date = LocalDate.of(today.year + 1, m, d)
            LocalDateTime.of(date, LocalTime.of(h, mi)).atZone(zone).toInstant().toEpochMilli()
        } catch (_: Exception) { null }
    }

    fun dueText(item: Item, now: Long = System.currentTimeMillis()): String {
        val due = item.dueAt ?: return if (item.done) "已完成" else "平台未给截止时间"
        val zone = ZoneId.systemDefault()
        val d = Instant.ofEpochMilli(due).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val day = d.toLocalDate()
        val hm = d.format(DateTimeFormatter.ofPattern("HH:mm"))
        val prefix = when {
            item.done -> "已完成 · "
            day == today -> "今天 $hm"
            day == today.plusDays(1) -> "明天 $hm"
            day == today.minusDays(1) -> "昨天 $hm"
            day.year == today.year -> d.format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
            else -> d.format(DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm"))
        }
        if (item.done) return prefix
        return if (due < now) "已逾期 · $prefix" else prefix
    }

    fun todayText(now: Long = System.currentTimeMillis()): String =
        Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("M月d日 EEEE"))
}

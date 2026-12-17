package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.lib.LibDue
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection

/**
 * **还书提醒**（2026-11-30）。
 *
 * 手动登记书名与到期日，页面顶部直接给「该还了」的清单。
 * 自动拉「我的借阅」要单独 CAS 会话，这一版没接通（见 [LibDue] 的说明）。
 */
@Composable
fun LibDueScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    var loans by remember { mutableStateOf(LibDue.decode(Prefs.libLoans(ctx))) }
    var title by remember { mutableStateOf("") }
    var due by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var remindDays by remember { mutableStateOf(1) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                loans = LibDue.decode(Prefs.libLoans(ctx))
                remindDays = Prefs.libRemindDays(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    fun save(next: List<LibDue.Loan>) {
        loans = next
        Prefs.setLibLoans(ctx, LibDue.encode(next))
    }

    GdBackPage(nav = vm.nav, title = "还书提醒") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Text("到期前 $remindDays 天在消息中心提醒；可在这里改提醒提前量，不用回设置页。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Button(onClick = { if (remindDays > 1) { remindDays -= 1; Prefs.setLibRemindDays(ctx, remindDays) } }) { Text("−") }
                Text(" 提前 $remindDays 天 ", modifier = Modifier.padding(horizontal = 8.dp))
                Button(onClick = { if (remindDays < 7) { remindDays += 1; Prefs.setLibRemindDays(ctx, remindDays) } }) { Text("+") }
            }
            val warn = LibDue.reminderText(loans, days = remindDays)
            if (warn.isNotBlank()) {
                Text(warn, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error)
            } else {
                Text("没有近期到期的书。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Spacer(Modifier.height(10.dp))
            GdSection("登记一本")
            OutlinedTextField(
                value = title, onValueChange = { title = it.take(40) },
                label = { Text("书名") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = due, onValueChange = { due = it.take(12) },
                label = { Text("到期日（2026-12-03 或 12月3日）") },
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Button(onClick = {
                if (title.isBlank()) { note = "书名要填"; return@Button }
                if (LibDue.parseDate(due) == null) { note = "到期日认不出来，照 2026-12-03 写"; return@Button }
                save(LibDue.add(loans, LibDue.Loan(title.trim(), due.trim())))
                note = "已登记：" + title.trim()
                title = ""; due = ""
            }) { Text("登记") }
            if (note.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(note, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(10.dp))
            GdSection("借着的（" + loans.size + "）")
            if (loans.isEmpty()) {
                Text("还没登记。借书时顺手记一条，到期前两天这里会提醒。",
                    style = MaterialTheme.typography.bodySmall)
            }
            for (l in loans.sortedBy { it.daysLeft() ?: 9999 }) {
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(l.line(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { save(loans.filterNot { it.title == l.title && it.due == l.due }) }) {
                        Text("还了")
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "提醒阈值是到期前两天（含已过期）。这一页只做登记与显示，通知提醒稍后接。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

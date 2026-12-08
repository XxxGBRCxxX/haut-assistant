package com.haut.assistant.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.CampusPhone
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection

/**
 * **校园常用电话**（2026-11-30 用户要求「常用电话一键拨」）。
 *
 * ## 只有全国号是内置的
 * 校内号码我一律不内置：编一串打不通的号比没有更糟（半夜要找校医院时会害人）。
 * 所以校内那几项第一次用是空槽，点一下填一次，之后就是这页的一键拨。
 *
 * ## 拨号行为
 * 只用 `ACTION_DIAL`（把号填进拨号盘），**不做直接拨出**：
 * 直接拨`CALL_PHONE` 要运行时权限，而且误触就真打出去了。
 */
@Composable
fun CampusPhoneScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    var saved by remember { mutableStateOf(CampusPhone.decode(Prefs.phoneBook(ctx))) }
    var editing by remember { mutableStateOf<CampusPhone.Item?>(null) }
    var draft by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    fun dial(number: String) {
        if (number.isBlank()) return
        val ok = runCatching {
            ctx.startActivity(
                Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }.isSuccess
        notice = if (ok) "已把 " + number + " 填进拨号盘，按拨出即可。"
        else "这台手机没有拨号应用，号码是 " + number
    }

    GdBackPage(nav = vm.nav, title = "常用电话") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Text(CampusPhone.NOTE, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (notice.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(notice, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }

            for (group in CampusPhone.GROUPS) {
                Spacer(Modifier.height(12.dp))
                GdSection(group.title)
                for (item in group.items) {
                    val number = CampusPhone.numberFor(item.key, saved)
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (number.isBlank()) MaterialTheme.colorScheme.surfaceVariant
                            else MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (number.isBlank()) {
                                        editing = item
                                        draft = saved[item.key].orEmpty()
                                    } else {
                                        dial(number)
                                    }
                                }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.bodyMedium)
                                Text(item.whenTo, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                if (number.isBlank()) "未填写 · 点一下填" else number,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (number.isBlank()) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "填过的号码存在本机；改的话再点一下那一行就行。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    val target = editing
    if (target != null) {
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("填 " + target.name + " 的号码") },
            text = {
                Column {
                    Text(target.whenTo, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(24) },
                        label = { Text("号码（照学校官网公告填）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (draft.isNotBlank() && !CampusPhone.looksValid(draft)) {
                        Spacer(Modifier.height(4.dp))
                        Text("这看着不像一个能拨的号码（要 3~20 位数字）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val next = LinkedHashMap(saved)
                        if (CampusPhone.looksValid(draft)) next[target.key] = draft.trim()
                        else next.remove(target.key)
                        saved = next
                        Prefs.setPhoneBook(ctx, CampusPhone.encode(next))
                        notice = if (CampusPhone.looksValid(draft)) "已保存。" else "已清空这一项。"
                        editing = null
                    }
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } }
        )
    }
}

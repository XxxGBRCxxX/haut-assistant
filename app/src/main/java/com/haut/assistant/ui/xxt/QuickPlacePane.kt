package com.haut.assistant.ui.xxt

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import com.haut.assistant.util.Locate
import com.haut.assistant.xxt.QuickPlace
import com.haut.assistant.xxt.QuickPlaces
import java.io.File

/**
 * 快捷定位点面板（2026-11-08 用户要求）。
 *
 * 四件事：
 * 1. **点一下填入**：把存好的坐标塞进签到页那三个参数；
 * 2. **记录当前位置**：读一次本机 GPS（`Locate.lastKnown`），存成一个新点（名字默认「当前位置」）；
 * 3. **改 / 删**：长按列表项弹出改名字、改坐标、写备注、删除；
 * 4. **备注**：给「这个点是干什么的」留一句话（不进签到请求）。
 *
 * ## 为什么要「手输 + 快捷点」两套
 * 定位签到只认请求里的经纬度，跟手机真实位置无关 —— 所以**手输永远要留着**（老师临时换教室、
 * 手机没定位成功都要靠它）。快捷点只是把常去的地方省了打字。
 *
 * ## 拿不到定位时
 * `Locate.lastKnown` 回 null 就直接说「拿不到当前位置（没开定位或没给权限）」，**不拿默认校区糊上去** ——
 * 那样会存下一个假的「当前位置」，下次一点就签到到错误的地方。
 */
@Composable
fun QuickPlaceBox(
    accountId: Long,
    onPick: (lat: String, lng: String, label: String) -> Unit
) {
    val ctx = LocalContext.current
    var list by remember(accountId) { mutableStateOf(QuickPlaces.parse(read(ctx, accountId))) }
    var editing by remember { mutableStateOf<QuickPlace?>(null) }
    var creating by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }

    fun save(next: List<QuickPlace>) {
        list = next
        write(ctx, accountId, next)
    }

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("快捷点", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                val pos = Locate.lastKnown(ctx)
                if (pos == null) {
                    notice = if (Locate.hasPermission(ctx))
                        "拿不到当前位置：定位没打开，或者刚开机还没定上位。可以手动填坐标。"
                    else "没有定位权限。要去设置里给「位置」权限，或者直接手动填坐标。"
                } else {
                    creating = true
                    editing = QuickPlaces.fromLocation(
                        id = "p" + System.currentTimeMillis(),
                        label = "当前位置",
                        lat = pos.first,
                        lng = pos.second
                    )
                }
            }) { Text("记录当前位置") }
        }
        if (notice.isNotBlank()) {
            Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(4.dp))
        }
        if (list.isEmpty()) {
            Text(
                "还没有快捷点。点「记录当前位置」把现在站的地方存下来，或者手动加一个。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            for (p in list) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(p.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                p.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { onPick(p.lat, p.lng, p.label) }) { Text("填入") }
                        TextButton(onClick = { editing = p }) { Text("改") }
                    }
                }
            }
        }
    }

    // 新增 / 编辑对话框
    val edit = editing
    if (edit != null) {
        var label by remember(edit.id) { mutableStateOf(edit.label) }
        var lat by remember(edit.id) { mutableStateOf(edit.lat) }
        var lng by remember(edit.id) { mutableStateOf(edit.lng) }
        var note by remember(edit.id) { mutableStateOf(edit.note) }
        val problem = QuickPlaces.problem(lat, lng)
        AlertDialog(
            onDismissRequest = { editing = null; creating = false },
            title = { Text(if (creating) "保存这个位置" else "改「" + edit.label + "」") },
            text = {
                Column {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("名字（如 莲4号教学楼303）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = lat,
                            onValueChange = { lat = it },
                            label = { Text("纬度") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = lng,
                            onValueChange = { lng = it },
                            label = { Text("经度") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (problem.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(problem, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（只在列表里显示，不发给服务端）") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = problem.isBlank() && label.isNotBlank(),
                    onClick = {
                        val finalLabel = if (creating) QuickPlaces.uniqueLabel(list, label)
                        else QuickPlaces.uniqueLabel(list.filter { it.id != edit.id }, label)
                        save(
                            QuickPlaces.upsert(
                                list,
                                edit.copy(label = finalLabel, lat = lat.trim(), lng = lng.trim(), note = note.trim())
                            )
                        )
                        notice = ""
                        editing = null
                        creating = false
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                Row {
                    if (!creating) {
                        TextButton(onClick = {
                            save(QuickPlaces.remove(list, edit.id))
                            editing = null
                        }) { Text("删除") }
                    }
                    TextButton(onClick = { editing = null; creating = false }) { Text("取消") }
                }
            }
        )
    }
}

private fun fileOf(ctx: Context, accountId: Long): File =
    File(ctx.filesDir, QuickPlaces.fileNameOf(accountId))

private fun read(ctx: Context, accountId: Long): String =
    runCatching { fileOf(ctx, accountId).readText(Charsets.UTF_8) }.getOrDefault("")

private fun write(ctx: Context, accountId: Long, list: List<QuickPlace>) {
    runCatching {
        val f = fileOf(ctx, accountId)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(QuickPlaces.encode(list), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(QuickPlaces.encode(list), Charsets.UTF_8)
            tmp.delete()
        }
    }
}

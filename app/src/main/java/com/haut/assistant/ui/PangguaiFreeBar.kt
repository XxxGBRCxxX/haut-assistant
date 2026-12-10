package com.haut.assistant.ui

import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.pangguai.FreeWatch
import com.haut.assistant.pangguai.PangguaiFreeService

/**
 * 胖乖「空出来提醒我」那一小条（2026-12-08）。
 *
 * ## 为什么摆在这一页最上面
 *
 * 它盯的是「某台具体的机器」，而用户走到这一页时手机里正好有那个设备编号
 * （刚从店铺列表点进来看过）。放在页顶、跟着页面滚走，比藏进设置页更容易被找到。
 *
 * ## 文案上的一条红线
 *
 * 不许出现「预约」「排队」「保留」。胖乖没有这个能力，我们能做的只是**盯状态**；
 * 写成「已预约」会让用户以为机器被留住了，白跑一趟。
 */
@Composable
fun PangguaiFreeBar(machineIdFromPage: String, nameFromPage: String, hasToken: Boolean) {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(FreeWatch.isOn(ctx)) }
    var id by remember { mutableStateOf(FreeWatch.machineId(ctx).ifBlank { machineIdFromPage }) }
    var name by remember { mutableStateOf(FreeWatch.machineName(ctx).ifBlank { nameFromPage }) }

    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("空出来提醒我", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (on) "正在盯「${name.ifBlank { id }}」，空出来提醒一次"
                        else "盯着这台设备，它一空出来就提醒你一次",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                GdSwitch(
                    checked = on,
                    onCheckedChange = { want ->
                        if (want) {
                            if (!hasToken) return@GdSwitch
                            if (id.isBlank()) return@GdSwitch
                            FreeWatch.start(ctx, id, name)
                            PangguaiFreeService.start(ctx)
                            on = true
                        } else {
                            FreeWatch.stop(ctx)
                            PangguaiFreeService.stop(ctx)
                            on = false
                        }
                    }
                )
            }
            if (!on) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = id,
                        onValueChange = { id = it.trim() },
                        label = { Text("设备编号") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.trim() },
                        label = { Text("叫它什么") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    when {
                        !hasToken -> "要先登录才能盯着设备（胖乖只认登录态）。"
                        id.isBlank() -> "填设备编号：扫机器上的码，或从「店铺」里点进来看。"
                        else -> FreeWatch.watchHint(name.ifBlank { id })
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            } else {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = {
                    FreeWatch.stop(ctx)
                    PangguaiFreeService.stop(ctx)
                    on = false
                }) { Text("不盯了") }
                Spacer(Modifier.width(6.dp))
            }
        }
    }
}

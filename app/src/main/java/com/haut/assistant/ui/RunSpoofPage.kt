package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.run.SdProfile

/**
 * 伪造页：把闪动 App 的「身份」八项改成任意值。
 *
 * 改的是 [SdProfile]，落到偏好里；下一次请求就带着新值。
 * 默认值是真机抓包那套（三星 SM-A5460 / Android 13 / 8.8.1 版本号 / xiaomi 渠道），
 * 所以什么都不改时与以前完全一致。
 *
 * 这些字段影响什么：
 *  · modelName / brand / systemVersion / platform → 请求体公共字段 + UA
 *  · appVersion / buildVersion → UA + 公共字段（服务端会拿它判「版本太旧」）
 *  · channel / appCode → 公共字段（渠道统计、包代号校验）
 *
 * 改完**不用重启**：下一个请求就生效（SdApi 每次请求都重新读偏好）。
 */
@Composable
fun RunSpoofPage(
    modifier: Modifier = Modifier,
    onNotice: (String) -> Unit = {}
) {
    val ctx = LocalContext.current
    var p by remember { mutableStateOf(SdProfile.load(ctx)) }
    var saved by remember { mutableStateOf(true) }

    fun upd(next: SdProfile) { p = next; saved = false }

    Column(modifier.fillMaxWidth()) {
        Text("伪造 App 身份", style = MaterialTheme.typography.titleMedium)
        Text(
            "这八项会原样写进请求体公共字段与 User-Agent。默认值就是真机抓包那套，" +
                "改坏可能被服务端判成「版本不支持」或「设备异常」，改完先登一次看看。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))

        listOf(
            "型号（厂商|型号）" to (p.modelName to { v: String -> upd(p.copy(modelName = v)) }),
            "厂商" to (p.brand to { v: String -> upd(p.copy(brand = v)) }),
            "App 版本" to (p.appVersion to { v: String -> upd(p.copy(appVersion = v)) }),
            "构建号" to (p.buildVersion to { v: String -> upd(p.copy(buildVersion = v)) }),
            "渠道" to (p.channel to { v: String -> upd(p.copy(channel = v)) }),
            "包代号" to (p.appCode to { v: String -> upd(p.copy(appCode = v)) }),
            "系统版本" to (p.systemVersion to { v: String -> upd(p.copy(systemVersion = v)) }),
            "平台（2=安卓）" to (p.platform to { v: String -> upd(p.copy(platform = v)) })
        ).forEach { (label, pair) ->
            val (value, onChange) = pair
            OutlinedTextField(
                value = value,
                onValueChange = { onChange(it.trim()) },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
        }

        Spacer(Modifier.height(4.dp))
        Text(
            "User-Agent 预览：" + p.userAgent(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.material3.Button(
                onClick = {
                    SdProfile.save(ctx, p)
                    saved = true
                    onNotice("已保存：下一次请求就用这套身份")
                }
            ) { Text("保存") }
            OutlinedButton(
                onClick = {
                    SdProfile.reset(ctx)
                    p = SdProfile()
                    saved = true
                    onNotice("已恢复默认（真机那套）")
                }
            ) { Text("恢复默认") }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (saved) "当前与已保存的一致" else "有未保存的修改",
            style = MaterialTheme.typography.bodySmall,
            color = if (saved) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.error
        )

        Spacer(Modifier.height(12.dp))
        Text("一键预设", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        Text(
            "一键预设（型号与 Android 版本取自 EasyRun 的机型目录，都是真机在售型号）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        // 每行三颗，数据驱动 —— 加新机型只改这个列表
        val presets = listOf(
            Triple("三星 A54", SdProfile(), "Android 13"),
            Triple("三星 S24", SdProfile(modelName = "samsung|SM-S9210", brand = "samsung", systemVersion = "14"), "Android 14"),
            Triple("三星 S25", SdProfile(modelName = "samsung|SM-S9310", brand = "samsung", systemVersion = "15"), "Android 15"),
            Triple("小米 13", SdProfile(modelName = "Xiaomi|2211133C", brand = "Xiaomi", systemVersion = "14"), "Android 14"),
            Triple("小米 14", SdProfile(modelName = "Xiaomi|23127PN0CC", brand = "Xiaomi", systemVersion = "14"), "Android 14"),
            Triple("小米 15", SdProfile(modelName = "Xiaomi|24129PN74C", brand = "Xiaomi", systemVersion = "15"), "Android 15"),
            Triple("红米 K70", SdProfile(modelName = "Redmi|23113RKC6C", brand = "Redmi", systemVersion = "14"), "Android 14"),
            Triple("红米 K80", SdProfile(modelName = "Redmi|24117RK2CC", brand = "Redmi", systemVersion = "15"), "Android 15"),
            Triple("OPPO X7", SdProfile(modelName = "OPPO|PHZ110", brand = "OPPO", systemVersion = "14"), "Android 14"),
            Triple("vivo X200", SdProfile(modelName = "vivo|V2415A", brand = "vivo", systemVersion = "15"), "Android 15"),
            Triple("华为 Mate60", SdProfile(modelName = "HUAWEI|ALN-AL00", brand = "HUAWEI", systemVersion = "12"), "Android 12")
        )
        for (chunk in presets.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((label, prof, sysText) in chunk) {
                    TextButton(onClick = {
                        p = prof
                        SdProfile.save(ctx, prof)
                        saved = true
                        onNotice("已套用：" + label + " / " + sysText)
                    }) { Text(label) }
                }
            }
        }
    }
}

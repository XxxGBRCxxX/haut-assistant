package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * 「中途暂停」的两个输入框：在多少米处停、停几秒。
 *
 * 单独放一个文件，是为了不再往 1900 行的 `RunScreen.kt` 里按行号插控件 ——
 * 那件事已经两次把外层括号打破、整页编不过。
 *
 * 约束来自服务端：`paceAbnormalTime` 默认 120 秒，暂停超过它就会被判「静止异常」，
 * 所以这里输入框只提示上限，真值在 [com.haut.assistant.run.RunTrack.Config] 里
 * 也会被 `coerceIn(0, 120)` 夹一次。
 */
@Composable
fun RunPauseFields(
    pauseAt: String,
    onPauseAtChange: (String) -> Unit,
    pauseSec: String,
    onPauseSecChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = pauseAt,
            onValueChange = onPauseAtChange,
            label = { Text("暂停在多少米（空=不停）") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = pauseSec,
            onValueChange = onPauseSecChange,
            label = { Text("停几秒（≤120）") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f)
        )
    }
    Text(
        text = "暂停 = 站在原地不动（模拟红灯、系鞋带）：轨迹停在原地，时长计入总时长、不计入移动距离。" +
            "服务端上限 120 秒，填多了会压到 120。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

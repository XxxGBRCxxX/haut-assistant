package com.haut.assistant.ui

import com.haut.assistant.ui.common.AppIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.haut.assistant.ai.AgentTrace
import com.haut.assistant.ai.TraceText

/**
 * **执行过程列表：一行一步，点开看详情**（2026-12-04 用户要求，照图 2 的样子）。
 *
 * ```
 * ✻ 思考 · 先看课表接口有没有全周数据          ▸
 * ✻ 工具调用 · app.timetable · 拉这周课表      ▾
 *    工具：app.timetable
 *    {"week":"当前"}
 *    ⤷ 返回 8 门课 / 26 节，含单双周标记
 * ⤷ 结果 · 已完成
 * ```
 *
 * ## 为什么要单做一个组件
 * 「运行中的最近几步」和「回答下面的完整过程」原来是两段各自 `Text(line)` 的代码，
 * 想加「点开」就得改两处、还容易走样。这里收成一份：行文本一律来自
 * [TraceText.stepLine]，详情一律来自 [TraceText.detailLines]，**没有详情的行不给箭头**
 * （点了没反应的按钮最气人）。
 *
 * ## 无障碍
 * - 每行 `contentDescription` 写清「第几步、什么类、点了会怎样」，读屏不会只念一个箭头；
 * - [a11ySummary] 非空时先放一句隐藏的整段播报，展开一次就把过程念完，而不是十几行抢读。
 *
 * @param steps 要画的步骤（调用方已经过滤掉「节点」这种纯进度）
 * @param collapseKey 变化时把展开状态重置（换会话/换一轮时必须重置，否则会张冠李戴）
 * @param maxRows 最多画几行（运行中只画最近 6 行，别把输入框顶出屏幕）
 */
@Composable
fun TraceStepList(
    steps: List<AgentTrace.Step>,
    modifier: Modifier = Modifier,
    collapseKey: Any? = null,
    maxRows: Int = 40,
    a11ySummary: String? = null
) {
    if (steps.isEmpty()) return
    val shown = remember(steps, maxRows) { if (steps.size <= maxRows) steps else steps.takeLast(maxRows) }
    // 展开的是「第几行」，用 shown 的下标；collapseKey 变了就清空
    var open by remember(collapseKey, steps.size) { mutableStateOf<Set<Int>>(emptySet()) }

    Column(modifier.fillMaxWidth()) {
        if (!a11ySummary.isNullOrBlank()) {
            Text(
                "",
                modifier = Modifier.semantics { contentDescription = a11ySummary }
            )
        }
        if (steps.size > shown.size) {
            Text(
                "…前面还有 " + (steps.size - shown.size) + " 步",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
        for ((i, step) in shown.withIndex()) {
            val detail = remember(step) { TraceText.detailLines(step) }
            val isOpen = open.contains(i)
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (detail.isEmpty()) Modifier
                        else Modifier.clickable { open = if (isOpen) open - i else open + i }
                    )
                    .padding(vertical = 1.dp)
                    .semantics {
                        contentDescription = "第 " + (i + 1) + " 步，" + step.kind.label +
                            "，点开看详情"
                        if (detail.isNotEmpty()) stateDescription = if (isOpen) "已展开" else "已收起"
                    },
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    TraceText.stepLine(step),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    modifier = Modifier.weight(1f)
                )
                if (detail.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        AppIcons.ChevronDown,
                        contentDescription = null,
                        modifier = Modifier
                            .size(13.dp)
                            .rotate(if (isOpen) 180f else 0f),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                    )
                }
            }
            if (isOpen) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 2.dp, bottom = 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    for (line in detail) {
                        Text(
                            line,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f)
                        )
                    }
                }
            }
        }
    }
}

package com.haut.assistant.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 冷启动开屏：单进度线收束动画（200ms 入场 + 20ms 停顿 + 65ms 淡出，总 285ms）。
 * 不做回弹、旋转和错峰延迟，保证在用户要求的 0.3 秒内结束。
 */
@Composable
fun HautSplashOverlay(onFinished: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(200, easing = FastOutSlowInEasing))
        delay(20)
        exitAlpha.animateTo(0f, tween(65, easing = FastOutSlowInEasing))
        onFinished()
    }

    val primary = MaterialTheme.colorScheme.primary
    val deep = MaterialTheme.colorScheme.primaryContainer
    val on = MaterialTheme.colorScheme.onPrimary
    val p = progress.value
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = exitAlpha.value }
            .background(Brush.verticalGradient(listOf(primary, primary, deep))),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                modifier = Modifier
                    .size(96.dp)
                    .graphicsLayer {
                        alpha = p
                        scaleX = 0.86f + 0.14f * p
                        scaleY = 0.86f + 0.14f * p
                        rotationZ = -6f * (1f - p)
                    },
                shape = RoundedCornerShape(28.dp),
                color = on,
                shadowElevation = 8.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.School,
                        contentDescription = null,
                        modifier = Modifier.size(54.dp),
                        tint = primary
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "HAUT",
                style = MaterialTheme.typography.headlineLarge,
                color = on,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer {
                    alpha = p
                    translationY = 10f * (1f - p)
                }
            )
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .width((96 * p).dp)
                    .height(2.dp)
                    .background(on.copy(alpha = 0.72f), RoundedCornerShape(1.dp))
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "河南工业大学 · 校园助手",
                style = MaterialTheme.typography.titleMedium,
                color = on.copy(alpha = 0.92f),
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer { alpha = p }
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "课表、成绩与校园服务，一屏直达",
                style = MaterialTheme.typography.bodySmall,
                color = on.copy(alpha = 0.86f),
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer { alpha = p }
            )
        }
    }
}

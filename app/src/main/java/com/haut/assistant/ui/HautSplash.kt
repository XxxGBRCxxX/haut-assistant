package com.haut.assistant.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope

/**
 * 冷启动开屏：沿用明途助手的节奏（图标回弹 + 标题/副标题错峰上浮 + 停留后整体淡出），
 * 颜色全部取自当前主题，深浅色与自定义主色都会跟着变。
 */
@Composable
fun HautSplashOverlay(onFinished: () -> Unit) {
    val logoScale = remember { Animatable(0.55f) }
    val logoAlpha = remember { Animatable(0f) }
    val logoRotation = remember { Animatable(-14f) }
    val titleAlpha = remember { Animatable(0f) }
    val titleOffset = remember { Animatable(28f) }
    val subAlpha = remember { Animatable(0f) }
    val subOffset = remember { Animatable(24f) }
    val hintAlpha = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    val exitScale = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        // 用户要求冷启动开屏压到 0.3 秒内：入场三段各约 80ms、停留 40ms、退场 70ms，总时长控制在 290ms。
        coroutineScope {
            launch { logoAlpha.animateTo(1f, tween(70)) }
            launch { logoScale.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 900f)) }
            launch { logoRotation.animateTo(0f, spring(dampingRatio = 0.66f, stiffness = 900f)) }
        }
        delay(35)
        coroutineScope {
            launch {
                titleAlpha.animateTo(1f, tween(85, easing = FastOutSlowInEasing))
                titleOffset.animateTo(0f, tween(85, easing = FastOutSlowInEasing))
            }
        }
        delay(30)
        coroutineScope {
            launch {
                subAlpha.animateTo(1f, tween(85, easing = FastOutSlowInEasing))
                subOffset.animateTo(0f, tween(85, easing = FastOutSlowInEasing))
            }
            launch { hintAlpha.animateTo(0.86f, tween(85, easing = FastOutSlowInEasing)) }
        }
        delay(35)
        coroutineScope {
            launch { exitAlpha.animateTo(0f, tween(70, easing = FastOutSlowInEasing)) }
            launch { exitScale.animateTo(1.06f, tween(70, easing = FastOutSlowInEasing)) }
        }
        onFinished()
    }

    val primary = MaterialTheme.colorScheme.primary
    val deep = MaterialTheme.colorScheme.primaryContainer
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = exitAlpha.value
                scaleX = exitScale.value
                scaleY = exitScale.value
            }
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary,
                        primary,
                        deep
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                modifier = Modifier
                    .size(108.dp)
                    .graphicsLayer {
                        alpha = logoAlpha.value
                        scaleX = logoScale.value
                        scaleY = logoScale.value
                        rotationZ = logoRotation.value
                    },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.onPrimary,
                tonalElevation = 4.dp,
                shadowElevation = 10.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.School,
                        contentDescription = null,
                        modifier = Modifier.size(58.dp),
                        tint = primary
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                text = "HAUT",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer {
                    alpha = titleAlpha.value
                    translationY = titleOffset.value
                }
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "河南工业大学 · 校园助手",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.92f),
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer {
                    alpha = subAlpha.value
                    translationY = subOffset.value
                }
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "课表、成绩与校园服务，一屏直达",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = hintAlpha.value),
                textAlign = TextAlign.Center
            )
        }
    }
}

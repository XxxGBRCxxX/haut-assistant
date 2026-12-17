package com.haut.assistant.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs

/**
 * 首次使用引导（2026-12-10，用户要求「重新设计/重构首次使用软件的引导」）。
 *
 * 为什么是**三屏**而不是一张长说明：老版本把「请勿外传 + 权限逐条 + 登录」压在一起，
 * 一屏塞三种事，用户只会点「知道了」然后什么都不记得。这里按「能干什么 → 要什么权限 →
 * 怎么登录」拆成三屏，每屏只讲一件事，右上角随时能跳过。
 *
 * 为什么**不用 HorizontalPager**：这一屏只在冷启动时出现一次，滑动手势没有价值；
 * 用 AnimatedContent 按页码横滑，依赖更少、页数固定时行为更可预期（测试也好写）。
 */
private data class Slide(val icon: ImageVector, val title: String, val body: String)

private val SLIDES = listOf(
    Slide(
        Icons.Filled.AutoAwesome,
        "先挑一个顺眼的外观",
        "深色适合夜里看课表，浅色在白天更清楚；跟着系统走，则由手机替你决定。\n" +
            "选错了也没关系，设置里的外观随时可以改。"
    ),
    Slide(
        Icons.Filled.Lock,
        "统一登录，一次记全",
        "在统一登录页填一次学号和密码，教务、学习通、闪动、ITest 与校园网这些平台会依次登录并记住。\n" +
            "密码只保存在这台手机上；不登录也能先看看其他功能。"
    ),
    Slide(
        Icons.Filled.Notifications,
        "按需给权限，不拦着用",
        "通知用于考试与签到提醒，定位用于签到和校园跑，相机用于扫码与拍照。\n" +
            "每一类都由你逐项决定，不给也能使用其余功能。"
    )
)

/**
 * 全屏引导：外观偏好 → 统一登录 → 权限设置，三步都可跳过。
 *
 * @param onDone `login = true` 直接进入统一登录页；`permissions = true` 接着展示权限说明页。
 */
@Composable
fun OnboardingV2(onThemeChanged: () -> Unit = {}, onDone: (login: Boolean, permissions: Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var page by remember { mutableIntStateOf(0) }
    var theme by remember { mutableStateOf(Prefs.themeMode(ctx)) }
    val last = page == SLIDES.lastIndex

    fun pickTheme(mode: String) {
        theme = mode
        Prefs.setThemeMode(ctx, mode)
        onThemeChanged()
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 20.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { onDone(false, false) }) { Text("跳过") }
            }

            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        val forward = targetState > initialState
                        val sign = if (forward) 1 else -1
                        (slideInHorizontally(tween(240)) { it * sign / 4 } + fadeIn(tween(240)))
                            .togetherWith(
                                slideOutHorizontally(tween(200)) { -it * sign / 4 } + fadeOut(tween(160))
                            )
                    },
                    label = "onboard"
                ) { i ->
                    val s = SLIDES[i]
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.widthIn(max = 420.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                s.icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                        Spacer(Modifier.height(28.dp))
                        Text(
                            s.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            s.body,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        if (i == 0) {
                            Spacer(Modifier.height(26.dp))
                            ThemeChoice("跟随系统", theme == Prefs.THEME_SYSTEM) { pickTheme(Prefs.THEME_SYSTEM) }
                            Spacer(Modifier.height(10.dp))
                            ThemeChoice("浅色", theme == Prefs.THEME_LIGHT) { pickTheme(Prefs.THEME_LIGHT) }
                            Spacer(Modifier.height(10.dp))
                            ThemeChoice("深色", theme == Prefs.THEME_DARK) { pickTheme(Prefs.THEME_DARK) }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                repeat(SLIDES.size) { i ->
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .size(width = if (i == page) 20.dp else 7.dp, height = 7.dp)
                            .background(
                                if (i == page) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                                CircleShape
                            )
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = {
                    when {
                        last -> onDone(false, true)
                        page == 1 -> onDone(true, true)
                        else -> page += 1
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(
                    when {
                        last -> "去设置权限"
                        page == 1 -> "去统一登录"
                        else -> "下一步"
                    }
                )
            }
            if (page > 0) {
                TextButton(
                    onClick = {
                        if (last) onDone(false, false) else page += 1
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (last) "暂时跳过" else "先跳过这一步")
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun ThemeChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Text(
        text = label + if (selected) "  ·  已选" else "",
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp)
    )
}

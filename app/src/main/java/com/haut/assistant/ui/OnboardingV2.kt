package com.haut.assistant.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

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
        "课表、AI、校园，一屏够用",
        "从教务把课表拉下来，周次、单双周、调课都跟着走；\n" +
            "AI 能查成绩、找空教室、替你跑一趟登录；\n" +
            "各平台的功能收在「校园」里，分成一组一组。"
    ),
    Slide(
        Icons.Filled.Notifications,
        "只在你用的时候才要权限",
        "通知：考试、签到、抢课、设备空闲这些提醒；\n" +
            "定位：签到与校园跑要核对位置；\n" +
            "相机：扫码、拍自拍交人脸签到。\n" +
            "每一类都会单独弹系统框，不给也能用其余功能。"
    ),
    Slide(
        Icons.Filled.Lock,
        "登录一次，后面都免登录",
        "统一身份认证登一次，教务 / 学习通 / 闪动 / 胖乖都记住；\n" +
            "密码只加密存在这台手机上（AndroidKeyStore），不上传；\n" +
            "换手机或退出登录就清掉。"
    )
)

/**
 * 全屏引导。
 *
 * @param onDone 看完或跳过：`login = true` 表示用户点了最后一屏的「去登录」。
 */
@Composable
fun OnboardingV2(onDone: (login: Boolean) -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    val last = page == SLIDES.lastIndex

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 20.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { onDone(false) }) { Text("跳过") }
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
                onClick = { if (last) onDone(true) else page += 1 },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(if (last) "去登录" else "下一步")
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

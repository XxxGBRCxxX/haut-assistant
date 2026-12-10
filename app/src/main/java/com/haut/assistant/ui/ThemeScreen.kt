package com.haut.assistant.ui

import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.ui.draw.clip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.CircleShape
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection

/**
 * 主题页：深浅色模式 + 动态取色，外加一小块配色预览。
 *
 * ## 这一页为什么要预览
 * 深色/浅色只有选完才知道好不好看，而退出去看课表再回来又要重新走一遍。
 * 四块色块直接用当前 `MaterialTheme.colorScheme` 填，**选的瞬间就变色** ——
 * 预览与全局主题是同一次重组的结果，不会出现「预览变了、别的页没变」。
 *
 * ## 为什么写完之后必须回调 [onThemeChanged]
 * 决定深浅色的是 `MainActivity` 里的 `GongdaTheme`（它读偏好、再把深色与否传下去）。
 * 这一页只改了偏好，不通知那一层就会出现「单选框选中了、整个界面还是原来的颜色」。
 * 调完之后 `MainActivity` 重读偏好 → 主题重组 → 这一页连同预览一起换色。
 *
 * @param onThemeChanged 主题偏好真的写完之后调一次（`MainActivity.reloadTheme`）。
 */
@Composable
fun ThemeScreen(vm: RootViewModel, onThemeChanged: () -> Unit) {
    val ctx = LocalContext.current
    var mode by remember { mutableStateOf(Prefs.themeMode(ctx)) }
    var dynamic by remember { mutableStateOf(Prefs.dynamicColor(ctx)) }
    var accent by remember { mutableStateOf(Prefs.accentColor(ctx)) }
    var amoled by remember { mutableStateOf(Prefs.amoledBlack(ctx)) }
    // 字号倍数（2026-11-19）：四档，见 Prefs.FONT_SCALES
    var fontScale by remember { mutableStateOf(Prefs.fontScale(ctx)) }

    // Android 12（API 31）以下没有系统取色这套 API，开关拨了也不会有任何变化
    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val pick: (String) -> Unit = { key ->
        mode = key
        Prefs.setThemeMode(ctx, key)
        onThemeChanged()
    }

    GdBackPage(nav = vm.nav, title = "主题") { inner ->
        com.haut.assistant.ui.common.PageScrollHost("主题") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(inner)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                GdSection("深浅色")
                Text(
                    text = "「跟随系统」按系统的深色模式自动切换；另外两项则一直用选中的那一套。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                for (opt in THEME_OPTIONS) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable { pick(opt.key) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 整行负责点击，单选按钮自己不再单独接一次点击
                        RadioButton(selected = mode == opt.key, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(opt.label, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = opt.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                GdSection("主色调")
                Text(
                    text = "选了「动态取色」时这一项不起作用 —— 那时颜色由壁纸决定。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.haut.assistant.ui.theme.ACCENTS.forEach { (key, color) ->
                        val on = key == accent
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    accent = key
                                    Prefs.setAccentColor(ctx, key)
                                    onThemeChanged()
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(color)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                accentLabel(key),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            if (on) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = "已选",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                GdSection("文字大小")
                Text(
                    text = "只影响本应用的文字，不改系统的字体大小 —— 那个在手机「设置 → 显示」里，" +
                        "两边一起放大会把界面撑爆。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (s in Prefs.FONT_SCALES) {
                        FilterChip(
                            selected = Math.abs(fontScale - s) < 0.001f,
                            onClick = {
                                fontScale = s
                                Prefs.setFontScale(ctx, s)
                                onThemeChanged()
                            },
                            label = {
                                Text(
                                    when {
                                        s < 0.95f -> "小"
                                        s < 1.05f -> "标准"
                                        s < 1.2f -> "大"
                                        else -> "特大"
                                    }
                                )
                            }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                GdSection("AMOLED 纯黑")
                Text(
                    text = "深色主题下把页面底换成纯黑。OLED 屏上黑像素不发光，真的省电；" +
                        "LCD 屏上只是看着黑，不省电。浅色主题不受影响。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("深色时用纯黑底", modifier = Modifier.weight(1f))
                    GdSwitch(
                        checked = amoled,
                        onCheckedChange = {
                            amoled = it
                            Prefs.setAmoledBlack(ctx, it)
                            onThemeChanged()
                        }
                    )
                }

                Spacer(Modifier.height(12.dp))
                GdSection("动态取色（Material You）")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (supportsDynamic) "跟随壁纸取色" else "这台设备用不了",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (supportsDynamic) {
                                "打开后界面配色会跟着系统壁纸走（Material You）。需要 Android 12 及以上、且系统真的提供取色；关了就用应用自己的配色。"
                            } else {
                                "这一项需要 Android 12 及以上。这台设备是 Android ${Build.VERSION.SDK_INT}，系统没有提供取色能力，所以开关不打开、拨了也不会有效果。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    GdSwitch(
                        checked = dynamic && supportsDynamic,
                        enabled = supportsDynamic,
                        onCheckedChange = { on ->
                            dynamic = on
                            Prefs.setDynamicColor(ctx, on)
                            // 主题真的变了：让 MainActivity 重读偏好并重组整棵树
                            onThemeChanged()
                        }
                    )
                }

                GdSection("配色预览")
                val scheme = MaterialTheme.colorScheme
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(56.dp)
                            .background(scheme.primary, RoundedCornerShape(12.dp))
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(56.dp)
                            .background(scheme.secondary, RoundedCornerShape(12.dp))
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(56.dp)
                            .background(scheme.tertiary, RoundedCornerShape(12.dp))
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(56.dp)
                            .background(scheme.surfaceVariant, RoundedCornerShape(12.dp))
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "从左到右：主色、次色、第三色、表面变体色。上面一改，这四块立刻跟着变；课表、成绩那些页面用的是同一套配色。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(32.dp))
        }
        }
    }

}

/** 三个主题模式选项。[key] 必须是 [Prefs] 认得的三个常量之一。 */
private data class ThemeOption(val key: String, val label: String, val note: String)

private val THEME_OPTIONS = listOf(
    ThemeOption(Prefs.THEME_SYSTEM, "跟随系统", "系统开深色就跟深色，开浅色就跟浅色"),
    ThemeOption(Prefs.THEME_LIGHT, "浅色", "一直用浅色"),
    ThemeOption(Prefs.THEME_DARK, "深色", "一直用深色"),
    ThemeOption(Prefs.THEME_AUTO, "按时间自动", "白天浅色、19:00 之后深色（按你的作息，不看系统）")
)
/** 主色调的中文名。认不出的 key 直接显示 key 本身（不猜）。 */
private fun accentLabel(key: String): String = when (key) {
    "blue" -> "蓝（默认）"
    "green" -> "绿"
    "purple" -> "紫"
    "orange" -> "橙"
    "red" -> "红"
    "teal" -> "青"
    else -> key
}

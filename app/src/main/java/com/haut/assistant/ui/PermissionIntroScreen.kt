package com.haut.assistant.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.haut.assistant.ui.common.GdInfoCard

/**
 * 「第一次使用时先说清要哪些权限」这一页（用户这一批的第 19 项）。
 *
 * 装完第一次打开时，先摆这一页，用户**点哪一条才去要哪一条**的权限 —— 不再一进应用
 * 就无解释地弹系统权限框（那个旧行为在 `MainActivity.askNotificationIfNeeded`，
 * 已经删掉）。逐条要什么、为什么、不给会怎样，写在 [PermissionPlan] 里。
 *
 * ## 什么时候再出现
 * 只在 `Prefs.permissionIntroSeen` 为 false 时自动出现（[PermissionPlan.shouldShow]）。
 * 「看过」这件事**由调用方写**（[onDone] 里写），这一页自己不碰偏好：
 * 它有两条入口 —— 首启自动铺的那条要写「看过了」，从「更多 → 设置 → 权限说明」
 * 自己进来的那条**不能写**，否则用户随便点进去看一眼就把首启那一次介绍顶掉了
 * （用户 m17354 第 7 项与它同一处）。
 *
 * 系统返回键也算「看过了」：不接管的话首启那条路上按返回会直接退出应用，
 * 下次冷启动又铺一遍，来回几次都出不去。
 *
 * ## 准点闹钟为什么要回来看一眼
 * `SCHEDULE_EXACT_ALARM` 不是运行时权限，而是要跳去系统设置页放行，回来这一页的
 * 状态行不能停在旧值上 —— 所以挂一个 `ON_RESUME` 观察者重新读一次（[stateOf]）。
 */
@Composable
fun PermissionIntroScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableIntStateOf(grantedCount(ctx)) }

    // 返回键与「知道了」是同一件事：都交给调用方（首启那条路会顺手把偏好写成「看过了」）
    BackHandler { onDone() }

    // 通知：运行时权限，交给系统的权限框
    val askNotification = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted = grantedCount(ctx) }

    // 从系统设置页回来（准点闹钟那条路）重新读一次状态，别让状态行停在旧值
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = grantedCount(ctx)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

        com.haut.assistant.ui.common.PageScrollHost("权限说明") {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Text(PermissionPlan.TITLE, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text(PermissionPlan.INTRO, style = MaterialTheme.typography.bodyMedium)

            for (item in PermissionPlan.all) {
                val ok = isGranted(ctx, item.key)
                GdInfoCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            PermissionPlan.statusOf(ok, item),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(item.why, style = MaterialTheme.typography.bodyMedium)
                    if (item.ask.isNotEmpty() && !ok) {
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = {
                            when (item.key) {
                                PermissionPlan.KEY_NOTIFICATION -> askNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
                                PermissionPlan.KEY_EXACT_ALARM -> openExactAlarmSettings(ctx)
                            }
                        }) { Text(item.ask) }
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 14.dp))
            Text(PermissionPlan.summary(granted), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(6.dp))
            Text(PermissionPlan.NOTE, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.width(16.dp))
            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    // 点「知道了」就算看过了：不管有没有授权都不再自动弹（授权是用户的自由）。
                    // 写偏好这件事在调用方（首启那条路），这一页自己只报「结束了」。
                    onDone()
                }
            ) { Text(PermissionPlan.DONE) }
        }
    }
}

/** 需要授权的两项里已经允许了几项（相册那条不算）。 */
private fun grantedCount(ctx: Context): Int =
    PermissionPlan.askable.count { isGranted(ctx, it.key) }

/**
 * 某一项现在允许没有。
 *
 * 认不出来的 key 一律当「没允许」—— 界面上多显示一行「还没允许」不会误导，
 * 反过来把没允许说成允许才会让用户以为提醒会响。
 */
internal fun isGranted(ctx: Context, key: String): Boolean = when (key) {
    PermissionPlan.KEY_NOTIFICATION -> notificationGranted(ctx)
    PermissionPlan.KEY_EXACT_ALARM -> exactAlarmGranted(ctx)
    // 「相册」那条只是说明，不需要授权 ⇒ 永远算「已就绪」
    PermissionPlan.KEY_PHOTO -> true
    else -> false
}

/**
 * 通知权限。
 *
 * - API 33 以下没有 `POST_NOTIFICATIONS` 这个运行时权限（通知默认就通）⇒ 回 true；
 * - API 33 起查真实授权状态。
 */
internal fun notificationGranted(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
}

/**
 * 准点闹钟能不能排。与 `reminder/ClassReminder.kt` 里那一处判据**同一套**：
 * API 31 以下没有这个开关（回 true），31 起问 `canScheduleExactAlarms()`。
 */
internal fun exactAlarmGranted(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
    return am.canScheduleExactAlarms()
}

/**
 * 跳到系统那一页去放行准点闹钟（API 31+ 才有这一页）。
 *
 * 跳不过去（个别 ROM 没有这个 Activity）就**什么都不做**：这一页在用户回来时会
 * 重新读状态，状态行会自己如实显示「还没允许」，不假装成功。
 */
private fun openExactAlarmSettings(ctx: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
        .setData(Uri.fromParts("package", ctx.packageName, null))
    runCatching { ctx.startActivity(intent) }
}

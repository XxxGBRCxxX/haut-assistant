package com.haut.assistant.ui

import android.content.Context
import android.content.Intent
import com.haut.assistant.ui.common.GdSwitch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.net.DebugBundle
import com.haut.assistant.net.NetLog
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.launch
import java.io.File

/**
 * 网络日志。
 *
 * ## 这一页解决什么
 *
 * 「点了没反应」「说失败了但不知道哪一步」—— 这类问题光看界面判断不了。
 * 有了这一页就变成能核对的事实：**发了什么、服务器回了什么、花了多久**。
 *
 * ## 为什么不直接看 Logcat
 *
 * Logcat 要连电脑、要 adb、要会 `adb logcat | grep`。这一页在手机上就能看，
 * 能导出成文件，能直接分享给别人。
 *
 * ## 隐私
 *
 * 导出前 token、手机号、验证码、密码**全部打码**（见 [NetLog]）。
 * 页面上也写了这句，让用户可以放心发出去。
 */
@Composable
fun NetLogScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current

    // 记录条数用 state 存一份：NetLog 是普通 object，不会触发重组
    var count by remember { mutableIntStateOf(NetLog.count()) }
    var enabled by remember { mutableStateOf(NetLog.enabled) }
    var shown by remember { mutableStateOf(30) }
    // 已落盘的文件列表（按天）。初值给空表，进页面后到 IO 线程去列目录 ——
    // 以前在组合期直接 `NetLog.savedFiles(ctx)`，等于在主线程 listFiles()。
    var saved by remember { mutableStateOf<List<Triple<String, Long, String>>>(emptyList()) }
    // 最近一次打好的调试包路径（2026-12-02）：分享 / 复制路径 / 存到下载都基于它
    var bundlePath by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    // 落盘/列目录都是文件 IO；按钮里也一样，扔到 IO 线程去，别堵主线程
    val ioScope = androidx.compose.runtime.rememberCoroutineScope()
    fun io(block: () -> Unit) {
        ioScope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { block() } }
    }

    // 进页面先把「今天还没写过的那几条」落盘。
    // 这样即使 App 被系统杀掉，当天的日志也还在文件里。
    androidx.compose.runtime.LaunchedEffect(Unit) {
        // 落盘是文件 IO，别在主线程做（写几十条日志时能看出卡顿）
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            NetLog.flushToDisk(ctx)
            saved = NetLog.savedFiles(ctx)
        }
    }

    // 日志分格（2026-12-01）：0 网络 / 1 软件 / 2 崩溃；切换在底部导航栏
    var logTab by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0) }

    // 日志筛选（2026-12-10）：类别 + 搜索词。判据在 [NetLogFilter] 里，页面只负责画。
    var filter by remember { mutableStateOf(NetLogFilter.Kind.ALL) }
    var query by remember { mutableStateOf("") }

    GdPage(title = "日志", onBack = onBack) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
        Box(Modifier.weight(1f)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(10.dp))


            if (logTab == 1) {
                GdSection("软件日志")
                Text(
                    if (com.haut.assistant.core.AppLog.count() == 0) "还没有软件日志。"
                    else "共 " + com.haut.assistant.core.AppLog.count() + " 条：App 自己的事件（登录到哪一步、AI 走了几步）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                for (it in com.haut.assistant.core.AppLog.latest(60)) {
                    Text(it.line, style = MaterialTheme.typography.bodySmall)
                }
                val appText = com.haut.assistant.core.AppLog.export(ctx)
                LogActions(
                    enabled = com.haut.assistant.core.AppLog.count() > 0,
                    onExport = {
                        io {
                            val path = com.haut.assistant.ui.common.LogExport.writeText(
                                ctx,
                                com.haut.assistant.core.LogFiles.exportName(
                                    com.haut.assistant.core.LogFiles.Kind.APP
                                ),
                                appText
                            )
                            ioScope.launch {
                                notice = if (path == null) "导出失败：写不进下载目录" else "已导出软件日志：" + path
                            }
                        }
                    },
                    onSaveToday = {
                        io {
                            val n = com.haut.assistant.core.AppLog.flushToDisk(ctx)
                            ioScope.launch {
                                notice = if (n > 0) "已把 " + n + " 条软件日志追加到今天"
                                else "今天没有新的软件日志要写"
                            }
                        }
                    },
                    onShare = {
                        val ok = com.haut.assistant.ui.common.LogExport.shareText(
                            ctx,
                            com.haut.assistant.core.LogFiles.shareTitle(com.haut.assistant.core.LogFiles.Kind.APP),
                            com.haut.assistant.core.LogFiles.exportName(com.haut.assistant.core.LogFiles.Kind.APP),
                            appText
                        )
                        notice = if (ok) "已打开分享面板。" else "这台手机没有可分享的应用。"
                    },
                    onCopy = {
                        copyToClipboard(ctx, appText)
                        notice = "已复制软件日志到剪贴板。"
                    }
                )
                OutlinedButton(onClick = {
                    com.haut.assistant.core.AppLog.clear()
                    android.widget.Toast.makeText(ctx, "软件日志已清空", android.widget.Toast.LENGTH_SHORT).show()
                }) { Text("清空软件日志") }
            }
            if (logTab == 2) {
                GdSection("崩溃日志")
                val crashNow = com.haut.assistant.core.CrashLog.latest(ctx)
                if (crashNow.isBlank()) {
                    Text("还没有崩溃记录。", style = MaterialTheme.typography.bodySmall)
                } else {
                    // **先给原因，再给栈**（2026-12-02）：以前只显示 takeLast(2000)，
                    // 用户看到的是栈底的 Looper.loop，真正那句异常被截掉了。
                    val head = com.haut.assistant.core.CrashLog.headline(crashNow)
                    if (head.isNotBlank()) {
                        Text(
                            "最近一次：" + head,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        crashNow.take(4000),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                val crashText = com.haut.assistant.core.CrashLog.exportText(ctx)
                LogActions(
                    enabled = true,
                    onExport = {
                        io {
                            val path = com.haut.assistant.ui.common.LogExport.writeText(
                                ctx,
                                com.haut.assistant.core.LogFiles.exportName(
                                    com.haut.assistant.core.LogFiles.Kind.CRASH
                                ),
                                crashText
                            )
                            ioScope.launch {
                                notice = if (path == null) "导出失败：写不进下载目录" else "已导出崩溃日志：" + path
                            }
                        }
                    },
                    onSaveToday = {
                        io {
                            val name = com.haut.assistant.core.CrashLog.saveToday(ctx)
                            ioScope.launch {
                                notice = if (name == null) "没有崩溃记录，没什么可保存的"
                                else "已保存今天的崩溃快照：" + name
                            }
                        }
                    },
                    onShare = {
                        val ok = com.haut.assistant.ui.common.LogExport.shareText(
                            ctx,
                            com.haut.assistant.core.LogFiles.shareTitle(com.haut.assistant.core.LogFiles.Kind.CRASH),
                            com.haut.assistant.core.LogFiles.exportName(com.haut.assistant.core.LogFiles.Kind.CRASH),
                            crashText
                        )
                        notice = if (ok) "已打开分享面板。" else "这台手机没有可分享的应用。"
                    },
                    onCopy = {
                        copyToClipboard(ctx, crashText)
                        notice = "已复制崩溃日志到剪贴板。"
                    }
                )
                if (crashNow.isNotBlank()) {
                    OutlinedButton(onClick = {
                        com.haut.assistant.core.CrashLog.clear(ctx)
                        notice = "崩溃记录已清空。"
                        android.widget.Toast.makeText(ctx, "崩溃记录已清空", android.widget.Toast.LENGTH_SHORT).show()
                    }) { Text("清空崩溃记录") }
                }
            }

            // 网络那一摊只在「网络」格显示（2026-12-01：软件 / 崩溃 两格过去仍然显示网络列表）
            if (logTab == 0) {
            GdSection("开关")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("记录网络请求", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "关掉之后不再记新的（已有的不会删）。排查问题时建议开着。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                GdSwitch(
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        NetLog.enabled = it
                    }
                )
            }

            Spacer(Modifier.height(14.dp))
            GdSection("概况")
            Text(
                text = "现有 " + count + " 条 / 最多 " + NetLog.MAX + " 条。" +
                    "只存在内存里，App 退出就清空 —— 不会在手机上留记录。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 版本号从 BuildConfig 取 —— 那是唯一的真源，不硬写。
            // 排查问题时第一个要问的就是「你装的是哪一版」。
            Text(
                text = "App 版本：" + com.haut.assistant.BuildConfig.VERSION_NAME +
                    "（" + com.haut.assistant.BuildConfig.VERSION_CODE + "）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        // 重读一次，让条数刷新
                        count = NetLog.count()
                        notice = if (count == 0) "还没有记录。去用一下要查的功能再回来。" else null
                    }
                ) { Text("刷新") }

                OutlinedButton(
                    onClick = {
                        // 先按天落盘，再单独导一份完整快照
                        io {
                            NetLog.flushToDisk(ctx)
                            val msg = writeLogFile(ctx)
                            val c = NetLog.count()
                            val files = NetLog.savedFiles(ctx)
                            ioScope.launch {
                                notice = msg
                                count = c
                                saved = files
                                // 只在点了这颗按钮时才弹（2026-12-01）
                                android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                ) { Text("导出成文件") }

                // 选择性导出（2026-12-01 用户要求）：今天 / 本次运行。
                OutlinedButton(onClick = {
                    io {
                        val cal = java.util.Calendar.getInstance().apply {
                            set(java.util.Calendar.HOUR_OF_DAY, 0)
                            set(java.util.Calendar.MINUTE, 0)
                            set(java.util.Calendar.SECOND, 0)
                            set(java.util.Calendar.MILLISECOND, 0)
                        }
                        val since = cal.timeInMillis
                        val path = com.haut.assistant.util.PublicLog.save(
                            ctx, "netlog-today.txt", NetLog.exportSince(since, "今天")
                        )
                        ioScope.launch {
                            val msg = if (path == null) "导出失败：写不进下载目录"
                            else "已导出今天的日志：\n" + com.haut.assistant.util.PublicLog.hintOf(path)
                            notice = msg
                            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("导出今天的") }

                OutlinedButton(onClick = {
                    io {
                        val path = com.haut.assistant.util.PublicLog.save(
                            ctx, "netlog-session.txt",
                            NetLog.exportSince(com.haut.assistant.core.AppLog.sessionStartMs, "本次运行")
                        )
                        ioScope.launch {
                            val msg = if (path == null) "导出失败：写不进下载目录"
                            else "已导出本次运行的日志：\n" + com.haut.assistant.util.PublicLog.hintOf(path)
                            notice = msg
                            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("导出本次") }
            }

            Spacer(Modifier.height(6.dp))
            // 网络日志也走同一排动作（2026-12-02）：导出 / 保存到今天 / 分享 / 复制
            LogActions(
                enabled = count > 0,
                onExport = {
                    io {
                        val path = com.haut.assistant.ui.common.LogExport.writeText(
                            ctx,
                            com.haut.assistant.core.LogFiles.exportName(
                                com.haut.assistant.core.LogFiles.Kind.NET
                            ),
                            NetLog.export()
                        )
                        ioScope.launch {
                            notice = if (path == null) "导出失败：写不进下载目录" else "已导出网络日志：" + path
                        }
                    }
                },
                onSaveToday = {
                    io {
                        val n = NetLog.flushToDisk(ctx)
                        val files = NetLog.savedFiles(ctx)
                        ioScope.launch {
                            notice = if (n > 0) "已把 " + n + " 条网络日志追加到今天" else "今天没有新记录要写"
                            saved = files
                        }
                    }
                },
                onShare = {
                    val ok = com.haut.assistant.ui.common.LogExport.shareText(
                        ctx,
                        com.haut.assistant.core.LogFiles.shareTitle(com.haut.assistant.core.LogFiles.Kind.NET),
                        com.haut.assistant.core.LogFiles.exportName(com.haut.assistant.core.LogFiles.Kind.NET),
                        NetLog.export()
                    )
                    notice = if (ok) "已打开分享面板（敏感信息已打码）。" else "这台手机没有可分享的应用。"
                },
                onCopy = {
                    copyToClipboard(ctx, NetLog.export())
                    notice = "已复制网络日志（敏感信息已打码）。"
                }
            )

            Spacer(Modifier.height(6.dp))
            // 一键调试包（2026-12-01）：日志 + 票 + 机型打成一个 zip，导出并分享
            FilledTonalButton(
                onClick = {
                    io {
                        val zip = DebugBundle.build(ctx)
                        ioScope.launch {
                            if (zip == null) {
                                notice = "打包失败（看内存与存储空间）"
                                android.widget.Toast.makeText(
                                    ctx, "打包失败", android.widget.Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                val kb = zip.length() / 1024
                                bundlePath = zip.absolutePath
                                notice = "已生成调试包：" + zip.name + "（" + kb +
                                    " KB）。票是原文，别随便转发。"
                                android.widget.Toast.makeText(
                                    ctx, "已生成调试包，" + kb + " KB", android.widget.Toast.LENGTH_LONG
                                ).show()
                                com.haut.assistant.ui.common.LogExport.shareFile(
                                    ctx, zip, "application/zip", "HAUT调试包"
                                )
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("一键导出调试包（三类日志 + 票 + 机型 + 清单）") }

            // 包生成之后的三件事（2026-12-02）：再分享一次 / 复制路径 / 存到「下载」。
            // 分享成功后系统面板会关掉，用户想再发给另一个人时不用重新打包。
            if (bundlePath.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val f = java.io.File(bundlePath)
                        val ok = com.haut.assistant.ui.common.LogExport.shareFile(
                            ctx, f, "application/zip", "HAUT调试包"
                        )
                        notice = if (ok) "已打开分享面板。" else "这台手机没有能接收 zip 的应用。"
                    }, modifier = Modifier.weight(1f)) { Text("分享调试包") }

                    OutlinedButton(onClick = {
                        copyToClipboard(ctx, bundlePath)
                        notice = "已复制调试包的完整路径。"
                    }, modifier = Modifier.weight(1f)) { Text("复制路径") }
                }
                OutlinedButton(
                    onClick = {
                        io {
                            val f = java.io.File(bundlePath)
                            val path = if (f.isFile) {
                                com.haut.assistant.ui.common.LogExport.writeBytes(
                                    ctx, f.name, "application/zip", f.readBytes()
                                )
                            } else null
                            ioScope.launch {
                                notice = if (path == null) "存到下载失败（或包已经不在了）"
                                else "调试包已存到：" + path
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("把调试包存到「下载」") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        NetLog.clear()
                        count = 0
                        notice = "记录已清空。"
                    }
                ) { Text("清空网络日志") }
            }

            Spacer(Modifier.height(14.dp))
            // ── 按天保存 ──
            Spacer(Modifier.height(14.dp))
            GdSection("按天保存")
            Text(
                text = "每天一个文件，放在 App 私有目录里。进这一页会自动把当天还没写过的记录追加进去，" +
                    "所以 App 被杀掉也不会丢。卸载 App 时一起删掉。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = {
                    io {
                        val n = NetLog.flushToDisk(ctx)
                        val files = NetLog.savedFiles(ctx)
                        ioScope.launch {
                            saved = files
                            notice = if (n > 0) "已追加 " + n + " 条到今天的文件。" else "今天没有新记录要写。"
                        }
                    }
                }
            ) { Text("立即保存到今天") }

            // 导出到 Download（2026-11-20）：三条日志一次写出去，用户在文件管理器里就能拿到
            Spacer(Modifier.height(10.dp))
            GdSection("导出到 Download")
            Text(
                text = "把网络日志、跑步日志、学习通签到日志一起写到系统「下载」目录，" +
                    "文件管理器里能直接看到，拷给别人不用连电脑。哪条日志是空的就不生成那个文件。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = {
                    io {
                        val written = com.haut.assistant.ui.common.LogExport.exportAll(ctx)
                        ioScope.launch {
                            notice = if (written.isEmpty())
                                "没有可导出的内容（三条日志都还是空的）。"
                            else
                                "已导出 " + written.size + " 个文件：\\n" + written.joinToString("\\n")
                        }
                    }
                }
            ) { Text("导出全部日志") }

            if (saved.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "还没有保存过任何文件。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Spacer(Modifier.height(8.dp))
                for ((fileName, size, day) in saved) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(day, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = fileName + "　" + (size / 1024) + " KB",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            // **每一天单独导出 / 分享**（2026-11-20 用户要求）
                            //
                            // 以前这里只有「删除」：日志存成一天一个文件，但拿不出来 ——
                            // 想发某一天的给开发者，只能「导出全部」一把梭，把不相关的也带上。
                            TextButton(
                                onClick = {
                                    io {
                                        val text = NetLog.readSaved(ctx, fileName)
                                        if (text == null) {
                                            ioScope.launch { notice = "读不到 " + fileName }
                                        } else {
                                            val path = com.haut.assistant.ui.common.LogExport.writeText(
                                                ctx, "haut-netlog-" + day + ".txt", text
                                            )
                                            ioScope.launch {
                                                notice = if (path != null)
                                                    "已导出到 " + path + "（在系统「下载」里）"
                                                else
                                                    "导出失败：写不进下载目录"
                                            }
                                        }
                                    }
                                }
                            ) { Text("导出") }
                            TextButton(
                                onClick = {
                                    io {
                                        val text = NetLog.readSaved(ctx, fileName)
                                        if (text == null) {
                                            ioScope.launch { notice = "读不到 " + fileName }
                                        } else {
                                            ioScope.launch {
                                                val ok = com.haut.assistant.ui.common.LogExport.shareText(
                                                    ctx,
                                                    "网络日志 " + day,
                                                    "haut-netlog-" + day + ".txt",
                                                    text
                                                )
                                                notice = if (ok) "已打开分享面板。" else "这台手机没有可分享的应用。"
                                            }
                                        }
                                    }
                                }
                            ) { Text("分享") }
                            TextButton(
                                onClick = {
                                    if (NetLog.deleteSaved(ctx, fileName)) {
                                        saved = NetLog.savedFiles(ctx)
                                        notice = "已删除 " + day + " 的日志。"
                                    } else {
                                        notice = "删不掉：" + fileName
                                    }
                                }
                            ) { Text("删除") }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            GdSection("最近的请求")
            Text(
                text = "点一行展开看完整内容（请求头、请求体、回包）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // ---- 筛选（2026-12-10）：三个类别 + 一个搜索框。
            // 排在一排可横向滚动，窄屏上不会把「慢于 1 秒」挤成两行。
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (k in NetLogFilter.Kind.entries) {
                    FilterChip(
                        selected = filter == k,
                        onClick = { filter = k },
                        label = { Text(k.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    )
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                label = { Text("搜网址 / 平台 / 方法") },
                modifier = Modifier.fillMaxWidth()
            )

            // 先把整份（最多 200 条）过一遍，再截展示条数 —— 否则「出错」只会从最近 30 条里找，
            // 更早那条 500 永远翻不到。
            val allRows = NetLog.latest(NetLog.MAX)
            val rows = NetLogFilter.apply(allRows, filter, query, limit = shown)
            Text(
                text = NetLogFilter.countText(rows.size, allRows.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))

            if (rows.isEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = NetLogFilter.emptyText(filter, query, allRows.size),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                for (e in rows) {
                    var open by remember(e.seq) { mutableStateOf(false) }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            TextButton(
                                onClick = { open = !open },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                            ) {
                                Text(
                                    text = e.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = when {
                                        e.status !in 200..299 -> MaterialTheme.colorScheme.error
                                        else -> platformColor(e.via)
                                    }
                                )
                            }
                            if (open) {
                                Text(
                                    text = e.render(),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                                // 复制 cURL（E4）：只生成命令，不重发；凭据头不导出
                                val ctx0 = androidx.compose.ui.platform.LocalContext.current
                                TextButton(onClick = {
                                    val cm = ctx0.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                        as? android.content.ClipboardManager
                                    cm?.setPrimaryClip(
                                        android.content.ClipData.newPlainText(
                                            "cURL", com.haut.assistant.net.NetReplay.curl(e)
                                        )
                                    )
                                    android.widget.Toast.makeText(
                                        ctx0, com.haut.assistant.net.NetReplay.hint(),
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }) { Text("复制 cURL", style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                    }
                }

                if (NetLog.count() > shown) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = { shown += 30 }) {
                        Text("再看 30 条")
                    }
                }
            }

            notice?.let { n ->
                Spacer(Modifier.height(12.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(n, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = "导出与分享的内容里，token、手机号、验证码、密码都已打码，" +
                    "可以直接发给别人帮忙看。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            } // end if (logTab == 0)

            Spacer(Modifier.height(24.dp))
        }
        }  // end Box

        // 底部导航栏（三格）：网络 / 软件 / 崩溃（2026-12-01 用户要求，形态照图书馆）
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            for ((i, name) in listOf("网络", "软件", "崩溃").withIndex()) {
                val on = logTab == i
                TextButton(onClick = { logTab = i }) {
                    Text(
                        name,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (on) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        }
    }
}

/** 把日志写成文件，返回给人看的一句话。 */
private fun writeLogFile(ctx: Context): String {
    return try {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
            .format(java.util.Date())
        // 与提交快照同一个去处：/sdcard/haut_assistant/（Android 10+ 落到 下载/haut_assistant/），
        // 用户拿文件管理器就能翻到，不用 adb 也不用分享（2026-10-29 用户要求）。
        val path = com.haut.assistant.util.PublicLog.save(ctx, "netlog-" + stamp + ".txt", NetLog.export())
        "已导出到：\n" + com.haut.assistant.util.PublicLog.hintOf(path) + "\n\n共 " + NetLog.count() + " 条。"
    } catch (e: Exception) {
        "导出失败：" + (e.message ?: e.javaClass.simpleName)
    }
}

/** 复制到剪贴板。比分享面板少两步点击。 */
/**
 * **三类日志共用的一排动作**（2026-12-02）：导出 / 保存到今天 / 分享 / 复制。
 *
 * 之前三个页签各写各的：网络有导出与分享、软件只有一个「保存」、崩溃什么都没有；
 * 现在同一个组件，四个按钮位置在哪一页都一样。
 *
 * 分成两行是因为四颗按钮在 360dp 宽的机器上会挤成两个字一行（实测过）。
 */
@Composable
private fun LogActions(
    enabled: Boolean,
    onExport: () -> Unit,
    onSaveToday: (() -> Unit)?,
    onShare: () -> Unit,
    onCopy: () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onExport, enabled = enabled, modifier = Modifier.weight(1f)) {
                Text("导出成文件")
            }
            OutlinedButton(
                onClick = onShare,
                enabled = enabled,
                modifier = Modifier.weight(1f)
            ) { Text("分享") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onSaveToday != null) {
                OutlinedButton(
                    onClick = onSaveToday,
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) { Text("保存到今天") }
            }
            OutlinedButton(
                onClick = onCopy,
                enabled = enabled,
                modifier = Modifier.weight(1f)
            ) { Text("复制") }
        }
    }
}

private fun copyToClipboard(ctx: Context, text: String) {
    try {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("网络日志", text))
    } catch (e: Exception) {
        // 剪贴板在极少数机型上会抛，静默失败不影响其它功能
    }
}

/** 用系统分享面板把文本发出去。 */
/**
 * 把一个文件用系统分享发出去（2026-12-01）。
 *
 * 走 FileProvider（清单里 `${applicationId}.files`，白名单只借出 `files/exports/`），
 * 所以调试包必须先落在 [com.haut.assistant.net.DebugBundle.dir] 里。
 */
private fun shareFile(ctx: Context, file: java.io.File) {
    runCatching {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            ctx, ctx.packageName + ".files", file
        )
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "HAUT · 调试包")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(i, "分享调试包"))
    }.onFailure {
        android.widget.Toast.makeText(ctx, "分享没打开：" + (it.message ?: "未知"), android.widget.Toast.LENGTH_LONG).show()
    }
}

private fun shareText(ctx: Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "HAUT · 网络日志")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    ctx.startActivity(Intent.createChooser(i, "分享网络日志"))
}
/**
 * 按平台配色：同一个 App 里五六个后端混在一起时，光看文字得一行行读；
 * 颜色一分就能一眼看出「这条是闪动回的 1006」还是「图书馆超时」。
 */
@Composable
fun platformColor(via: String): androidx.compose.ui.graphics.Color = when {
    via.contains("闪动") -> androidx.compose.ui.graphics.Color(0xFFD81B60)   // 粉紫
    via.contains("图书馆") -> androidx.compose.ui.graphics.Color(0xFF1565C0) // 蓝
    via.contains("学习通") -> androidx.compose.ui.graphics.Color(0xFF2E7D32) // 绿
    via.contains("胖乖") -> androidx.compose.ui.graphics.Color(0xFFEF6C00)   // 橙
    via.contains("完美校园") -> androidx.compose.ui.graphics.Color(0xFF00838F) // 青
    via.contains("会话") -> androidx.compose.ui.graphics.Color(0xFF6A1B9A)   // 紫
    via.contains("文件") -> androidx.compose.ui.graphics.Color(0xFF9E7D00)   // 土黄
    else -> androidx.compose.ui.graphics.Color(0xFF546E7A)                   // 灰蓝
}

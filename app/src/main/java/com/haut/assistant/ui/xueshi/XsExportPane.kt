package com.haut.assistant.ui.xueshi

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.xueshi.XsBook
import com.haut.assistant.xueshi.XsCategory
import com.haut.assistant.xueshi.XsExcel
import com.haut.assistant.xueshi.XsImport
import com.haut.assistant.xueshi.XsProfile
import com.haut.assistant.xueshi.XsRule
import com.haut.assistant.xueshi.XsShare
import com.haut.assistant.xueshi.XsStore
import com.haut.assistant.xueshi.XsZip
import java.io.File

/**
 * 学时统计的「导出」页：补截图、填表头、导出 xlsx 与 zip。
 *
 * ## 导出去哪了
 * 优先 `/sdcard/haut_assistant/学时/`（老系统与已授权的情况直接可写）；
 * 写不进去就退到**应用自己的外部目录** `Android/data/com.haut.assistant/files/学时/`
 * —— 那里不需要任何权限，文件管理器也能翻到。两种情况都会把**完整路径**显示出来，
 * 不让人猜「导出到哪了」。
 *
 * ## 为什么截图在这里补
 * 新增那条表单如果同时挂图片选择，Compose 的 launcher 与表单状态会互相打断
 * （选图回来表单被重组、输入的行就没了）。单独一页补图，两边都稳。
 */
@Composable
fun XsExportPane(
    ctx: Context,
    book: XsBook,
    onProfile: (XsProfile) -> Unit,
    onNotice: (String) -> Unit,
    /**
     * **整本回写**（2026-11-30）：导入压缩包 / 汇总表之后要一次性把「记录 + 表头」都落盘，
     * 光靠 [onProfile] 只能存表头，导入进来的记录会丢。
     */
    onBook: (XsBook) -> Unit = {}
) {
    var p by remember(book.profile) { mutableStateOf(book.profile) }
    var exporting by remember { mutableStateOf("") }
    var lastPath by remember { mutableStateOf("") }
    var pickFor by remember { mutableStateOf<String?>(null) }

    /** 读一个 Uri 的全部字节（导入用）。读不到回 null。 */
    fun bytesOf(uri: Uri): ByteArray? = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    }.getOrNull()

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bytes = bytesOf(uri)
        if (bytes == null) { onNotice("这个文件读不出来（可能没给读权限）"); return@rememberLauncherForActivityResult }
        val out = XsImport.fromZip(bytes) { bin, folder, i -> XsImport.saveImageTo(ctx, bin, folder, i) }
        if (out.empty) { onNotice(out.note); return@rememberLauncherForActivityResult }
        val (merged, added) = XsImport.merge(book, out.entries)
        val next = if (out.profile != null) merged.copy(profile = merged.profile.mergeMissing(out.profile)) else merged
        onBook(next)
        onProfile(next.profile)
        onNotice(out.note + "；新增 " + added + " 条" + if (added < out.entries.size) "（" + (out.entries.size - added) + " 条已在册）" else "")
    }

    val xlsxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bytes = bytesOf(uri)
        if (bytes == null) { onNotice("这个文件读不出来（可能没给读权限）"); return@rememberLauncherForActivityResult }
        val out = XsImport.fromXlsx(bytes)
        if (out.empty) { onNotice(out.note); return@rememberLauncherForActivityResult }
        val (merged, added) = XsImport.merge(book, out.entries)
        val next = if (out.profile != null) merged.copy(profile = merged.profile.mergeMissing(out.profile)) else merged
        onBook(next)
        onProfile(next.profile)
        onNotice(out.note + "；新增 " + added + " 条" + if (added < out.entries.size) "（" + (out.entries.size - added) + " 条已在册）" else "")
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        val id = pickFor
        pickFor = null
        if (uri == null || id == null) return@rememberLauncherForActivityResult
        val path = XsStore.importImage(ctx, uri)
        if (path == null) {
            onNotice("这张图读不出来（可能没给读权限），换一张试试")
            return@rememberLauncherForActivityResult
        }
        // 直接把新图写进存档：这条记录的图片列表末尾追加
        val fresh = XsStore.load(ctx, /* accountId 由调用方保证一致 */ accountIdOf(ctx))
        val next = fresh.copy(entries = fresh.entries.map { e ->
            if (e.id == id) e.copy(images = e.images + path) else e
        })
        XsStore.save(ctx, accountIdOf(ctx), next)
        onNotice("已加一张截图（共 " + (next.entries.firstOrNull { it.id == id }?.images?.size ?: 0) + " 张）")
        onProfile(fresh.profile)   // 触发外层 refresh
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))

        // ── 表头信息 ──
        GdSection("表头信息（汇总表前两行）")
        OutlinedTextField(
            value = p.name, onValueChange = { p = p.copy(name = it) },
            label = { Text("姓名") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = p.studentId, onValueChange = { p = p.copy(studentId = it) },
            label = { Text("学号") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = p.college, onValueChange = { p = p.copy(college = it) },
            label = { Text("学院") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = p.major, onValueChange = { p = p.copy(major = it) },
                label = { Text("专业") }, singleLine = true, modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = p.className, onValueChange = { p = p.copy(className = it) },
                label = { Text("班级") }, singleLine = true, modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = p.leader, onValueChange = { p = p.copy(leader = it) },
                label = { Text("班长") }, singleLine = true, modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = p.fillDate, onValueChange = { p = p.copy(fillDate = it) },
                label = { Text("填表日期") }, singleLine = true, modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { onProfile(p) }) { Text("保存表头") }
            Text(
                "导出文件夹叫 " + p.folderName(book.totalHours),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 12.dp)
            )
        }

        // ── 导入（2026-11-30 用户要求「支持导入压缩包与 excel」）──
        Spacer(Modifier.height(12.dp))
        GdSection("导入别人发来的材料")
        Text(
            "压缩包按「六大类 / 活动名N学时 / 截图」认；汇总表按「类别 / 项目内容 / 课时数」那行表头认。" +
                "已经在册的同名同学时条目不重复导入 —— 你自己补的截图与备注不会被冲掉。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { zipPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                enabled = exporting.isEmpty()
            ) { Text("导入压缩包") }
            OutlinedButton(
                onClick = { xlsxPicker.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream", "*/*")) },
                enabled = exporting.isEmpty()
            ) { Text("导入汇总表") }
        }

        // ── 补截图 ──
        Spacer(Modifier.height(10.dp))
        GdSection("给记录补截图（可不填）")
        if (book.entries.isEmpty()) {
            Text(
                "还没有记录。先在「新增」里加一条，再回来补图。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            for (e in book.entries) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                ) {
                    Row(Modifier.padding(10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.title, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                e.images.size.toString() + " 张截图",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = { pickFor = e.id; picker.launch("image/*") }) {
                            Text("选图")
                        }
                    }
                }
            }
        }

        // ── 导出 ──
        Spacer(Modifier.height(12.dp))
        GdSection("导出")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    exporting = "xlsx"
                    val bytes = XsExcel.build(book)
                    val name = p.folderName(book.totalHours) + "个人汇总表.xlsx"
                    lastPath = XsExport.write(ctx, name, bytes)
                    exporting = ""
                    onNotice(if (lastPath.isBlank()) "写文件失败：存储空间不足或没有权限" else "已导出汇总表")
                },
                enabled = exporting.isEmpty()
            ) { Text(if (exporting == "xlsx") "正在写…" else "导出 Excel") }

            Button(
                onClick = {
                    exporting = "zip"
                    val month = XsZip.monthTextOf(book.entries)
                    val bytes = XsZip.build(book, readImage = { XsStore.readImage(it) }, monthText = month)
                    val name = p.folderName(book.totalHours) + ".zip"
                    lastPath = XsExport.write(ctx, name, bytes)
                    exporting = ""
                    onNotice(if (lastPath.isBlank()) "写文件失败：存储空间不足或没有权限" else "已导出压缩包")
                },
                enabled = exporting.isEmpty()
            ) { Text(if (exporting == "zip") "正在打包…" else "导出压缩包") }
        }
        Spacer(Modifier.height(8.dp))
        // **一键生成示例压缩包**（2026-11-30）：用六条示例记录打一个包，
        // 结构与老师收到的那种一致，用来核对格式 / 演示给同学看。
        // **不写进自己的记录** —— 只生成文件。
        OutlinedButton(
            onClick = {
                exporting = "demo"
                val demo = book.copy(entries = XsImport.sampleEntries())
                val demoProfile = p.copy(
                    name = p.name.ifBlank { "示例同学" },
                    major = p.major.ifBlank { "材料" },
                    className = p.className.ifBlank { "2606" }
                )
                val demoBook = demo.copy(profile = demoProfile)
                val bytes = XsZip.build(demoBook, readImage = null, monthText = "示例")
                val name = "示例" + demoProfile.folderName(demoBook.totalHours) + ".zip"
                lastPath = XsExport.write(ctx, name, bytes)
                exporting = ""
                onNotice(
                    if (lastPath.isBlank()) "写文件失败：存储空间不足或没有权限"
                    else "已生成示例压缩包（6 条示例，未写进你的记录）"
                )
            },
            enabled = exporting.isEmpty()
        ) { Text(if (exporting == "demo") "正在生成…" else "生成示例压缩包") }
        if (lastPath.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            // 分享：导出过的文件直接发微信 / QQ / 邮箱（内部会先拷进 FileProvider 能借出的目录）
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val ok = XsShare.share(ctx, lastPath, XsShare.mimeOf(lastPath), "学时材料")
                        if (!ok) onNotice("没找到能接收文件的应用（或者那份文件已经不在原处了）")
                    },
                    enabled = exporting.isEmpty()
                ) { Text("分享出去") }
            }
        }
        if (lastPath.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text("导出到：", style = MaterialTheme.typography.bodySmall)
            Text(lastPath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "压缩包结构与老师收到的那种一致：根目录「专业班级 + 姓名 + 总学时 + 学时」，" +
                "下面按六大类分文件夹，每个活动一个「活动名 + 学时 + 学时」文件夹。没图的活动会放一份说明.txt。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
    }
}

/** 当前账号（与 [XsScreen] 里一致）。 */
private fun accountIdOf(ctx: Context): Long = com.haut.assistant.data.prefs.Prefs.curAccountId(ctx)

/**
 * 写文件到磁盘，返回**完整路径**；失败回空串。
 *
 * 顺序：`/sdcard/haut_assistant/学时/` → 应用外部目录 `files/学时/`。
 * 两级都会先 `mkdirs()`，并且写的是**字节**（xlsx 与 zip 都是二进制）。
 */
object XsExport {
    fun write(ctx: Context, name: String, bytes: ByteArray): String {
        val safe = XsZip.safeName(name)
        val candidates = ArrayList<File>()
        runCatching {
            candidates.add(File(Environment.getExternalStorageDirectory(), "haut_assistant/学时"))
        }
        runCatching {
            ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)?.let { candidates.add(File(it, "学时")) }
        }
        for (dir in candidates) {
            val ok = runCatching {
                if (!dir.exists()) dir.mkdirs()
                val f = File(dir, safe)
                f.outputStream().use { it.write(bytes) }
                f.length() > 0
            }.getOrDefault(false)
            if (ok) return File(dir, safe).absolutePath
        }
        return ""
    }
}

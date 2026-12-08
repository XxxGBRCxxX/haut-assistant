package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.haut.assistant.data.db.AccountEntity
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdEmpty
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 账号管理（二级页）。
 *
 * ## 这一页存在的理由
 * 一台手机用多个教务账号是常态（自己 + 帮家里老人盯课表），而**切账号**和
 * **删账号**是两件后果完全不同的事：切账号什么都不删，被切走的那份 Cookie 还热着；
 * 删账号会把密码密文、登录 Cookie 和账号记录一起抹掉。所以删除必须二次确认，
 * 而且确认文案要说清删的是哪几样东西 —— 含糊的「确定删除吗？」在这里是不能接受的。
 *
 * ## 删除时确认文案的口径
 * 文案只承诺代码真做到的事。[com.haut.assistant.data.repo.AccountRepo.delete] 现在会清
 * 加密密码、登录 Cookie、`account` 行，并在**一个事务**里清掉 course / course_section /
 * grade / info_page / grab_task 里挂在这个账号上的缓存行，最后再清按账号分份的偏好
 * （`Prefs.clearAccount`，目前只有 `sem_<accountId>` 这一个 key）。
 * 全局偏好（主题、时间规则、抢课默认参数、当前账号号）**故意不动** —— 那些是
 * 「这台手机」的属性，不是「这个账号」的，所以文案里也必须写明它们不会动。
 */
@Composable
fun AccountsScreen(vm: RootViewModel) {
    val appCtx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()

    // Flow 必须 remember 住：observeAll() 每次都返回新对象，
    // 直接写进 collectAsState 会让收集在每次重组时重启一遍。
    val flow = remember { vm.repo.accounts.observeAll() }
    val accounts by flow.collectAsState(initial = emptyList<AccountEntity>())
    val currentId = vm.ui.accountId

    var notice by remember { mutableStateOf("") }
    var noticeIsError by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<AccountEntity?>(null) }
    // 改备注名：点哪一行就把哪一行放进 renaming，输入框里预填现在的备注名
    var renaming by remember { mutableStateOf<AccountEntity?>(null) }
    var renameText by remember { mutableStateOf("") }

    GdBackPage(nav = vm.nav, title = "账号管理") { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (notice.isNotBlank()) {
                NoticeBar(text = notice, isError = noticeIsError)
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (accounts.isEmpty()) {
                    GdEmpty(
                        title = "还没有账号",
                        hint = "点下面的按钮登录你的教务账号",
                        action = {
                            Button(onClick = { vm.nav.push(Route.UnifiedLogin) }) { Text("去统一登录") }
                        }
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(accounts, key = { it.id }) { acc ->
                            AccountRow(
                                acc = acc,
                                isCurrent = acc.id == currentId,
                                onClick = {
                                    // 当前账号那一行点了不重复切：切自己会把会话重建一遍，
                                    // 白白掐掉正在跑的抢课任务，用户也看不出发生了什么。
                                    if (acc.id != currentId) {
                                        vm.switchAccount(acc.id) { ok ->
                                            if (ok) {
                                                noticeIsError = false
                                                notice = "已切换到 " + acc.label
                                            } else {
                                                noticeIsError = true
                                                notice = "切换失败：这个账号已经不在列表里了，请返回后重进这一页"
                                            }
                                        }
                                    }
                                },
                                onDelete = { pendingDelete = acc },
                                onRename = {
                                    renaming = acc
                                    renameText = acc.displayName
                                }
                            )
                        }
                    }
                }
            }

            if (accounts.isNotEmpty()) {
                Button(
                    onClick = { vm.nav.push(Route.UnifiedLogin) },
                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                ) { Text("去统一登录") }
            }
    }
    }

    val target = pendingDelete
    if (target != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除账号 " + target.label + "？") },
            text = {
                Text(
                    "会同时清掉这个账号在本机保存的加密密码、登录 Cookie，" +
                        "以及它的课表、成绩、教务信息页面、抢课任务与日志缓存，" +
                        "还有按账号存的学期设置。\n" +
                        "主题、上课时间规则、抢课默认参数这些属于这台手机的设置不会动。\n" +
                        "删除不可撤销；账号在教务系统那边当然还在，重新登录就能重新拉取。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        val wasCurrent = target.id == vm.ui.accountId
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    vm.repo.accounts.delete(appCtx, target.id)
                                }
                                // 删掉的正好是当前账号：让顶层状态跟着掉下来，
                                // 否则界面上还会顶着一个已经不存在的学号。
                                if (wasCurrent) vm.refreshAccount()
                                noticeIsError = false
                                notice = "已删除账号 " + target.label
                            } catch (e: Exception) {
                                noticeIsError = true
                                notice = "删除失败：" + (e.message ?: e.javaClass.simpleName)
                            }
                        }
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }

    // 改备注名。文案只承诺真做到的事：改的是本机 account 行的 displayName，
    // 不碰密码、Cookie、课表，也不会上传到教务系统（那边根本没有这个字段）。
    val renamingAcc = renaming
    if (renamingAcc != null) {
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("给 " + renamingAcc.studentNo + " 起个备注名") },
            text = {
                Column {
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        singleLine = true,
                        label = { Text("备注名") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "备注名只存在这台手机上：账号列表、个人主页都显示它，" +
                            "但教务系统那边没有这个字段，改不动也同步不上去。\n" +
                            "留空就显示学号。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val text = renameText.trim()
                        renaming = null
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    vm.repo.accounts.update(renamingAcc.copy(displayName = text))
                                }
                                // 改的正好是当前账号：让顶层状态跟着变，
                                // 否则个人主页顶上还顶着旧名字。
                                if (renamingAcc.id == vm.ui.accountId) vm.refreshAccount()
                                noticeIsError = false
                                notice = "备注名已改成 " + text.ifBlank { renamingAcc.studentNo }
                            } catch (e: Exception) {
                                noticeIsError = true
                                notice = "改备注名失败：" + (e.message ?: e.javaClass.simpleName)
                            }
                        }
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) { Text("取消") }
            }
        )
    }
}

/** 一次操作的结果条。常驻到下一次操作为止 —— 报错的话不该自己消失。 */
@Composable
private fun NoticeBar(text: String, isError: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

/**
 * 账号列表的一行：头像 + 名字/学号/上次登录 + 删除。
 *
 * 整行可点（切账号），右侧的删除按钮自己吃掉点击事件，不会串到切换上去。
 */
@Composable
private fun AccountRow(
    acc: AccountEntity,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AccountAvatar(acc)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = acc.displayName.ifBlank { acc.studentNo },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isCurrent) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "当前",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = "学号 " + acc.studentNo,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = AccountText.lastLoginText(acc.lastLoginAt),
                style = MaterialTheme.typography.bodySmall,
                // 「还没登录过」用警示色：这种记录是登录没成功时留下的，
                // 2026-10-13 之前还会在个人主页上冒充一个正常账号（现在登录失败会当场回滚掉）。
                color = if (acc.lastLoginAt <= 0L) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
        IconButton(onClick = onRename) {
            Icon(
                imageVector = Icons.Filled.Edit,
                contentDescription = "改 " + acc.label + " 的备注名"
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = "删除 " + acc.label,
                tint = MaterialTheme.colorScheme.error
            )
        }
    }
}

/**
 * 圆形头像。
 *
 * 有本地头像文件就交给 Coil 画；**没有、或者文件已经不在了**，就退回「色块 + 学号首字符」。
 * 那句「文件已经不在了」不是多余的小心：头像路径存在 Room 里，用户清过缓存、
 * 或换过手机恢复备份之后，路径还在但文件没了 —— 这时画一个 44dp 的空洞，
 * 整行看起来就像坏了。
 *
 * contentDescription 故意留 null：名字就在右边，头像对读屏用户是纯装饰。
 */
@Composable
private fun AccountAvatar(acc: AccountEntity) {
    val path = acc.avatarPath
    val hasImage = remember(path) { path.isNotBlank() && File(path).exists() }
    val side = 44.dp

    if (hasImage) {
        AsyncImage(
            model = File(path),
            contentDescription = null,
            modifier = Modifier.size(side).clip(CircleShape),
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier = Modifier
                .size(side)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = acc.studentNo.trim().take(1).ifBlank { "?" },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

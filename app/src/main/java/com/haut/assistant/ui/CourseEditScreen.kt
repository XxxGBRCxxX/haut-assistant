package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Weekday
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdError
import com.haut.assistant.ui.common.GdLoading
import com.haut.assistant.ui.common.GdSection
import com.haut.assistant.widget.TimetableWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 周次快捷填写用的三个值。写在常量里，免得三处按钮与文案各自写一遍写歪 */
private const val WEEKS_ALL = "1-20"
private const val WEEKS_ODD = "1-20周(单)"
private const val WEEKS_EVEN = "1-20周(双)"

/**
 * 手动加课 / 改课。[Route.CourseEdit] 的 `courseId == 0` 是新增，否则是编辑已有课程。
 *
 * ## 保存分两步：先校验，再问冲突
 * 校验不过就把每一条错误列出来（不是弹一句「保存失败」，那样用户不知道该改哪儿）。
 * 校验过了、而且这一门会和账号里已有的课占同一天的重叠节次，会先弹一次冲突清单，
 * 用户可以选「还是保存」—— 值日、答疑这类真的要占同一时段的安排是存在的，
 * 这里拦的是「没注意到」，不是「不许这么做」。
 *
 * ## 编辑已有课程时保留了什么
 * 表单上没有的东西（自定义时间覆盖、提醒开关、颜色、教务的课程代码、学期、是不是本地课）
 * 一律原样保留，见 [CourseForm.applyTo]。只有用户在这张表单上真的改过的字段才会被写回去。
 */
@Composable
fun CourseEditScreen(vm: RootViewModel, r: Route.CourseEdit) {
    val nav = vm.nav
    val ctx = LocalContext.current
    val isNew = r.courseId == 0L

    var form by remember(r.courseId) { mutableStateOf(CourseForm.Form()) }
    var base by remember(r.courseId) { mutableStateOf<Course?>(null) }
    var loaded by remember(r.courseId) { mutableStateOf(isNew) }
    var loadError by remember(r.courseId) { mutableStateOf("") }
    var errors by remember(r.courseId) { mutableStateOf(emptyList<String>()) }
    var clashList by remember(r.courseId) { mutableStateOf(emptyList<CourseForm.Clash>()) }
    var openRow by remember(r.courseId) { mutableStateOf(-1) }
    var askDelete by remember(r.courseId) { mutableStateOf(false) }
    var saving by remember(r.courseId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(r.courseId) {
        if (isNew) return@LaunchedEffect
        val acc = vm.ui.accountId
        if (acc <= 0L) {
            loadError = "当前没有账号，读不出这门课：先在「更多 → 账号」里登录或添加账号"
            loaded = true
            return@LaunchedEffect
        }
        val c = withContext(Dispatchers.IO) { vm.repo.timetable.course(acc, r.courseId) }
        if (c == null) {
            loadError = "没有找到这门课（编号 ${r.courseId}）：它可能已经被删掉了"
        } else {
            base = c
            form = CourseForm.toForm(c)
        }
        loaded = true
    }

    // forced = true 表示用户已经在冲突弹窗里选了「还是保存」，这次跳过冲突检查
    val save: (Boolean) -> Unit = { forced ->
        scope.launch {
            val errs = CourseForm.validate(
                name = form.name,
                teacher = form.teacher,
                credit = form.credit,
                weeksRaw = form.weeksRaw,
                sections = form.sections
            ).toMutableList()
            val acc = vm.ui.accountId
            if (acc <= 0L) {
                errs.add(0, "当前没有账号：这门课不知道该挂在谁名下，先登录或添加账号")
            }
            errors = errs
            if (errs.isEmpty()) {
                val old = base
                val course = if (old != null) {
                    CourseForm.applyTo(old, form)
                } else {
                    CourseForm.toCourse(
                        id = 0L,
                        accountId = acc,
                        name = form.name,
                        teacher = form.teacher,
                        credit = form.credit,
                        weeksRaw = form.weeksRaw,
                        sections = form.sections,
                        note = form.note,
                        semester = vm.ui.semester,
                        isLocal = true
                    )
                }
                if (!forced) {
                    val found = withContext(Dispatchers.IO) {
                        CourseForm.clashes(vm.repo.timetable.courses(acc), course)
                    }
                    if (found.isNotEmpty()) {
                        clashList = found
                        return@launch
                    }
                }
                saving = true
                withContext(Dispatchers.IO) { vm.repo.timetable.upsert(course, acc) }
                saving = false
                // 课上完改完就存下来了，桌面小组件要立刻跟着变；
                // 桌面上没有小组件时这一步什么都不做。
                TimetableWidget.refreshQuietly(ctx)
                nav.back()
            }
        }
    }

    GdBackPage(
        nav = nav,
        title = if (isNew) "添加课程" else "编辑课程",
        actions = {
            TextButton(onClick = { save(false) }, enabled = !saving) { Text("保存") }
        }
    ) { pad ->
        com.haut.assistant.ui.common.PageScrollHost("编辑课程") {
            when {
                !loaded -> Box(Modifier.fillMaxWidth().padding(pad)) { GdLoading("正在读取这门课") }

                loadError.isNotEmpty() -> Box(Modifier.fillMaxWidth().padding(pad)) { GdError(loadError) }

                else -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(pad)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    if (errors.isNotEmpty()) {
                        GdSection("还不能保存")
                        for (e in errors) {
                            Text(
                                text = "· ${e}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }

                    GdSection("课程信息")
                    OutlinedTextField(
                        value = form.name,
                        onValueChange = { form = form.copy(name = it) },
                        label = { Text("课程名（必填）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = form.teacher,
                        onValueChange = { form = form.copy(teacher = it) },
                        label = { Text("任课教师") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = form.credit,
                        onValueChange = { form = form.copy(credit = it) },
                        label = { Text("学分（如 2 或 2.5）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = form.note,
                        onValueChange = { form = form.copy(note = it) },
                        label = { Text("备注") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    GdSection("上课时间")
                    form.sections.forEachIndexed { index, sec ->
                        SectionRow(
                            index = index,
                            section = sec,
                            expanded = openRow == index,
                            onExpandedChange = { open -> openRow = if (open) index else -1 },
                            onChange = { next ->
                                form = form.copy(
                                    sections = form.sections.mapIndexed { i, s -> if (i == index) next else s }
                                )
                            },
                            onDelete = {
                                openRow = -1
                                form = form.copy(
                                    sections = form.sections.filterIndexed { i, _ -> i != index }
                                )
                            }
                        )
                    }
                    OutlinedButton(
                        onClick = { form = form.copy(sections = form.sections + CourseForm.nextSection(form.sections)) }
                    ) { Text("添加一段") }

                    GdSection("周次")
                    OutlinedTextField(
                        value = form.weeksRaw,
                        onValueChange = { form = form.copy(weeksRaw = it) },
                        label = { Text("第几周上课（如 1-16周、1-8,10-16）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = CourseForm.weeksSummary(form.weeksRaw),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (WeekParser.parse(form.weeksRaw).ok) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { form = form.copy(weeksRaw = WEEKS_ALL) }) {
                            Text("全学期 1-20")
                        }
                        OutlinedButton(onClick = { form = form.copy(weeksRaw = WEEKS_ODD) }) { Text("单周") }
                        OutlinedButton(onClick = { form = form.copy(weeksRaw = WEEKS_EVEN) }) { Text("双周") }
                    }

                    if (!isNew && base != null) {
                        Spacer(Modifier.height(28.dp))
                        OutlinedButton(
                            onClick = { askDelete = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("删除这门课") }
                    }
                }
        }
        }
    }

    if (askDelete) {
        val local = base?.isLocal == true
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("删除这门课") },
            text = {
                Text(
                    if (local) {
                        "「${form.name}」删掉之后课表上就没有它了，本地不会留备份。"
                    } else {
                        "「${form.name}」是从教务拉回来的：删掉之后课表上就没有它了，" +
                            "但下次重新拉取教务课表时它还会回来。"
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askDelete = false
                    scope.launch {
                        withContext(Dispatchers.IO) { vm.repo.timetable.delete(r.courseId) }
                        TimetableWidget.refreshQuietly(ctx)
                        nav.back()
                    }
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { askDelete = false }) { Text("取消") }
            }
        )
    }

    if (clashList.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { clashList = emptyList() },
            title = { Text("这个时段已经有课了") },
            text = {
                Column {
                    Text("继续保存的话，课表上这两门课会叠在一起。")
                    Spacer(Modifier.height(8.dp))
                    for (c in clashList) {
                        Text(
                            text = "· ${CourseForm.clashLabel(c)}",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clashList = emptyList()
                    save(true)
                }) { Text("还是保存") }
            },
            dismissButton = {
                TextButton(onClick = { clashList = emptyList() }) { Text("返回修改") }
            }
        )
    }
}

/**
 * 分段编辑里的一行：星期几下拉 + 起始/结束节次 + 教室 + 删除。
 *
 * `expanded` 由外面拿一个「哪一行开着」的下标管着，而不是每行各自 `remember` ——
 * 删掉中间一行之后按下标复用的状态会串到别的行上（列表里 `remember` 是按位置缓存的）。
 */
@Composable
private fun SectionRow(
    index: Int,
    section: CourseForm.SectionInput,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onChange: (CourseForm.SectionInput) -> Unit,
    onDelete: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("第 ${index + 1} 段", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onDelete,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text("删除") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                OutlinedButton(onClick = { onExpandedChange(true) }) {
                    Text(CourseForm.dayLabel(section.day))
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
                    Weekday.WEEK.forEach { w ->
                        DropdownMenuItem(
                            text = { Text(w.label) },
                            onClick = {
                                onChange(section.copy(day = w.num))
                                onExpandedChange(false)
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = section.startPeriodText,
                onValueChange = { onChange(section.copy(startPeriodText = it)) },
                label = { Text("起始节") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = section.endPeriodText,
                onValueChange = { onChange(section.copy(endPeriodText = it)) },
                label = { Text("结束节") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = section.room,
            onValueChange = { onChange(section.copy(room = it)) },
            label = { Text("教室") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

package com.attendance.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.attendance.shared.AttendanceMarks
import com.attendance.shared.AttendanceRules
import com.attendance.shared.AttendanceStatus
import com.attendance.shared.ArchivedLesson
import com.attendance.shared.DemoData
import com.attendance.shared.Lesson
import com.attendance.shared.Role
import com.attendance.shared.RolePermissions
import java.io.File
import java.time.LocalDate

@Composable
fun AttendanceTab(
    role: Role,
    curatorName: String = DemoData.defaultUserName(Role.CURATOR),
    onLessonClosed: (ArchivedLesson) -> Unit = {},
) {
    val store = AppSettings.journal
    val groupId = store.currentGroup
    val students = remember(groupId) { store.loadStudents(groupId) }
    var subject by remember { mutableStateOf(DemoData.DEFAULT_SUBJECT) }
    var dateText by remember { mutableStateOf(LocalDate.now().toString()) }
    var saveMsg by remember { mutableStateOf("") }
    val date = remember(dateText) { runCatching { LocalDate.parse(dateText.trim()) }.getOrNull() }
    val lesson = remember(subject, date) {
        date?.let { Lesson(Lesson.makeId(groupId, subject, it), groupId, subject, it) }
    }
    var storedMarks by remember { mutableStateOf<List<AttendanceMarks>>(emptyList()) }
    var closed by remember { mutableStateOf(false) }
    var confirmClose by remember { mutableStateOf(false) }

    LaunchedEffect(lesson?.id) {
        if (lesson != null) {
            storedMarks = store.loadMarks(lesson, students)
            closed = store.isLessonClosed(lesson.id)
        } else {
            storedMarks = emptyList()
            closed = false
        }
        saveMsg = ""
    }

    // Полный список отметок по каждому студенту (несохранённые — без отметок).
    val marks = remember(storedMarks, students) {
        students.map { student ->
            storedMarks.firstOrNull { it.studentId == student.id } ?: AttendanceMarks(student.id)
        }
    }
    val presentCount = marks.count { it.effective == AttendanceStatus.PRESENT }
    val decision = remember(marks) { AttendanceRules.canClose(marks) }
    val conflicts = remember(marks) { AttendanceRules.conflicts(marks) }
    val unfilled = remember(marks) { AttendanceRules.unfilledByHeadman(marks) }

    fun save(updated: List<AttendanceMarks>) {
        storedMarks = updated
        if (lesson != null) store.saveMarks(lesson, updated)
    }

    fun updateMark(studentId: String, transform: (AttendanceMarks) -> AttendanceMarks) {
        if (closed) return
        val updated = marks.map { m -> if (m.studentId == studentId) transform(m) else m }
        save(updated)
        saveMsg = ""
    }

    fun performClose() {
        val l = lesson ?: return
        val archived = store.closeLesson(l, marks, curatorName.ifBlank { DemoData.defaultUserName(Role.CURATOR) })
        if (archived != null) {
            closed = true
            onLessonClosed(archived)
            saveMsg = "✓ Занятие закрыто и добавлено в архив"
        } else {
            saveMsg = "Нельзя закрыть: есть неразрешённые расхождения"
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Журнал посещаемости · ${role.displayName}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            AssistChip(onClick = {}, label = { Text("Присут: $presentCount / ${students.size}") })
        }
        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = subject, onValueChange = { subject = it; saveMsg = "" },
                label = { Text("Предмет") }, modifier = Modifier.width(240.dp), singleLine = true,
            )
            OutlinedTextField(
                value = dateText, onValueChange = { dateText = it; saveMsg = "" },
                label = { Text("Дата (ГГГГ-ММ-ДД)") }, modifier = Modifier.width(190.dp),
                singleLine = true, isError = date == null,
            )
        }
        if (date == null) {
            Text(
                "Неверная дата — нужен формат ГГГГ-ММ-ДД",
                color = MaterialTheme.colorScheme.error, fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (closed) {
            Spacer(Modifier.height(8.dp))
            Surface(color = MaterialTheme.colorScheme.primaryContainer) {
                Text(
                    "Занятие закрыто и отправлено в архив",
                    Modifier.fillMaxWidth().padding(10.dp), fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (RolePermissions.canResolveConflicts(role) && !closed && conflicts.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Surface(color = MaterialTheme.colorScheme.errorContainer) {
                Text(
                    "Расхождений: ${conflicts.size} — разрешите каждую строку",
                    Modifier.fillMaxWidth().padding(10.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.Bold,
                )
            }
        }
        if (RolePermissions.canResolveConflicts(role) && !closed && unfilled.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "${unfilled.size} студ. без отметки старосты",
                color = Color(0xFFB7791F), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        if (RolePermissions.canMarkAllPresent(role) && !closed) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                save(marks.map { it.copy(headman = AttendanceStatus.PRESENT) })
                saveMsg = "✓ Все отмечены как присутствующие"
            }) { Text("Отметить всех присутствующими") }
        }
        Spacer(Modifier.height(12.dp))

        Surface(color = MaterialTheme.colorScheme.primaryContainer) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("#", Modifier.width(32.dp), fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 13.sp)
                Text("Студент", Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("Отметка (${role.displayName})", fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 12.sp)
            }
        }
        HorizontalDivider()

        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(students) { idx, student ->
                val mark = marks.firstOrNull { it.studentId == student.id } ?: AttendanceMarks(student.id)
                val selected = when (role) {
                    Role.HEADMAN -> mark.headman
                    Role.TEACHER -> mark.teacher
                    Role.CURATOR -> mark.curator
                    else -> mark.effective
                }
                val editable = !closed && RolePermissions.canEditJournal(role)

                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${idx + 1}", Modifier.width(32.dp), fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(1f)) {
                            Text(student.fullName, fontSize = 14.sp)
                            Text(
                                "Итог: ${mark.effective.label}" + if (mark.hasConflict) " · расхождение" else "",
                                fontSize = 11.sp,
                                color = if (mark.hasConflict) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AttendanceStatus.entries.forEach { status ->
                            val chipColor = when (status) {
                                AttendanceStatus.PRESENT -> Color(0xFF388E3C)
                                AttendanceStatus.EXCUSED -> Color(0xFFFFA000)
                                AttendanceStatus.UNEXCUSED -> Color(0xFFD32F2F)
                            }
                            FilterChip(
                                selected = selected == status,
                                enabled = editable,
                                onClick = {
                                    updateMark(student.id) { current ->
                                        when (role) {
                                            Role.HEADMAN -> current.copy(headman = status)
                                            Role.TEACHER -> current.copy(teacher = status)
                                            Role.CURATOR -> current.copy(curator = status)
                                            else -> current
                                        }
                                    }
                                },
                                label = { Text(status.short, fontSize = 11.sp) },
                                modifier = Modifier.width(84.dp).padding(horizontal = 2.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = chipColor.copy(alpha = 0.2f),
                                    selectedLabelColor = chipColor,
                                ),
                            )
                        }
                    }
                    if (RolePermissions.canResolveConflicts(role) && !closed && mark.hasConflict) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 44.dp, end = 12.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("Староста: ${mark.headman?.short ?: "—"}", fontSize = 12.sp)
                            TextButton(onClick = {
                                updateMark(student.id) { m -> AttendanceRules.acceptHeadman(m) }
                            }) { Text("Принять") }
                            Text("Учитель: ${mark.teacher?.short ?: "—"}", fontSize = 12.sp)
                            TextButton(onClick = {
                                updateMark(student.id) { m -> AttendanceRules.acceptTeacher(m) }
                            }) { Text("Принять") }
                        }
                    }
                }
                HorizontalDivider()
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                runCatching {
                    val l = lesson ?: error("Сначала укажите корректную дату")
                    val dir = File(System.getProperty("user.home"), "AttendanceJournal").also { it.mkdirs() }
                    val file = File(dir, "journal_${l.date}_${l.subject.replace(" ", "_")}.csv")
                    file.writeText(AttendanceRules.lessonCsv(l, students, marks), Charsets.UTF_8)
                    saveMsg = "✓ ${file.absolutePath}"
                }.onFailure { saveMsg = "Ошибка: ${it.message}" }
            }) { Text("Сохранить") }

            OutlinedButton(onClick = {
                runCatching {
                    val l = lesson ?: error("Сначала укажите корректную дату")
                    val chooser = javax.swing.JFileChooser()
                    chooser.dialogTitle = "Экспорт CSV"
                    chooser.selectedFile = File("attendance_${l.date}.csv")
                    if (chooser.showSaveDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                        val f = chooser.selectedFile.let {
                            if (!it.name.endsWith(".csv")) File(it.absolutePath + ".csv") else it
                        }
                        f.writeText(AttendanceRules.lessonCsv(l, students, marks), Charsets.UTF_8)
                        saveMsg = "✓ Экспортировано"
                    }
                }.onFailure { saveMsg = "Ошибка: ${it.message}" }
            }) { Text("Экспорт CSV") }

            if (RolePermissions.canCloseLesson(role)) {
                Button(
                    onClick = { if (lesson != null && decision.allowed) confirmClose = true },
                    enabled = lesson != null && !closed && decision.allowed,
                ) { Text(if (closed) "Занятие закрыто" else "Закрыть занятие") }
            }

            if (saveMsg.isNotEmpty()) {
                Text(
                    saveMsg, fontSize = 12.sp,
                    color = if (saveMsg.startsWith("✓")) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    if (confirmClose) {
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text("Закрыть занятие?") },
            text = { Text("Действие необратимо. Дата: ${lesson?.date}") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClose = false
                    performClose()
                }) { Text("Да, закрыть") }
            },
            dismissButton = { TextButton(onClick = { confirmClose = false }) { Text("Отмена") } },
        )
    }
}

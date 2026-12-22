package com.attendance.app.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.attendance.app.data.NativeAttendanceStore
import com.attendance.shared.AppTab
import com.attendance.shared.AttendanceMarks
import com.attendance.shared.AttendanceRules
import com.attendance.shared.AttendanceStatus
import com.attendance.shared.ArchivedLesson
import com.attendance.shared.AuthClient
import com.attendance.shared.AuthUser
import com.attendance.shared.DemoData
import com.attendance.shared.ExpelledStudent
import com.attendance.shared.JournalStore
import com.attendance.shared.Lesson
import com.attendance.shared.RequestStatus
import com.attendance.shared.Role
import com.attendance.shared.RolePermissions
import com.attendance.shared.Student
import com.attendance.shared.tabsFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private fun statusColor(status: AttendanceStatus): Color = when (status) {
    AttendanceStatus.PRESENT -> Color(0xFF2E8B57)
    AttendanceStatus.EXCUSED -> Color(0xFFB7791F)
    AttendanceStatus.UNEXCUSED -> Color(0xFFC2413B)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendanceScreen(role: Role, userName: String, store: NativeAttendanceStore, onLogout: () -> Unit) {
    val journal = store.journal
    val tabs = remember(role) { tabsFor(role) }
    var selectedTab by remember(role) { mutableStateOf(0) }
    var notice by remember { mutableStateOf<String?>(null) }
    var archiveVersion by remember { mutableStateOf(0) }
    val archive = remember(archiveVersion) { journal.loadArchive() }
    LaunchedEffect(Unit) { journal.cleanupExpired() }

    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text("Журнал посещаемости", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${role.displayName} · ${userName.ifBlank { DemoData.defaultUserName(role) }}",
                        fontSize = 12.sp,
                    )
                }
            },
            actions = { IconButton(onClick = onLogout) { Icon(Icons.Default.Logout, "Выйти") } },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 8.dp) {
                tabs.forEachIndexed { index, tab ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(tab.label, fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Normal) },
                    )
                }
            }
            notice?.let { message ->
                AssistChip(
                    onClick = { notice = null }, label = { Text(message) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            when (tabs.getOrNull(selectedTab)) {
                AppTab.JOURNAL -> JournalView(role, userName, journal, onLessonClosed = { archiveVersion++ })
                AppTab.STATISTICS -> StatisticsView(role, userName, journal)
                AppTab.STUDENTS -> StudentsView(journal)
                AppTab.MANAGEMENT -> ManagementView(role, journal)
                AppTab.ARCHIVE -> ArchiveView(archive)
                AppTab.REQUESTS -> RequestsView(role, journal) { notice = it }
                AppTab.SETTINGS -> AndroidSettingsScreen(journal, role, userName)
                null -> {}
            }
        }
    }
}

@Composable
private fun JournalView(role: Role, userName: String, journal: JournalStore, onLessonClosed: () -> Unit) {
    val groupId = journal.currentGroup
    val students = remember(groupId) { journal.loadStudents(groupId) }
    var subject by remember { mutableStateOf(DemoData.DEFAULT_SUBJECT) }
    var dateText by remember { mutableStateOf(LocalDate.now().toString()) }
    val date = remember(dateText) { runCatching { LocalDate.parse(dateText.trim()) }.getOrNull() }
    val lesson = remember(subject, date, groupId) {
        date?.let { Lesson(Lesson.makeId(groupId, subject, it), groupId, subject, it) }
    }
    var storedMarks by remember { mutableStateOf<List<AttendanceMarks>>(emptyList()) }
    var closed by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmClose by remember { mutableStateOf(false) }

    LaunchedEffect(lesson?.id) {
        if (lesson != null) {
            storedMarks = journal.loadMarks(lesson, students)
            closed = journal.isLessonClosed(lesson.id)
        } else {
            storedMarks = emptyList()
            closed = false
        }
        message = null
    }

    val marks = remember(storedMarks, students) {
        students.map { student ->
            storedMarks.firstOrNull { it.studentId == student.id } ?: AttendanceMarks(student.id)
        }
    }
    val decision = remember(marks) { AttendanceRules.canClose(marks) }
    val conflicts = remember(marks) { AttendanceRules.conflicts(marks) }
    val unfilled = remember(marks) { AttendanceRules.unfilledByHeadman(marks) }
    val ctx = LocalContext.current
    val exportCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            val l = lesson
            if (l == null) {
                message = "Сначала укажите корректную дату"
            } else {
                runCatching {
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(AttendanceRules.lessonCsv(l, students, marks).toByteArray(Charsets.UTF_8))
                    }
                    message = "CSV сохранён"
                }.onFailure { message = "Ошибка: ${it.message}" }
            }
        }
    }

    fun save(updated: List<AttendanceMarks>) {
        storedMarks = updated
        if (lesson != null) journal.saveMarks(lesson, updated)
    }

    fun updateMark(studentId: String, transform: (AttendanceMarks) -> AttendanceMarks) {
        if (closed) return
        save(marks.map { m -> if (m.studentId == studentId) transform(m) else m })
        message = null
    }

    fun performClose() {
        val l = lesson ?: return
        val archived = journal.closeLesson(
            l, marks,
            userName.ifBlank { DemoData.defaultUserName(Role.CURATOR) },
        )
        if (archived != null) {
            closed = true
            onLessonClosed()
            message = "Занятие закрыто и отправлено в архив"
        } else {
            message = "Нельзя закрыть: есть неразрешённые расхождения"
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                subject, { subject = it; message = null },
                label = { Text("Предмет") }, modifier = Modifier.weight(1f), singleLine = true,
            )
            OutlinedTextField(
                dateText, { dateText = it; message = null },
                label = { Text("Дата") }, modifier = Modifier.width(150.dp),
                singleLine = true, isError = date == null,
            )
        }
        if (date == null) {
            Text(
                "Неверная дата — нужен формат ГГГГ-ММ-ДД",
                color = MaterialTheme.colorScheme.error, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        if (closed) {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Text(
                    "Занятие закрыто и отправлено в архив",
                    Modifier.padding(12.dp), fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (RolePermissions.canResolveConflicts(role) && !closed && conflicts.isNotEmpty()) {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Text(
                    "Расхождений: ${conflicts.size} — разрешите каждую строку",
                    Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.Bold,
                )
            }
        }
        if (RolePermissions.canResolveConflicts(role) && !closed && unfilled.isNotEmpty()) {
            Text(
                "${unfilled.size} студ. без отметки старосты",
                color = Color(0xFFB7791F), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(groupId, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(
                "${marks.count { it.effective == AttendanceStatus.PRESENT }} / ${students.size} присутствуют",
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (RolePermissions.canMarkAllPresent(role) && !closed && lesson != null) {
            OutlinedButton(
                onClick = {
                    save(marks.map { it.copy(headman = AttendanceStatus.PRESENT) })
                    message = "Все отмечены как присутствующие"
                },
                modifier = Modifier.padding(horizontal = 16.dp),
            ) { Text("Отметить всех присутствующими") }
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(students, key = { it.id }) { student ->
                val mark = marks.firstOrNull { it.studentId == student.id } ?: AttendanceMarks(student.id)
                StudentAttendanceRow(
                    student = student,
                    mark = mark,
                    role = role,
                    closed = closed,
                    onMark = { status ->
                        updateMark(student.id) { current ->
                            when (role) {
                                Role.HEADMAN -> current.copy(headman = status)
                                Role.TEACHER -> current.copy(teacher = status)
                                Role.CURATOR -> current.copy(curator = status)
                                else -> current
                            }
                        }
                    },
                    onAcceptHeadman = { updateMark(student.id) { m -> AttendanceRules.acceptHeadman(m) } },
                    onAcceptTeacher = { updateMark(student.id) { m -> AttendanceRules.acceptTeacher(m) } },
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (RolePermissions.canCloseLesson(role)) {
                Button(
                    onClick = { if (lesson != null && decision.allowed) confirmClose = true },
                    enabled = lesson != null && !closed && decision.allowed,
                    modifier = Modifier.weight(1f),
                ) { Text(if (closed) "Занятие закрыто" else "Закрыть занятие") }
            } else if (role != Role.STUDENT) {
                Button(
                    onClick = { message = "Изменения сохранены локально" },
                    enabled = !closed && lesson != null,
                    modifier = Modifier.weight(1f),
                ) { Text("Сохранить") }
            }
            if (role != Role.STUDENT && lesson != null) {
                OutlinedButton(onClick = { exportCsv.launch("journal_${lesson.date}.csv") }) { Text("CSV") }
            }
            message?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary) }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudentAttendanceRow(
    student: Student,
    mark: AttendanceMarks,
    role: Role,
    closed: Boolean,
    onMark: (AttendanceStatus) -> Unit,
    onAcceptHeadman: () -> Unit,
    onAcceptTeacher: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = when (role) {
        Role.HEADMAN -> mark.headman
        Role.TEACHER -> mark.teacher
        Role.CURATOR -> mark.curator
        else -> mark.effective
    }
    val editable = !closed && RolePermissions.canEditJournal(role)
    val effectiveColor = statusColor(mark.effective)

    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (mark.hasConflict && !closed) MaterialTheme.colorScheme.errorContainer.copy(alpha = .35f)
            else MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(effectiveColor.copy(alpha = .14f)),
                    contentAlignment = Alignment.Center,
                ) { Text(student.fullName.first().toString(), color = effectiveColor, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(student.fullName, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${student.groupId} · итог: ${mark.effective.label}" +
                            if (mark.hasConflict) " · расхождение" else "",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (editable) Box {
                    AssistChip(
                        onClick = { expanded = true },
                        label = { Text(selected?.short ?: "—") },
                        leadingIcon = { Icon(Icons.Default.Edit, "Изменить", Modifier.size(16.dp)) },
                    )
                    DropdownMenu(expanded, { expanded = false }) {
                        AttendanceStatus.entries.forEach { status ->
                            DropdownMenuItem(
                                text = { Text(status.label) },
                                onClick = { onMark(status); expanded = false },
                            )
                        }
                    }
                } else {
                    Text(mark.effective.label, color = effectiveColor, fontWeight = FontWeight.Bold)
                }
            }
            if (RolePermissions.canResolveConflicts(role) && !closed && mark.hasConflict) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Староста: ${mark.headman?.short ?: "—"}", Modifier.weight(1f), fontSize = 12.sp)
                    TextButton(onClick = onAcceptHeadman) { Text("Принять") }
                    Text("Учитель: ${mark.teacher?.short ?: "—"}", Modifier.weight(1f), fontSize = 12.sp)
                    TextButton(onClick = onAcceptTeacher) { Text("Принять") }
                }
            }
        }
    }
}

@Composable
private fun StatisticsView(role: Role, userName: String, journal: JournalStore) {
    val groupId = journal.currentGroup
    val allStats = remember(groupId) {
        val students = journal.loadStudents(groupId)
        journal.statisticsFor(groupId, students)
    }
    val stats = remember(allStats, role, userName) {
        if (role == Role.STUDENT) {
            allStats.filter { it.studentName.equals(userName, ignoreCase = true) }.ifEmpty { allStats.take(1) }
        } else allStats
    }
    val present = stats.sumOf { it.present }
    val excused = stats.sumOf { it.absentExcused }
    val unexcused = stats.sumOf { it.absentUnexcused }
    val avg = if (stats.isEmpty()) 0 else stats.sumOf { it.attendancePercent } / stats.size
    val percent = if (avg == 0) 0f else avg / 100f

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Статистика посещаемости", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Присутствуют", present, Color(0xFF2E8B57), Modifier.weight(1f))
                StatCard("Уважительная", excused, Color(0xFFB7791F), Modifier.weight(1f))
                StatCard("Неуважительная", unexcused, Color(0xFFC2413B), Modifier.weight(1f))
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text(if (role == Role.STUDENT) "Моя посещаемость" else "Посещаемость группы",
                        fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator({ percent }, Modifier.fillMaxWidth(), color = Color(0xFF2E8B57))
                    Text("$avg% · порог 75%", Modifier.padding(top = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        items(stats, key = { it.studentId }) { stat ->
            ListItem(
                headlineContent = { Text(stat.studentName) },
                supportingContent = {
                    Text(
                        "${stat.absentUnexcused} неув. · ${stat.absentExcused} уваж. · риск: ${stat.risk.name}"
                    )
                },
                trailingContent = {
                    Text(
                        "${stat.attendancePercent}%",
                        color = if (stat.isAtRisk) Color(0xFFE53935) else Color(0xFF43A047),
                        fontWeight = FontWeight.Bold,
                    )
                },
            )
        }
    }
}

@Composable
private fun StatCard(label: String, value: Int, color: Color, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(value.toString(), color = color, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(label, fontSize = 11.sp)
        }
    }
}

@Composable
private fun StudentsView(journal: JournalStore) {
    val groupId = journal.currentGroup
    var students by remember(groupId) { mutableStateOf(journal.loadStudents(groupId)) }
    var expelled by remember { mutableStateOf(journal.loadExpelled()) }
    var newName by remember { mutableStateOf("") }
    var expelTarget by remember { mutableStateOf<Student?>(null) }
    var restoreTarget by remember { mutableStateOf<ExpelledStudent?>(null) }

    fun refresh() {
        students = journal.loadStudents(groupId)
        expelled = journal.loadExpelled()
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Список студентов", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                "Активных: ${students.size} · отчисленных: ${expelled.size}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                newName, { newName = it },
                label = { Text("Фамилия Имя") }, modifier = Modifier.weight(1f), singleLine = true,
            )
            Button(onClick = {
                if (newName.isNotBlank()) {
                    val next = (students.maxOfOrNull { it.id.removePrefix("s").toIntOrNull() ?: 0 } ?: 0) + 1
                    journal.saveStudents(
                        groupId,
                        students + Student("s$next", newName.trim(), groupId),
                    )
                    newName = ""
                    refresh()
                }
            }) { Text("Добавить") }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(students, key = { it.id }) { student ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(student.fullName, Modifier.weight(1f))
                        if (student.isHeadman) {
                            AssistChip(onClick = {}, label = { Text("Староста", fontSize = 11.sp) })
                        }
                        TextButton(onClick = { expelTarget = student }) { Text("Отчислить") }
                    }
                }
            }
            if (expelled.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Text("Отчисленные", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                items(expelled, key = { it.studentId }) { ex ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(ex.fullName, fontWeight = FontWeight.Medium)
                                Text(
                                    "${ex.groupId} · отчислен ${ex.expelledOn} · хранить до ${ex.keepUntil}",
                                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { restoreTarget = ex }) { Text("Восстановить") }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Данные отчисленных хранятся ${journal.retentionDays} дн. — срок меняется в Настройках.",
            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    expelTarget?.let { student ->
        AlertDialog(
            onDismissRequest = { expelTarget = null },
            title = { Text("Отчислить студента?") },
            text = { Text("«${student.fullName}» будет переведён в отчисленные на ${journal.retentionDays} дн.") },
            confirmButton = {
                TextButton(onClick = {
                    journal.expelStudent(student.id, groupId, journal.retentionDays)
                    expelTarget = null
                    refresh()
                }) { Text("Отчислить", color = Color(0xFFD32F2F)) }
            },
            dismissButton = { TextButton(onClick = { expelTarget = null }) { Text("Отмена") } },
        )
    }
    restoreTarget?.let { ex ->
        AlertDialog(
            onDismissRequest = { restoreTarget = null },
            title = { Text("Восстановить студента?") },
            text = { Text("«${ex.fullName}» вернётся в группу ${ex.groupId}.") },
            confirmButton = {
                TextButton(onClick = {
                    journal.restoreStudent(ex.studentId)
                    restoreTarget = null
                    refresh()
                }) { Text("Восстановить") }
            },
            dismissButton = { TextButton(onClick = { restoreTarget = null }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun ManagementView(role: Role, journal: JournalStore) {
    val groupId = journal.currentGroup
    var refresh by remember { mutableStateOf(0) }
    val teachers = remember(refresh, groupId) { journal.loadTeachers() }
    val assigned = remember(refresh, groupId) { journal.loadGroupTeachers(groupId) }
    val curators = remember(refresh, groupId) { journal.loadCurators() }
    val assignedCurators = remember(refresh, groupId) {
        curators.filter { journal.loadCuratorGroups(it).contains(groupId) }
    }
    val availableTeachers = teachers.filter { t -> assigned.none { it.equals(t, ignoreCase = true) } }
    val availableCurators = curators.filter { it !in assignedCurators }
    var newTeacher by remember { mutableStateOf("") }
    var newGroup by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Состав группы $groupId", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Группа выбирается в Настройках" +
                if (RolePermissions.canManageGroups(role)) " · директор может создавать новые группы" else "",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp,
        )
        Spacer(Modifier.height(10.dp))

        if (RolePermissions.canManageGroups(role)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    newGroup, { newGroup = it; message = null },
                    label = { Text("Новая группа (напр. ИС-24)") },
                    modifier = Modifier.weight(1f), singleLine = true,
                )
                Button(onClick = {
                    val name = newGroup.trim()
                    if (journal.createGroup(name)) {
                        journal.currentGroup = name
                        newGroup = ""
                        refresh++
                        message = "Группа $name создана"
                    } else {
                        message = "Пустое имя или группа уже существует"
                    }
                }) { Text("Создать") }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (RolePermissions.canAssignTeachers(role)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    newTeacher, { newTeacher = it; message = null },
                    label = { Text("Новый преподаватель") },
                    modifier = Modifier.weight(1f), singleLine = true,
                )
                Button(onClick = {
                    if (journal.addTeacher(newTeacher)) {
                        newTeacher = ""
                        refresh++
                        message = "Преподаватель добавлен в список"
                    } else {
                        message = "Имя пустое или уже есть в списке"
                    }
                }) { Text("Добавить") }
            }
        }
        message?.let {
            Text(it, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(10.dp))

        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (RolePermissions.canManageCurators(role)) {
                item { Text("Кураторы группы", fontWeight = FontWeight.SemiBold) }
                if (assignedCurators.isEmpty()) {
                    item { Text("Кураторы не назначены", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(assignedCurators, key = { it }) { curator ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(curator, Modifier.weight(1f))
                            TextButton(onClick = {
                                journal.removeCuratorFromGroup(curator, groupId)
                                refresh++
                                message = "Куратор снят с группы"
                            }) { Text("Снять") }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(8.dp))
                    Text("Доступные кураторы", fontWeight = FontWeight.SemiBold)
                }
                if (availableCurators.isEmpty()) {
                    item { Text("Все кураторы уже назначены", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(availableCurators, key = { it }) { curator ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(curator, Modifier.weight(1f))
                            TextButton(onClick = {
                                journal.assignCuratorToGroup(curator, groupId)
                                refresh++
                                message = "Куратор назначен на группу"
                            }) { Text("Назначить") }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(8.dp))
                Text("Преподаватели группы", fontWeight = FontWeight.SemiBold)
            }
            if (assigned.isEmpty()) {
                item { Text("Преподаватели не назначены", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(assigned, key = { it }) { teacher ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(teacher, Modifier.weight(1f))
                        TextButton(onClick = {
                            journal.removeTeacherFromGroup(groupId, teacher)
                            refresh++
                        }) { Text("Убрать") }
                    }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                Text("Доступные преподаватели", fontWeight = FontWeight.SemiBold)
            }
            if (availableTeachers.isEmpty()) {
                item { Text("Все преподаватели уже назначены", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(availableTeachers, key = { it }) { teacher ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(teacher, Modifier.weight(1f))
                        TextButton(onClick = {
                            journal.assignTeacherToGroup(groupId, teacher)
                            refresh++
                        }) { Text("Назначить") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchiveView(archive: List<ArchivedLesson>) {
    var filter by remember { mutableStateOf<String?>(null) }
    val subjects = remember(archive) { archive.map { it.subject }.distinct().sorted() }
    val visible = archive.filter { filter == null || it.subject == filter }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Архив занятий", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        if (subjects.isNotEmpty()) {
            item {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = filter == null,
                        onClick = { filter = null },
                        label = { Text("Все предметы") },
                    )
                    subjects.forEach { subject ->
                        FilterChip(
                            selected = filter == subject,
                            onClick = { filter = if (filter == subject) null else subject },
                            label = { Text(subject) },
                        )
                    }
                }
            }
        }
        if (visible.isEmpty()) {
            item {
                Text(
                    if (archive.isEmpty()) "Архив пуст — закрытые занятия появятся здесь"
                    else "Нет записей по этому предмету",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(visible, key = { it.id }) { lesson ->
            Card {
                ListItem(
                    headlineContent = { Text("${lesson.date} · ${lesson.subject}") },
                    supportingContent = {
                        Text(
                            "${lesson.groupId} · ${lesson.studentCount} студентов · Куратор: ${lesson.curatorId} · " +
                                "Прис.: ${lesson.present} / Уваж.: ${lesson.absentExcused} / Неув.: ${lesson.absentUnexcused}"
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun RequestsView(role: Role, journal: JournalStore, notice: (String) -> Unit) {
    if (journal.authToken.isNotBlank()) ServerRequestsView(journal) else LocalRequestsView(role, journal, notice)
}

@Composable
private fun ServerRequestsView(journal: JournalStore) {
    val ctx = LocalContext.current
    val serverUrl = remember {
        ctx.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            .getString("server_url", "http://127.0.0.1:8787") ?: ""
    }
    val token = journal.authToken
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableStateOf(0) }
    var users by remember { mutableStateOf<List<AuthUser>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    LaunchedEffect(refresh) {
        loading = true
        val result = withContext(Dispatchers.IO) { AuthClient.pending(serverUrl, token) }
        loading = false
        if (result.ok) {
            users = result.users
        } else {
            users = emptyList()
            message = result.message
            isError = true
        }
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Заявки (сервер)", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Ожидают: ${users.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        message?.let {
            item {
                Text(
                    it, fontSize = 12.sp,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        }
        when {
            loading -> item { Text("Загрузка...", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            users.isEmpty() -> item { Text("Новых заявок нет", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else -> items(users, key = { it.id }) { user ->
                Card {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(user.name, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${user.role.displayName} · ${user.email}" +
                                    (user.groupId?.let { " · $it" } ?: ""),
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = {
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    AuthClient.approveUser(serverUrl, token, user.id)
                                }
                                message = result.message
                                isError = !result.ok
                                refresh++
                            }
                        }) { Text("Одобрить") }
                        TextButton(onClick = {
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    AuthClient.rejectUser(serverUrl, token, user.id)
                                }
                                message = result.message
                                isError = !result.ok
                                refresh++
                            }
                        }) { Text("Отклонить") }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalRequestsView(role: Role, journal: JournalStore, notice: (String) -> Unit) {
    var refresh by remember { mutableStateOf(0) }
    val all = remember(refresh) { journal.loadRequests() }
    val visible = remember(all, role) { RolePermissions.visibleRequests(role, all) }
    val pending = visible.count { it.status == RequestStatus.PENDING }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Заявки на регистрацию", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Ожидают: $pending", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (visible.isEmpty()) {
            item { Text("Заявок нет", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(visible, key = { it.id }) { request ->
            Card {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(request.fullName, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${request.requestedRole.displayName} · ${request.email}" +
                                (request.groupId?.let { " · $it" } ?: "") +
                                " · ${requestStatusLabel(request.status)}",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (request.status == RequestStatus.PENDING) {
                        TextButton(onClick = {
                            val result = journal.approveRequest(request.id, role)
                            refresh++
                            notice(
                                if (result != null) "Заявка ${request.fullName} одобрена"
                                else "Нет прав на эту заявку"
                            )
                        }) { Text("Одобрить") }
                        TextButton(onClick = {
                            val result = journal.rejectRequest(request.id, role)
                            refresh++
                            notice(
                                if (result != null) "Заявка ${request.fullName} отклонена"
                                else "Нет прав на эту заявку"
                            )
                        }) { Text("Отклонить") }
                    }
                }
            }
        }
    }
}

private fun requestStatusLabel(status: RequestStatus): String = when (status) {
    RequestStatus.PENDING -> "ожидает"
    RequestStatus.APPROVED -> "одобрена"
    RequestStatus.REJECTED -> "отклонена"
}

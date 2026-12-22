package com.attendance.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.attendance.shared.DemoData
import com.attendance.shared.ExpelledStudent
import com.attendance.shared.Student

@Composable
fun StudentsTab() {
    val store = AppSettings.journal
    val groupId = store.currentGroup
    var students by remember(groupId) { mutableStateOf(store.loadStudents(groupId)) }
    var expelled by remember { mutableStateOf(store.loadExpelled()) }
    var newName by remember { mutableStateOf("") }
    var expelTarget by remember { mutableStateOf<Student?>(null) }
    var restoreTarget by remember { mutableStateOf<ExpelledStudent?>(null) }

    fun refresh() {
        students = store.loadStudents(groupId)
        expelled = store.loadExpelled()
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Список студентов", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                "Активных: ${students.size} · отчисленных: ${expelled.size}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = newName, onValueChange = { newName = it },
                label = { Text("Фамилия Имя") },
                modifier = Modifier.weight(1f), singleLine = true,
            )
            Button(onClick = {
                if (newName.isNotBlank()) {
                    val next = (students.maxOfOrNull { it.id.removePrefix("s").toIntOrNull() ?: 0 } ?: 0) + 1
                    store.saveStudents(groupId, students + Student("s$next", newName.trim(), groupId))
                    newName = ""
                    refresh()
                }
            }) {
                Icon(Icons.Default.PersonAdd, null); Spacer(Modifier.width(6.dp)); Text("Добавить")
            }
        }
        Spacer(Modifier.height(16.dp))

        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(students.size) { i ->
                val student = students[i]
                Card(Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(1.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    "${i + 1}",
                                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontSize = 12.sp,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(student.fullName, fontWeight = FontWeight.Medium)
                            if (student.isHeadman) {
                                Spacer(Modifier.width(8.dp))
                                AssistChip(onClick = {}, label = { Text("Староста", fontSize = 11.sp) })
                            }
                        }
                        IconButton(onClick = { expelTarget = student }) {
                            Icon(Icons.Default.PersonRemove, null, tint = Color(0xFFD32F2F))
                        }
                    }
                }
            }
            if (expelled.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Text("Отчисленные", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                items(expelled.size) { i ->
                    val ex = expelled[i]
                    Card(Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(0.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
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

        HorizontalDivider(); Spacer(Modifier.height(8.dp))
        Text(
            "Данные отчисленных хранятся ${store.retentionDays} дн. — срок меняется в Настройках.",
            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    expelTarget?.let { student ->
        AlertDialog(
            onDismissRequest = { expelTarget = null },
            title = { Text("Отчислить студента?") },
            text = { Text("«${student.fullName}» будет переведён в отчисленные на ${store.retentionDays} дн.") },
            confirmButton = {
                TextButton(onClick = {
                    store.expelStudent(student.id, groupId, store.retentionDays)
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
                    store.restoreStudent(ex.studentId)
                    restoreTarget = null
                    refresh()
                }) { Text("Восстановить") }
            },
            dismissButton = { TextButton(onClick = { restoreTarget = null }) { Text("Отмена") } },
        )
    }
}

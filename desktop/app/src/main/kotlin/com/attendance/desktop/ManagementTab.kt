package com.attendance.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.attendance.shared.DemoData

@Composable
fun ManagementTab() {
    val store = AppSettings.journal
    var teachers by remember { mutableStateOf(store.loadTeachers()) }
    var assigned by remember { mutableStateOf(store.loadGroupTeachers(DemoData.GROUP_ID)) }
    var newName by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        teachers = store.loadTeachers()
        assigned = store.loadGroupTeachers(DemoData.GROUP_ID)
    }

    val available = teachers.filter { t -> assigned.none { it.equals(t, ignoreCase = true) } }

    Column(Modifier.fillMaxSize()) {
        Text("Состав группы ${DemoData.GROUP_ID}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                newName, { newName = it; message = null },
                label = { Text("Новый преподаватель") },
                modifier = Modifier.width(300.dp), singleLine = true,
            )
            Button(onClick = {
                if (store.addTeacher(newName)) {
                    newName = ""
                    refresh()
                    message = "Преподаватель добавлен в список"
                } else {
                    message = "Имя пустое или уже есть в списке"
                }
            }) { Text("Добавить в список") }
        }
        message?.let {
            Text(it, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Назначены в группу", fontWeight = FontWeight.SemiBold) }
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
                            store.removeTeacherFromGroup(DemoData.GROUP_ID, teacher)
                            refresh()
                        }) { Text("Убрать") }
                    }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                Text("Доступные преподаватели", fontWeight = FontWeight.SemiBold)
            }
            if (available.isEmpty()) {
                item { Text("Все преподаватели уже назначены", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(available, key = { it }) { teacher ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(teacher, Modifier.weight(1f))
                        TextButton(onClick = {
                            store.assignTeacherToGroup(DemoData.GROUP_ID, teacher)
                            refresh()
                        }) { Text("Назначить") }
                    }
                }
            }
        }
    }
}

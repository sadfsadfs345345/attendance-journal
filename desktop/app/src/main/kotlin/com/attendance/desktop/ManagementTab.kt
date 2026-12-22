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
import com.attendance.shared.Role
import com.attendance.shared.RolePermissions

@Composable
fun ManagementTab(role: Role = Role.DIRECTOR) {
    val store = AppSettings.journal
    val groupId = store.currentGroup
    var refresh by remember { mutableStateOf(0) }
    val teachers = remember(refresh, groupId) { store.loadTeachers() }
    val assigned = remember(refresh, groupId) { store.loadGroupTeachers(groupId) }
    val curators = remember(refresh, groupId) { store.loadCurators() }
    val assignedCurators = remember(refresh, groupId) {
        curators.filter { store.loadCuratorGroups(it).contains(groupId) }
    }
    val availableTeachers = teachers.filter { t -> assigned.none { it.equals(t, ignoreCase = true) } }
    val availableCurators = curators.filter { it !in assignedCurators }

    var newTeacher by remember { mutableStateOf("") }
    var newGroup by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        Text("Состав группы $groupId", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Группа выбирается в Настройках" +
                if (RolePermissions.canManageGroups(role)) " · директор может создавать новые группы" else "",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp,
        )
        Spacer(Modifier.height(10.dp))

        if (RolePermissions.canManageGroups(role)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    newGroup, { newGroup = it; message = null },
                    label = { Text("Новая группа (напр. ИС-24)") },
                    modifier = Modifier.width(280.dp), singleLine = true,
                )
                Button(onClick = {
                    val name = newGroup.trim()
                    if (store.createGroup(name)) {
                        store.currentGroup = name
                        newGroup = ""
                        refresh++
                        message = "Группа $name создана"
                    } else {
                        message = "Пустое имя или группа уже существует"
                    }
                }) { Text("Создать группу") }
            }
            Spacer(Modifier.height(10.dp))
        }

        if (RolePermissions.canAssignTeachers(role)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    newTeacher, { newTeacher = it; message = null },
                    label = { Text("Новый преподаватель") },
                    modifier = Modifier.width(300.dp), singleLine = true,
                )
                Button(onClick = {
                    if (store.addTeacher(newTeacher)) {
                        newTeacher = ""
                        refresh++
                        message = "Преподаватель добавлен в список"
                    } else {
                        message = "Имя пустое или уже есть в списке"
                    }
                }) { Text("Добавить в список") }
            }
        }
        message?.let {
            Text(it, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(12.dp))

        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (RolePermissions.canManageCurators(role)) {
                item { Text("Кураторы группы", fontWeight = FontWeight.SemiBold) }
                if (assignedCurators.isEmpty()) {
                    item { Text("Кураторы не назначены", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(assignedCurators, key = { it }) { curator ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(curator, Modifier.weight(1f))
                            TextButton(onClick = {
                                store.removeCuratorFromGroup(curator, groupId)
                                refresh++
                                message = "Куратор снят с группы"
                            }) { Text("Снять") }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(6.dp))
                    Text("Доступные кураторы", fontWeight = FontWeight.SemiBold)
                }
                if (availableCurators.isEmpty()) {
                    item { Text("Все кураторы уже назначены", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(availableCurators, key = { it }) { curator ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(curator, Modifier.weight(1f))
                            TextButton(onClick = {
                                store.assignCuratorToGroup(curator, groupId)
                                refresh++
                                message = "Куратор назначен на группу"
                            }) { Text("Назначить") }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(6.dp))
                Text("Преподаватели группы", fontWeight = FontWeight.SemiBold)
            }
            if (assigned.isEmpty()) {
                item { Text("Преподаватели не назначены", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(assigned, key = { it }) { teacher ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(teacher, Modifier.weight(1f))
                        TextButton(onClick = {
                            store.removeTeacherFromGroup(groupId, teacher)
                            refresh++
                        }) { Text("Убрать") }
                    }
                }
            }
            item {
                Spacer(Modifier.height(6.dp))
                Text("Доступные преподаватели", fontWeight = FontWeight.SemiBold)
            }
            if (availableTeachers.isEmpty()) {
                item { Text("Все преподаватели уже назначены", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(availableTeachers, key = { it }) { teacher ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(teacher, Modifier.weight(1f))
                        TextButton(onClick = {
                            store.assignTeacherToGroup(groupId, teacher)
                            refresh++
                        }) { Text("Назначить") }
                    }
                }
            }
        }
    }
}

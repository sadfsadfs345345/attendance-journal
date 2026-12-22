package com.attendance.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.attendance.shared.Role
import com.attendance.shared.syncWithServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsTab(role: Role, userName: String, onThemeChange: (Boolean) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var currentGroup by remember { mutableStateOf(AppSettings.journal.currentGroup) }
    val groups = remember(role, userName) {
        AppSettings.journal.groupsForRole(role, userName).ifEmpty { listOf(AppSettings.journal.currentGroup) }
    }
    var serverUrl     by remember { mutableStateOf(AppSettings.serverUrl) }
    var retentionDays by remember { mutableStateOf(AppSettings.journal.retentionDays.toString()) }
    var darkTheme     by remember { mutableStateOf(AppSettings.darkTheme) }
    var notifications by remember { mutableStateOf(AppSettings.notifications) }
    var saved         by remember { mutableStateOf(false) }
    var backupMsg     by remember { mutableStateOf<String?>(null) }
    var syncMsg       by remember { mutableStateOf<String?>(null) }
    var syncOk        by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Text("Настройки", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(24.dp))

        Card(Modifier.fillMaxWidth(0.65f), elevation = CardDefaults.cardElevation(2.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Учебная группа",
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    groups.forEach { group ->
                        FilterChip(
                            selected = currentGroup == group,
                            onClick = {
                                currentGroup = group
                                AppSettings.journal.currentGroup = group
                            },
                            label = { Text(group) },
                        )
                    }
                }
                Text(
                    if (role == Role.CURATOR) "Группы назначаются директором"
                    else "Выберите группу, с которой работаете",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        Card(Modifier.fillMaxWidth(0.65f), elevation = CardDefaults.cardElevation(2.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Подключение к серверу",
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                OutlinedTextField(value = serverUrl, onValueChange = { serverUrl = it; saved = false },
                    label = { Text("URL бэкенда") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        syncMsg = "Синхронизация..."
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                AppSettings.journal.syncWithServer(serverUrl, AppSettings.journal.currentGroup)
                            }
                            syncMsg = res.message
                            syncOk = res.success
                        }
                    }, modifier = Modifier.height(40.dp)) { Text("Синхронизировать") }
                    syncMsg?.let {
                        Text(
                            it, fontSize = 12.sp,
                            color = if (syncOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        Card(Modifier.fillMaxWidth(0.65f), elevation = CardDefaults.cardElevation(2.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Хранение данных",
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                OutlinedTextField(value = retentionDays, onValueChange = { retentionDays = it; saved = false },
                    label = { Text("Удалить данные отчисленных через X дней") },
                    modifier = Modifier.width(260.dp), singleLine = true)
            }
        }
        Spacer(Modifier.height(12.dp))

        Card(Modifier.fillMaxWidth(0.65f), elevation = CardDefaults.cardElevation(2.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Интерфейс",
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = darkTheme, onCheckedChange = { darkTheme = it; saved = false })
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Тёмная тема")
                        Text("Аппликуется после сохранения",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = notifications, onCheckedChange = { notifications = it; saved = false })
                    Spacer(Modifier.width(12.dp))
                    Text("Push-уведомления")
                }
            }
        }
        Spacer(Modifier.height(24.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                AppSettings.serverUrl     = serverUrl
                AppSettings.journal.retentionDays = retentionDays.toIntOrNull()?.coerceAtLeast(1) ?: 30
                AppSettings.darkTheme     = darkTheme
                AppSettings.notifications  = notifications
                onThemeChange(darkTheme)
                saved = true
            }, modifier = Modifier.height(44.dp)) { Text("Сохранить настройки") }

            if (saved) AssistChip(onClick = {}, label = { Text("✓ Сохранено") },
                colors = AssistChipDefaults.assistChipColors(labelColor = MaterialTheme.colorScheme.primary))
        }

        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = {
                runCatching {
                    val chooser = javax.swing.JFileChooser()
                    chooser.dialogTitle = "Экспорт резервной копии"
                    chooser.selectedFile = java.io.File("attendance-journal-backup.txt")
                    if (chooser.showSaveDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                        val f = chooser.selectedFile.let {
                            if (it.name.endsWith(".txt")) it else java.io.File(it.absolutePath + ".txt")
                        }
                        f.writeText(AppSettings.journal.exportBackup(), Charsets.UTF_8)
                        backupMsg = "✓ Резервная копия: ${f.absolutePath}"
                    }
                }.onFailure { backupMsg = "Ошибка: ${it.message}" }
            }) { Text("Экспорт резервной копии") }

            OutlinedButton(onClick = {
                runCatching {
                    val chooser = javax.swing.JFileChooser()
                    chooser.dialogTitle = "Импорт резервной копии"
                    if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                        val ok = AppSettings.journal.importBackup(chooser.selectedFile.readText(Charsets.UTF_8))
                        backupMsg = if (ok) "✓ Резервная копия импортирована"
                        else "Ошибка: файл не является резервной копией"
                    }
                }.onFailure { backupMsg = "Ошибка: ${it.message}" }
            }) { Text("Импорт резервной копии") }
        }
        backupMsg?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                it, fontSize = 12.sp,
                color = if (it.startsWith("✓")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
    }
}

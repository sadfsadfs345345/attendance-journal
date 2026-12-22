package com.attendance.app.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.attendance.shared.JournalStore
import com.attendance.shared.Role
import com.attendance.shared.syncWithServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AndroidSettingsScreen(journal: JournalStore, role: Role, userName: String) {
    val ctx   = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("app_settings", Context.MODE_PRIVATE) }

    val scope = rememberCoroutineScope()
    var serverUrl     by remember { mutableStateOf(prefs.getString("server_url", "http://127.0.0.1:8787") ?: "") }
    var currentGroup  by remember { mutableStateOf(journal.currentGroup) }
    val groups = remember(role, userName) {
        journal.groupsForRole(role, userName).ifEmpty { listOf(journal.currentGroup) }
    }
    var notifications by remember { mutableStateOf(prefs.getBoolean("notifications", true)) }
    var retentionDays by remember { mutableStateOf(journal.retentionDays.toString()) }
    var saved         by remember { mutableStateOf(false) }
    var backupMsg     by remember { mutableStateOf<String?>(null) }
    var syncMsg       by remember { mutableStateOf<String?>(null) }
    var syncOk        by remember { mutableStateOf(false) }

    val createBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(journal.exportBackup().toByteArray(Charsets.UTF_8))
                }
                backupMsg = "✓ Резервная копия сохранена"
            }.onFailure { backupMsg = "Ошибка: ${it.message}" }
        }
    }
    val openBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val text = ctx.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                backupMsg = if (journal.importBackup(text)) "✓ Резервная копия импортирована"
                else "Ошибка: файл не является резервной копией"
            }.onFailure { backupMsg = "Ошибка: ${it.message}" }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Настройки", fontSize = 20.sp, fontWeight = FontWeight.Bold)

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Учебная группа", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    groups.forEach { group ->
                        FilterChip(
                            selected = currentGroup == group,
                            onClick = {
                                currentGroup = group
                                journal.currentGroup = group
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

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Подключение к серверу", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary)
                OutlinedTextField(value = serverUrl, onValueChange = { serverUrl = it; saved = false },
                    label = { Text("URL бэкенда") },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), singleLine = true)
                Button(onClick = {
                    syncMsg = "Синхронизация..."
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            journal.syncWithServer(serverUrl, journal.currentGroup)
                        }
                        syncMsg = res.message
                        syncOk = res.success
                    }
                }, modifier = Modifier.height(44.dp)) { Text("Синхронизировать") }
                syncMsg?.let {
                    Text(
                        it, fontSize = 12.sp,
                        color = if (syncOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Хранение данных", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary)
                OutlinedTextField(value = retentionDays, onValueChange = { retentionDays = it; saved = false },
                    label = { Text("Дней хранить отчисленных") },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), singleLine = true)
            }
        }

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Row(Modifier.padding(16.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("Уведомления", fontWeight = FontWeight.Medium)
                    Text("Push-уведомления об изменениях",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = notifications, onCheckedChange = { notifications = it; saved = false })
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { createBackup.launch("attendance-journal-backup.txt") },
                modifier = Modifier.weight(1f),
            ) { Text("Экспорт копии") }
            OutlinedButton(
                onClick = { openBackup.launch("text/plain") },
                modifier = Modifier.weight(1f),
            ) { Text("Импорт копии") }
        }
        backupMsg?.let {
            Text(
                it, fontSize = 12.sp,
                color = if (it.startsWith("✓")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }

        Button(
            onClick = {
                prefs.edit()
                    .putString("server_url", serverUrl)
                    .putBoolean("notifications", notifications)
                    .apply()
                journal.retentionDays = retentionDays.toIntOrNull()?.coerceAtLeast(1) ?: 30
                saved = true
            },
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(12.dp)
        ) { Text("Сохранить настройки", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }

        if (saved) {
            Card(Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                shape = RoundedCornerShape(10.dp)) {
                Text("✓ Настройки сохранены",
                    Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Medium)
            }
        }
    }
}

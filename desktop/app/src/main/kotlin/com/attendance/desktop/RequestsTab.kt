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
import com.attendance.shared.AuthClient
import com.attendance.shared.AuthUser
import com.attendance.shared.RegistrationRequest
import com.attendance.shared.RequestStatus
import com.attendance.shared.Role
import com.attendance.shared.RolePermissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RequestsTab(role: Role) {
    val journal = AppSettings.journal
    val token = journal.authToken
    if (token.isNotBlank()) ServerRequests(token) else LocalRequests(role)
}

@Composable
private fun ServerRequests(token: String) {
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableStateOf(0) }
    var users by remember { mutableStateOf<List<AuthUser>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    LaunchedEffect(refresh) {
        loading = true
        val result = withContext(Dispatchers.IO) { AuthClient.pending(AppSettings.serverUrl, token) }
        loading = false
        if (result.ok) users = result.users else {
            users = emptyList()
            message = result.message
            isError = true
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Заявки на регистрацию (сервер)", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Ожидают: ${users.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(14.dp))
        message?.let {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    it, Modifier.padding(12.dp),
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        if (loading) {
            Text("Загрузка...", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (users.isEmpty()) {
            Text("Новых заявок нет", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(users, key = { it.id }) { user ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(user.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${user.role.displayName} · ${user.email}" +
                                        (user.groupId?.let { " · $it" } ?: ""),
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Button(onClick = {
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        AuthClient.approveUser(AppSettings.serverUrl, token, user.id)
                                    }
                                    message = result.message
                                    isError = !result.ok
                                    refresh++
                                }
                            }) { Text("Одобрить") }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        AuthClient.rejectUser(AppSettings.serverUrl, token, user.id)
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
}

@Composable
private fun LocalRequests(role: Role) {
    val journal = AppSettings.journal
    var refresh by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    val all = remember(refresh) { journal.loadRequests() }
    val requests = remember(all, role) { RolePermissions.visibleRequests(role, all) }
    val pending = requests.count { it.status == RequestStatus.PENDING }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Заявки на регистрацию · ${role.displayName}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Ожидают: $pending", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(14.dp))
        message?.let {
            Card(Modifier.fillMaxWidth()) {
                Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(8.dp))
        }
        if (requests.isEmpty()) {
            Text("Заявок нет", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(requests, key = { it.id }) { request ->
                    LocalRequestCard(request, role) {
                        message = it
                        refresh++
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalRequestCard(
    request: RegistrationRequest,
    role: Role,
    onMessage: (String) -> Unit,
) {
    val journal = AppSettings.journal
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(request.fullName, fontWeight = FontWeight.SemiBold)
                Text(
                    "${request.requestedRole.displayName} · ${request.email}" +
                        (request.groupId?.let { " · $it" } ?: "") +
                        " · ${statusLabel(request.status)}",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (request.status == RequestStatus.PENDING) {
                Button(onClick = {
                    val result = journal.approveRequest(request.id, role)
                    onMessage(if (result != null) "Заявка ${request.fullName} одобрена" else "Нет прав на эту заявку")
                }) { Text("Одобрить") }
                OutlinedButton(onClick = {
                    val result = journal.rejectRequest(request.id, role)
                    onMessage(if (result != null) "Заявка ${request.fullName} отклонена" else "Нет прав на эту заявку")
                }) { Text("Отклонить") }
            }
        }
    }
}

private fun statusLabel(status: RequestStatus): String = when (status) {
    RequestStatus.PENDING -> "ожидает"
    RequestStatus.APPROVED -> "одобрена"
    RequestStatus.REJECTED -> "отклонена"
}

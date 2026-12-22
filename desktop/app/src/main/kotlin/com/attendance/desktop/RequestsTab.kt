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
import com.attendance.shared.RegistrationRequest
import com.attendance.shared.RequestStatus
import com.attendance.shared.Role
import com.attendance.shared.RolePermissions

@Composable
fun RequestsTab(role: Role) {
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
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (request.status == RequestStatus.PENDING) {
                                Button(onClick = {
                                    val result = journal.approveRequest(request.id, role)
                                    refresh++
                                    message = if (result != null) "Заявка ${request.fullName} одобрена" else "Нет прав на эту заявку"
                                }) { Text("Одобрить") }
                                OutlinedButton(onClick = {
                                    val result = journal.rejectRequest(request.id, role)
                                    refresh++
                                    message = if (result != null) "Заявка ${request.fullName} отклонена" else "Нет прав на эту заявку"
                                }) { Text("Отклонить") }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun statusLabel(status: RequestStatus): String = when (status) {
    RequestStatus.PENDING -> "ожидает"
    RequestStatus.APPROVED -> "одобрена"
    RequestStatus.REJECTED -> "отклонена"
}

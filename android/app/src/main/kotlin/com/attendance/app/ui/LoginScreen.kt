package com.attendance.app.ui

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.attendance.app.data.NativeAttendanceStore
import com.attendance.shared.AuthClient
import com.attendance.shared.DemoData
import com.attendance.shared.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LoginScreen(
    store: NativeAttendanceStore,
    initialLogin: String = "",
    initialRole: Role = Role.HEADMAN,
    onLogin: (Role, String) -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("app_settings", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var step by remember { mutableStateOf("login") }
    var serverUrl by remember { mutableStateOf(prefs.getString("server_url", "http://127.0.0.1:8787") ?: "") }
    var email by remember { mutableStateOf(initialLogin) }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var demoRole by remember { mutableStateOf(initialRole) }
    var regRole by remember { mutableStateOf(Role.STUDENT) }
    var regGroup by remember { mutableStateOf(store.journal.currentGroup) }
    var devCode by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var resetRequested by remember { mutableStateOf(false) }

    fun rememberServer() {
        prefs.edit().putString("server_url", serverUrl.trim()).apply()
    }

    fun show(msg: String?, error: Boolean) {
        message = msg
        isError = error
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.School, "Журнал посещаемости", Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Журнал посещаемости", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(
            when (step) {
                "otp" -> "Подтверждение входа"
                "register" -> "Регистрация — заявка на одобрение"
                "reset" -> "Восстановление пароля"
                else -> "Система учёта посещаемости студентов"
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = serverUrl, onValueChange = { serverUrl = it },
                    label = { Text("Сервер (URL)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )

                when (step) {
                    "login" -> {
                        OutlinedTextField(
                            value = email, onValueChange = { email = it; show(null, true) },
                            label = { Text("Email") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        )
                        OutlinedTextField(
                            value = password, onValueChange = { password = it; show(null, true) },
                            label = { Text("Пароль") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                        )
                        Button(
                            onClick = {
                                rememberServer()
                                busy = true
                                show(null, true)
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        AuthClient.loginStart(serverUrl, email, password)
                                    }
                                    busy = false
                                    if (!result.ok) {
                                        show(result.message.ifBlank { "Ошибка входа" }, true)
                                    } else if (result.twoFactorRequired) {
                                        devCode = result.devCode
                                        code = ""
                                        step = "otp"
                                        show(
                                            if (result.devCode != null)
                                                "Код подтверждения (демо): ${result.devCode}"
                                            else "Код подтверждения отправлен на почту",
                                            false,
                                        )
                                    } else {
                                        show("Требуется вход с подтверждением", true)
                                    }
                                }
                            },
                            enabled = !busy && email.isNotBlank() && password.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) { Text("Войти") }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { step = "register"; show(null, true); devCode = null }) {
                                Text("Регистрация")
                            }
                            TextButton(onClick = { step = "reset"; show(null, true); devCode = null }) {
                                Text("Забыли пароль?")
                            }
                        }

                        HorizontalDivider()
                        Text("Демо-режим (без сервера)", fontWeight = FontWeight.SemiBold)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Role.entries.forEach { role ->
                                FilterChip(
                                    selected = demoRole == role,
                                    onClick = { demoRole = role },
                                    label = { Text(role.displayName, fontSize = 12.sp) },
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                store.journal.authToken = ""
                                onLogin(demoRole, DemoData.defaultUserName(demoRole))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Войти в демо") }
                    }

                    "otp" -> {
                        Text("Код отправлен для $email", fontWeight = FontWeight.SemiBold)
                        devCode?.let {
                            Text("Демо-код (SMTP не настроен): $it", color = MaterialTheme.colorScheme.primary)
                        }
                        OutlinedTextField(
                            value = code, onValueChange = { code = it.filter(Char::isDigit).take(6) },
                            label = { Text("Код из 6 цифр") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        )
                        Button(
                            onClick = {
                                busy = true
                                show(null, true)
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        AuthClient.loginVerify(serverUrl, email, code)
                                    }
                                    busy = false
                                    val user = result.user
                                    if (result.ok && user != null) {
                                        store.journal.authToken = result.token
                                        if (!user.groupId.isNullOrBlank()) {
                                            store.journal.currentGroup = user.groupId
                                        }
                                        rememberServer()
                                        onLogin(user.role, user.name.ifBlank { DemoData.defaultUserName(user.role) })
                                    } else {
                                        show(result.message.ifBlank { "Неверный код" }, true)
                                    }
                                }
                            },
                            enabled = !busy && code.length == 6,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) { Text("Подтвердить") }
                        OutlinedButton(
                            onClick = { step = "login"; show(null, true); devCode = null; code = "" },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Назад") }
                    }

                    "register" -> {
                        OutlinedTextField(
                            value = name, onValueChange = { name = it; show(null, true) },
                            label = { Text("ФИО") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        )
                        OutlinedTextField(
                            value = email, onValueChange = { email = it; show(null, true) },
                            label = { Text("Email") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        )
                        OutlinedTextField(
                            value = password, onValueChange = { password = it; show(null, true) },
                            label = { Text("Пароль (от 6 символов)") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                        )
                        Text("Роль", fontWeight = FontWeight.SemiBold)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(Role.STUDENT, Role.TEACHER, Role.CURATOR).forEach { role ->
                                FilterChip(
                                    selected = regRole == role,
                                    onClick = { regRole = role },
                                    label = { Text(role.displayName, fontSize = 12.sp) },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = regGroup, onValueChange = { regGroup = it; show(null, true) },
                            label = { Text("Группа") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        )
                        Button(
                            onClick = {
                                rememberServer()
                                busy = true
                                show(null, true)
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        AuthClient.register(
                                            serverUrl, name, email, password, regRole,
                                            regGroup.trim().ifBlank { store.journal.currentGroup },
                                        )
                                    }
                                    busy = false
                                    show(result.message.ifBlank { if (result.ok) "Заявка отправлена" else "Ошибка регистрации" }, !result.ok)
                                }
                            },
                            enabled = !busy && name.isNotBlank() && email.isNotBlank() && password.length >= 6,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) { Text("Отправить заявку") }
                        OutlinedButton(
                            onClick = { step = "login"; show(null, true) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Назад ко входу") }
                    }

                    "reset" -> {
                        OutlinedTextField(
                            value = email, onValueChange = { email = it; show(null, true) },
                            label = { Text("Email") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        )
                        Button(
                            onClick = {
                                rememberServer()
                                busy = true
                                show(null, true)
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        AuthClient.resetRequest(serverUrl, email)
                                    }
                                    busy = false
                                    if (result.ok) {
                                        resetRequested = true
                                        devCode = result.devCode
                                        show(
                                            if (result.devCode != null)
                                                "Код восстановления (демо): ${result.devCode}"
                                            else "Если аккаунт существует, код отправлен на почту",
                                            false,
                                        )
                                    } else {
                                        show(result.message.ifBlank { "Ошибка" }, true)
                                    }
                                }
                            },
                            enabled = !busy && email.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) { Text("Отправить код") }
                        if (resetRequested) {
                            OutlinedTextField(
                                value = code, onValueChange = { code = it.filter(Char::isDigit).take(6) },
                                label = { Text("Код из 6 цифр") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                            )
                            OutlinedTextField(
                                value = newPassword, onValueChange = { newPassword = it; show(null, true) },
                                label = { Text("Новый пароль (от 6 символов)") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                            )
                            Button(
                                onClick = {
                                    busy = true
                                    show(null, true)
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            AuthClient.resetConfirm(serverUrl, email, code, newPassword)
                                        }
                                        busy = false
                                        if (result.ok) {
                                            password = ""
                                            code = ""
                                            newPassword = ""
                                            resetRequested = false
                                            step = "login"
                                            show("Пароль изменён. Войдите заново.", false)
                                        } else {
                                            show(result.message.ifBlank { "Ошибка" }, true)
                                        }
                                    }
                                },
                                enabled = !busy && code.length == 6 && newPassword.length >= 6,
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                            ) { Text("Сменить пароль") }
                        }
                        OutlinedButton(
                            onClick = { step = "login"; show(null, true); resetRequested = false; code = ""; newPassword = "" },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Назад ко входу") }
                    }
                }

                message?.let {
                    Text(
                        it,
                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

package com.attendance.shared

import java.net.HttpURLConnection
import java.net.URL

data class AuthUser(
    val id: Long,
    val name: String,
    val email: String,
    val role: Role,
    val groupId: String? = null,
)

data class AuthResult(
    val ok: Boolean,
    val message: String = "",
    val token: String = "",
    val user: AuthUser? = null,
)

data class LoginStartResult(
    val ok: Boolean,
    val twoFactorRequired: Boolean = false,
    val devCode: String? = null,
    val message: String = "",
    val expiresInSeconds: Int = 0,
)

data class ResetRequestResult(
    val ok: Boolean,
    val devCode: String? = null,
    val message: String = "",
)

data class PendingResult(
    val ok: Boolean,
    val users: List<AuthUser> = emptyList(),
    val message: String = "",
)

/** Клиент API авторизации на HttpURLConnection (Android + Windows). */
object AuthClient {
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 20_000

    private data class HttpResponse(val code: Int, val body: String)

    private fun request(
        method: String,
        url: String,
        body: Map<String, Any?>? = null,
        token: String = "",
    ): HttpResponse {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            if (token.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(MiniJson.stringify(body).toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return HttpResponse(code, text)
        } finally {
            conn.disconnect()
        }
    }

    private fun endpoint(baseUrl: String, path: String): String =
        baseUrl.trim().trimEnd('/') + path

    private fun parseMap(text: String): Map<String, Any?> {
        val parsed = runCatching { MiniJson.parse(text) }.getOrNull() ?: return emptyMap()
        @Suppress("UNCHECKED_CAST")
        return (parsed as? Map<String, Any?>) ?: emptyMap()
    }

    private fun errorMessage(data: Map<String, Any?>, code: Int): String =
        data["error"]?.toString() ?: data["message"]?.toString() ?: "Ошибка сервера (HTTP $code)"

    private fun userFrom(value: Any?): AuthUser? {
        @Suppress("UNCHECKED_CAST")
        val map = value as? Map<String, Any?> ?: return null
        val role = Role.fromName(map["role"]?.toString() ?: "") ?: return null
        return AuthUser(
            id = (map["id"] as? Number)?.toLong() ?: 0L,
            name = map["name"]?.toString() ?: "",
            email = map["email"]?.toString() ?: "",
            role = role,
            groupId = map["groupId"]?.toString()?.takeIf { it.isNotBlank() },
        )
    }

    private fun offlineMessage(e: Exception): String =
        "Нет связи с сервером: ${e.message ?: e.javaClass.simpleName}"

    fun register(
        baseUrl: String,
        name: String,
        email: String,
        password: String,
        role: Role,
        groupId: String? = null,
    ): AuthResult {
        return try {
            val response = request(
                "POST",
                endpoint(baseUrl, "/api/auth/register"),
                mapOf(
                    "name" to name.trim(),
                    "email" to email.trim(),
                    "password" to password,
                    "role" to role.name,
                    "groupId" to groupId,
                ),
            )
            val data = parseMap(response.body)
            if (response.code in 200..299) {
                AuthResult(true, data["message"]?.toString() ?: "Заявка отправлена на одобрение")
            } else {
                AuthResult(false, errorMessage(data, response.code))
            }
        } catch (e: Exception) {
            AuthResult(false, offlineMessage(e))
        }
    }

    fun loginStart(baseUrl: String, email: String, password: String): LoginStartResult {
        return try {
            val response = request(
                "POST",
                endpoint(baseUrl, "/api/auth/login"),
                mapOf("email" to email.trim(), "password" to password),
            )
            val data = parseMap(response.body)
            if (response.code in 200..299) {
                LoginStartResult(
                    ok = true,
                    twoFactorRequired = data["twoFactorRequired"] == true,
                    devCode = data["devCode"]?.toString(),
                    message = data["message"]?.toString() ?: "",
                    expiresInSeconds = (data["expiresInSeconds"] as? Number)?.toInt() ?: 0,
                )
            } else {
                LoginStartResult(false, message = errorMessage(data, response.code))
            }
        } catch (e: Exception) {
            LoginStartResult(false, message = offlineMessage(e))
        }
    }

    fun loginVerify(baseUrl: String, email: String, code: String): AuthResult {
        return try {
            val response = request(
                "POST",
                endpoint(baseUrl, "/api/auth/verify"),
                mapOf("email" to email.trim(), "code" to code.trim()),
            )
            val data = parseMap(response.body)
            if (response.code in 200..299) {
                AuthResult(
                    ok = true,
                    token = data["token"]?.toString() ?: "",
                    user = userFrom(data["user"]),
                )
            } else {
                AuthResult(false, errorMessage(data, response.code))
            }
        } catch (e: Exception) {
            AuthResult(false, offlineMessage(e))
        }
    }

    fun resetRequest(baseUrl: String, email: String): ResetRequestResult {
        return try {
            val response = request(
                "POST",
                endpoint(baseUrl, "/api/auth/reset/request"),
                mapOf("email" to email.trim()),
            )
            val data = parseMap(response.body)
            if (response.code in 200..299) {
                ResetRequestResult(
                    ok = true,
                    devCode = data["devCode"]?.toString(),
                    message = data["message"]?.toString()
                        ?: "Если аккаунт существует, код отправлен на почту",
                )
            } else {
                ResetRequestResult(false, message = errorMessage(data, response.code))
            }
        } catch (e: Exception) {
            ResetRequestResult(false, message = offlineMessage(e))
        }
    }

    fun resetConfirm(baseUrl: String, email: String, code: String, newPassword: String): AuthResult {
        return try {
            val response = request(
                "POST",
                endpoint(baseUrl, "/api/auth/reset/confirm"),
                mapOf("email" to email.trim(), "code" to code.trim(), "newPassword" to newPassword),
            )
            val data = parseMap(response.body)
            if (response.code in 200..299) AuthResult(true, "Пароль изменён")
            else AuthResult(false, errorMessage(data, response.code))
        } catch (e: Exception) {
            AuthResult(false, offlineMessage(e))
        }
    }

    fun me(baseUrl: String, token: String): AuthResult {
        return try {
            val response = request("GET", endpoint(baseUrl, "/api/auth/me"), token = token)
            val data = parseMap(response.body)
            if (response.code in 200..299) AuthResult(true, user = userFrom(data["user"]))
            else AuthResult(false, errorMessage(data, response.code))
        } catch (e: Exception) {
            AuthResult(false, offlineMessage(e))
        }
    }

    fun logout(baseUrl: String, token: String): AuthResult {
        return try {
            val response = request("POST", endpoint(baseUrl, "/api/auth/logout"), token = token)
            val data = parseMap(response.body)
            if (response.code in 200..299) AuthResult(true) else AuthResult(false, errorMessage(data, response.code))
        } catch (e: Exception) {
            AuthResult(false, offlineMessage(e))
        }
    }

    fun pending(baseUrl: String, token: String): PendingResult {
        return try {
            val response = request("GET", endpoint(baseUrl, "/api/auth/pending"), token = token)
            val data = parseMap(response.body)
            if (response.code in 200..299) {
                val list = (data["users"] as? List<*>)?.mapNotNull(::userFrom) ?: emptyList()
                PendingResult(true, list)
            } else {
                PendingResult(false, message = errorMessage(data, response.code))
            }
        } catch (e: Exception) {
            PendingResult(false, message = offlineMessage(e))
        }
    }

    fun approveUser(baseUrl: String, token: String, userId: Long): AuthResult {
        return try {
            val response = request(
                "POST", endpoint(baseUrl, "/api/auth/users/$userId/approve"), token = token,
            )
            val data = parseMap(response.body)
            if (response.code in 200..299) AuthResult(true, "Заявка одобрена")
            else AuthResult(false, errorMessage(data, response.code))
        } catch (e: Exception) {
            AuthResult(false, offlineMessage(e))
        }
    }

    fun rejectUser(baseUrl: String, token: String, userId: Long): AuthResult {
        return try {
            val response = request(
                "POST", endpoint(baseUrl, "/api/auth/users/$userId/reject"), token = token,
            )
            val data = parseMap(response.body)
            if (response.code in 200..299) AuthResult(true, "Заявка отклонена")
            else AuthResult(false, errorMessage(data, response.code))
        } catch (e: Exception) {
            AuthResult(false, offlineMessage(e))
        }
    }
}

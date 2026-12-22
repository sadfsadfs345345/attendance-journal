package com.attendance.shared

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Протокол синхронизации (общий для Android и Windows):
 *   GET  /api/groups/{groupId}/snapshot -> тело: резервная копия, заголовок X-Snapshot-Version
 *   PUT  /api/groups/{groupId}/snapshot -> тело: локальная резервная копия,
 *        X-Base-Version: версия, поверх которой пишем; при устаревшей версии сервер
 *        отвечает 409 и отдаёт актуальную копию с заголовком X-Snapshot-Version.
 */
data class SyncResult(
    val success: Boolean,
    val message: String,
    val version: Long = 0,
    val conflict: Boolean = false,
)

data class SnapshotResponse(
    val ok: Boolean,
    val version: Long,
    val backup: String,
    val error: String = "",
)

data class PushResponse(
    val code: Int,
    val version: Long,
    val body: String,
    val error: String = "",
)

private data class HttpResponse(val code: Int, val body: String, val version: Long)

object SyncClient {
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 20_000

    fun snapshotUrl(baseUrl: String, groupId: String): String =
        baseUrl.trim().trimEnd('/') + "/api/groups/" +
            URLEncoder.encode(groupId, "UTF-8") + "/snapshot"

    private fun request(
        method: String,
        url: String,
        token: String = "",
        body: String? = null,
        baseVersion: Long? = null,
    ): HttpResponse {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.useCaches = false
            conn.setRequestProperty("Accept", "text/plain")
            if (token.isNotBlank()) conn.setRequestProperty("X-Sync-Token", token)
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                if (baseVersion != null) conn.setRequestProperty("X-Base-Version", baseVersion.toString())
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val version = conn.getHeaderField("X-Snapshot-Version")?.toLongOrNull() ?: 0L
            return HttpResponse(code, text, version)
        } finally {
            conn.disconnect()
        }
    }

    fun fetch(baseUrl: String, groupId: String, token: String = ""): SnapshotResponse {
        return try {
            val r = request("GET", snapshotUrl(baseUrl, groupId), token)
            if (r.code == 200) SnapshotResponse(true, r.version, r.body)
            else SnapshotResponse(false, r.version, r.body, "Сервер ответил HTTP ${r.code}: ${r.body.take(200)}")
        } catch (e: Exception) {
            SnapshotResponse(false, 0, "", "Нет связи с сервером: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun push(
        baseUrl: String,
        groupId: String,
        backup: String,
        baseVersion: Long,
        token: String = "",
    ): PushResponse {
        return try {
            val r = request("PUT", snapshotUrl(baseUrl, groupId), token, backup, baseVersion)
            PushResponse(r.code, r.version, r.body)
        } catch (e: Exception) {
            PushResponse(0, 0, "", "Нет связи с сервером: ${e.message ?: e.javaClass.simpleName}")
        }
    }
}

/**
 * Синхронизация локального журнала с сервером.
 * Сценарий: если сервер новее — забираем его копию; иначе отправляем локальную.
 * При конфликте во время отправки (кто-то успел раньше) загружаем версию сервера.
 */
fun JournalStore.syncWithServer(
    baseUrl: String,
    groupId: String = DemoData.GROUP_ID,
    token: String = "",
): SyncResult {
    val base = baseUrl.trim()
    if (base.isEmpty() || base.startsWith("https://your-backend")) {
        return SyncResult(false, "Не указан URL сервера — укажите его в Настройках")
    }
    val effectiveToken = token.ifBlank { authToken }
    val server = SyncClient.fetch(base, groupId, effectiveToken)
    if (!server.ok) return SyncResult(false, server.error, server.version)

    // Сервер новее — принимаем его данные.
    if (server.version > syncVersion) {
        if (server.backup.isBlank() || !importBackup(server.backup)) {
            return SyncResult(false, "Сервер вернул некорректную резервную копию", server.version)
        }
        syncVersion = server.version
        return SyncResult(true, "Получены данные с сервера (версия ${server.version})", server.version)
    }

    // Локальная версия не старше серверной — отправляем свои данные.
    val result = SyncClient.push(base, groupId, exportBackup(), server.version, effectiveToken)
    return when (result.code) {
        200 -> {
            val v = if (result.version > 0) result.version else server.version + 1
            syncVersion = v
            SyncResult(true, "Данные отправлены на сервер (версия $v)", v)
        }
        409 -> {
            if (result.body.isNotBlank() && importBackup(result.body)) {
                val v = result.version.coerceAtLeast(syncVersion)
                syncVersion = v
                SyncResult(true, "Сервер изменился — загружена новейшая версия ($v)", v, conflict = true)
            } else {
                SyncResult(false, "Конфликт версий: сервер вернул некорректные данные", result.version, conflict = true)
            }
        }
        else -> SyncResult(false, "Не удалось отправить данные: HTTP ${result.code} ${result.error}".trim(), result.version)
    }
}

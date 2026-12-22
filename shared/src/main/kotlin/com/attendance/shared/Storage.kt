package com.attendance.shared

import java.time.LocalDate
import java.util.Base64

/*
 * Общие данные для обеих платформ: вкладки по ролям, демо-справочники и
 * единый формат хранения журнала поверх простого key-value (SharedPreferences
 * на Android, java.util.prefs на Windows).
 */

/** Вкладки приложения. Один и тот же набор и порядок на Android и Windows. */
enum class AppTab(val label: String) {
    JOURNAL("Журнал"),
    STATISTICS("Статистика"),
    STUDENTS("Студенты"),
    MANAGEMENT("Состав"),
    ARCHIVE("Архив"),
    REQUESTS("Заявки"),
    SETTINGS("Настройки"),
}

/** Какие вкладки доступны роли. */
fun tabsFor(role: Role): List<AppTab> = when (role) {
    Role.STUDENT -> listOf(AppTab.STATISTICS, AppTab.SETTINGS)
    Role.HEADMAN, Role.TEACHER -> listOf(AppTab.JOURNAL, AppTab.STATISTICS, AppTab.SETTINGS)
    Role.CURATOR, Role.DIRECTOR ->
        listOf(
            AppTab.JOURNAL, AppTab.STATISTICS, AppTab.STUDENTS, AppTab.MANAGEMENT,
            AppTab.ARCHIVE, AppTab.REQUESTS, AppTab.SETTINGS,
        )
}

/** Демонстрационные справочники. */
object DemoData {
    const val GROUP_ID = "ИС-21"
    const val DEFAULT_SUBJECT = "Математика"
    const val DEFAULT_RETENTION_DAYS = 30

    val SUBJECTS: List<String> = listOf(
        "Математика", "Физика", "Информатика", "История", "Химия", "Программирование", "БЖ",
    )

    fun students(groupId: String = GROUP_ID): List<Student> = listOf(
        Student("s1", "Козлова Мария", groupId),
        Student("s2", "Иванов Иван", groupId),
        Student("s3", "Морозов Дмитрий", groupId),
        Student("s4", "Новиков Алексей", groupId),
        Student("s5", "Петрова Анна", groupId),
        Student("s6", "Сидоров Пётр", groupId),
        Student("s7", "Фёдорова Елена", groupId),
        Student("s8", "Волкова Ольга", groupId, isHeadman = true),
    )

    /** Имя пользователя по умолчанию для демо-входа (Desktop входит только по роли). */
    fun defaultUserName(role: Role): String = when (role) {
        Role.STUDENT -> "Козлова Мария"
        Role.HEADMAN -> "Волкова Ольга"
        Role.TEACHER -> "Петров Алексей"
        Role.CURATOR -> "Смирнова Елена"
        Role.DIRECTOR -> "Директор"
    }

    fun teachers(): List<String> = listOf(
        "Петров Алексей", "Козлов Дмитрий", "Фомин Сергей", "Лебедева Ирина",
    )

    fun groups(): List<String> = listOf("ИС-21", "ИС-22", "ИС-23")

    fun curators(): List<String> = listOf("Смирнова Елена", "Борисов Николай")

    fun curatorGroups(curator: String): List<String> = when (curator) {
        "Смирнова Елена" -> listOf("ИС-21", "ИС-22")
        "Борисов Николай" -> listOf("ИС-23")
        else -> emptyList()
    }

    fun groupTeachers(groupId: String): List<String> =
        if (groupId == GROUP_ID) listOf("Петров Алексей", "Козлов Дмитрий") else emptyList()

    fun requests(): List<RegistrationRequest> = listOf(
        RegistrationRequest("r1", "Зайцев Кирилл", "zaitsev@edu.ru", Role.STUDENT, GROUP_ID),
        RegistrationRequest("r2", "Орлова Наталья", "orlova@edu.ru", Role.STUDENT, GROUP_ID),
        RegistrationRequest("r3", "Громов Павел", "gromov@edu.ru", Role.TEACHER),
        RegistrationRequest("r4", "Фёдоров Игорь", "fedorov@edu.ru", Role.CURATOR),
    )
}

/** Минимальное хранилище ключ-значение. */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
    fun allKeys(): Set<String>
}

/**
 * Единый журнал поверх key-value. Формат ключей одинаков на Android и Windows:
 *   marks|<lessonId>|<studentId> = "H=T=C" где буквы P/U/N или "-"
 *   closed|<lessonId>            = "1"
 *   archive                      = строки архива через \n
 *   students|<groupId>           = строки студентов через \n
 */
class JournalStore(private val kv: KeyValueStore) {

    // ------------------------------------------------------------- отметки

    private fun marksKey(lessonId: String, studentId: String) = "marks|$lessonId|$studentId"
    private fun closedKey(lessonId: String) = "closed|$lessonId"
    private fun studentsKey(groupId: String) = "students|$groupId"

    private fun encodeMarks(mark: AttendanceMarks): String =
        listOf(mark.headman, mark.teacher, mark.curator)
            .joinToString("|") { it?.code?.toString() ?: "-" }

    private fun decodeMarks(studentId: String, raw: String?): AttendanceMarks {
        if (raw.isNullOrBlank()) return AttendanceMarks(studentId)
        val parts = raw.split("|")
        fun part(index: Int): AttendanceStatus? = parts.getOrNull(index)?.let { AttendanceStatus.fromCode(it) }
        return AttendanceMarks(studentId, part(0), part(1), part(2))
    }

    fun loadMarks(lesson: Lesson, students: List<Student>): List<AttendanceMarks> =
        students.map { student -> decodeMarks(student.id, kv.get(marksKey(lesson.id, student.id))) }

    fun saveMark(lesson: Lesson, mark: AttendanceMarks) {
        kv.put(marksKey(lesson.id, mark.studentId), encodeMarks(mark))
    }

    fun saveMarks(lesson: Lesson, marks: List<AttendanceMarks>) {
        marks.forEach { mark -> saveMark(lesson, mark) }
    }

    // ------------------------------------------------------------ закрытие

    fun isLessonClosed(lessonId: String): Boolean = kv.get(closedKey(lessonId)) == "1"

    fun markClosed(lessonId: String) {
        kv.put(closedKey(lessonId), "1")
    }

    fun lessonIdsForGroup(groupId: String): List<String> =
        kv.allKeys()
            .asSequence()
            .filter { it.startsWith("marks|") }
            .map { it.removePrefix("marks|").substringBeforeLast("|") }
            .filter { it.startsWith("$groupId/") }
            .distinct()
            .sorted()
            .toList()

    /** Разбор lessonId вида "группа/дата/предмет". */
    private fun parseLessonId(lessonId: String): Lesson? {
        val parts = lessonId.split("/", limit = 3)
        if (parts.size != 3) return null
        val date = runCatching { LocalDate.parse(parts[1]) }.getOrNull() ?: return null
        return Lesson(lessonId, parts[0], parts[2], date)
    }

    /**
     * Закрыть занятие. Возвращает архивную запись или null, если закрыть нельзя
     * (неразрешённые расхождения по AttendanceRules.canClose).
     */
    fun closeLesson(lesson: Lesson, marks: List<AttendanceMarks>, curatorId: String): ArchivedLesson? {
        if (!AttendanceRules.canClose(marks).allowed) return null
        // Фиксируем отметки занятия, чтобы занятие попало в статистику.
        saveMarks(lesson, marks)
        val present = marks.count { it.effective == AttendanceStatus.PRESENT }
        val excused = marks.count { it.effective == AttendanceStatus.EXCUSED }
        val unexcused = marks.count { it.effective == AttendanceStatus.UNEXCUSED }
        val archived = ArchivedLesson(
            id = lesson.id,
            date = lesson.date,
            subject = lesson.subject,
            groupId = lesson.groupId,
            curatorId = curatorId,
            studentCount = marks.size,
            present = present,
            absentExcused = excused,
            absentUnexcused = unexcused,
        )
        val updated = loadArchive().filterNot { it.id == archived.id } + archived
        saveArchive(updated)
        markClosed(lesson.id)
        return archived
    }

    // --------------------------------------------------------------- архив

    private fun encodeArchived(a: ArchivedLesson): String = listOf(
        a.id, a.date.toString(), a.subject, a.groupId, a.curatorId,
        a.studentCount.toString(), a.present.toString(),
        a.absentExcused.toString(), a.absentUnexcused.toString(),
        a.closedAtMillis.toString(),
    ).joinToString("\u001F")

    private fun decodeArchived(line: String): ArchivedLesson? {
        val p = line.split("\u001F")
        if (p.size < 10) return null
        val date = runCatching { LocalDate.parse(p[1]) }.getOrNull() ?: return null
        return ArchivedLesson(
            id = p[0], date = date, subject = p[2], groupId = p[3], curatorId = p[4],
            studentCount = p[5].toIntOrNull() ?: 0,
            present = p[6].toIntOrNull() ?: 0,
            absentExcused = p[7].toIntOrNull() ?: 0,
            absentUnexcused = p[8].toIntOrNull() ?: 0,
            closedAtMillis = p[9].toLongOrNull() ?: 0L,
        )
    }

    fun loadArchive(): List<ArchivedLesson> =
        kv.get("archive")?.lineSequence()?.mapNotNull(::decodeArchived)?.toList() ?: emptyList()

    fun saveArchive(list: List<ArchivedLesson>) {
        kv.put("archive", list.joinToString("\n", transform = ::encodeArchived))
    }

    // ---------------------------------------------------------- статистика

    /** Статистика по каждому студенту группы на основе сохранённых отметок. */
    fun statisticsFor(groupId: String, students: List<Student>): List<Statistics> {
        val lessons = lessonIdsForGroup(groupId).mapNotNull(::parseLessonId)
        return students.map { student ->
            val marks = lessons.map { lesson ->
                decodeMarks(student.id, kv.get(marksKey(lesson.id, student.id)))
            }
            AttendanceRules.statisticsOf(student, marks, lessons.size)
        }
    }

    // ------------------------------------------------------------ студенты

    private fun encodeStudent(student: Student): String = listOf(
        student.id, student.fullName, student.isHeadman.toString(), student.isExpelled.toString(),
    ).joinToString("\u001F")

    private fun decodeStudent(line: String, groupId: String): Student? {
        val p = line.split("\u001F")
        if (p.size < 2 || p[0].isBlank() || p[1].isBlank()) return null
        return Student(
            id = p[0], fullName = p[1], groupId = groupId,
            isHeadman = p.getOrNull(2)?.toBoolean() ?: false,
            isExpelled = p.getOrNull(3)?.toBoolean() ?: false,
        )
    }

    fun loadStudents(groupId: String = DemoData.GROUP_ID): List<Student> {
        val raw = kv.get(studentsKey(groupId))
        if (raw.isNullOrBlank()) {
            return if (groupId == DemoData.GROUP_ID) DemoData.students(groupId) else emptyList()
        }
        return raw.lineSequence().mapNotNull { decodeStudent(it, groupId) }.toList()
    }

    fun saveStudents(groupId: String, students: List<Student>) {
        kv.put(studentsKey(groupId), students.joinToString("\n", transform = ::encodeStudent))
    }

    // ------------------------------------------------------------ заявки

    private fun encodeRequest(r: RegistrationRequest): String = listOf(
        r.id, r.fullName, r.email, r.requestedRole.name,
        r.groupId ?: "-", r.createdAtMillis.toString(), r.status.name,
    ).joinToString("\u001F")

    private fun decodeRequest(line: String): RegistrationRequest? {
        val p = line.split("\u001F")
        if (p.size < 7) return null
        val role = Role.fromName(p[3]) ?: return null
        val status = RequestStatus.entries.firstOrNull { it.name.equals(p[6], true) } ?: RequestStatus.PENDING
        return RegistrationRequest(
            id = p[0], fullName = p[1], email = p[2], requestedRole = role,
            groupId = p[4].takeIf { it != "-" && it.isNotBlank() },
            createdAtMillis = p[5].toLongOrNull() ?: 0L,
            status = status,
        )
    }

    /** Если заявок ещё не сохраняли — отдаём демо-набор. */
    fun loadRequests(): List<RegistrationRequest> {
        val raw = kv.get("requests") ?: return DemoData.requests()
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence().mapNotNull(::decodeRequest).toList()
    }

    fun saveRequests(requests: List<RegistrationRequest>) {
        kv.put("requests", requests.joinToString("\n", transform = ::encodeRequest))
    }

    fun requestsFor(role: Role): List<RegistrationRequest> =
        RolePermissions.visibleRequests(role, loadRequests())

    /** Одобрить заявку (только роль с правом на неё). Студент добавляется в группу. */
    fun approveRequest(requestId: String, approverRole: Role): RegistrationRequest? {
        val requests = loadRequests()
        val request = requests.firstOrNull { it.id == requestId } ?: return null
        if (request.status != RequestStatus.PENDING) return null
        if (!RolePermissions.canApproveRequest(approverRole, request)) return null
        val updated = request.copy(status = RequestStatus.APPROVED)
        saveRequests(requests.map { if (it.id == requestId) updated else it })
        if (request.requestedRole == Role.STUDENT) {
            val groupId = request.groupId ?: DemoData.GROUP_ID
            val students = loadStudents(groupId)
            if (students.none { it.id == request.id }) {
                saveStudents(groupId, students + Student(request.id, request.fullName, groupId))
            }
        }
        return updated
    }

    /** Отклонить заявку (только роль с правом на неё). */
    fun rejectRequest(requestId: String, approverRole: Role): RegistrationRequest? {
        val requests = loadRequests()
        val request = requests.firstOrNull { it.id == requestId } ?: return null
        if (request.status != RequestStatus.PENDING) return null
        if (!RolePermissions.canApproveRequest(approverRole, request)) return null
        val updated = request.copy(status = RequestStatus.REJECTED)
        saveRequests(requests.map { if (it.id == requestId) updated else it })
        return updated
    }

    // -------------------------------------------------- отчисление / хранение

    /** Сколько дней хранить данные отчисленных. Общая настройка обеих платформ. */
    var retentionDays: Int
        get() = kv.get("retention_days")?.toIntOrNull()?.coerceAtLeast(1)
            ?: DemoData.DEFAULT_RETENTION_DAYS
        set(value) { kv.put("retention_days", value.coerceAtLeast(1).toString()) }

    private fun encodeExpelled(e: ExpelledStudent): String = listOf(
        e.studentId, e.fullName, e.groupId, e.expelledOn.toString(), e.keepUntil.toString(),
    ).joinToString("\u001F")

    private fun decodeExpelled(line: String): ExpelledStudent? {
        val p = line.split("\u001F")
        if (p.size < 5) return null
        val expelledOn = runCatching { LocalDate.parse(p[3]) }.getOrNull() ?: return null
        val keepUntil = runCatching { LocalDate.parse(p[4]) }.getOrNull() ?: return null
        return ExpelledStudent(p[0], p[1], p[2], expelledOn, keepUntil)
    }

    fun loadExpelled(): List<ExpelledStudent> =
        kv.get("expelled")?.lineSequence()?.mapNotNull(::decodeExpelled)?.toList() ?: emptyList()

    fun saveExpelled(list: List<ExpelledStudent>) {
        kv.put("expelled", list.joinToString("\n", transform = ::encodeExpelled))
    }

    /** Отчислить студента: убрать из активного списка и запомнить срок хранения. */
    fun expelStudent(
        studentId: String,
        groupId: String = DemoData.GROUP_ID,
        keepDays: Int = retentionDays,
        today: LocalDate = LocalDate.now(),
    ): ExpelledStudent? {
        val students = loadStudents(groupId)
        val target = students.firstOrNull { it.id == studentId } ?: return null
        val expelled = ExpelledStudent(
            studentId = target.id,
            fullName = target.fullName,
            groupId = groupId,
            expelledOn = today,
            keepUntil = today.plusDays(keepDays.toLong().coerceAtLeast(1)),
        )
        saveStudents(groupId, students.filterNot { it.id == studentId })
        saveExpelled(loadExpelled().filterNot { it.studentId == studentId } + expelled)
        return expelled
    }

    /** Восстановить студента из отчисленных обратно в группу. */
    fun restoreStudent(studentId: String): Boolean {
        val expelled = loadExpelled()
        val target = expelled.firstOrNull { it.studentId == studentId } ?: return false
        saveExpelled(expelled.filterNot { it.studentId == studentId })
        val students = loadStudents(target.groupId)
        if (students.none { it.id == target.studentId }) {
            saveStudents(target.groupId, students + Student(target.studentId, target.fullName, target.groupId))
        }
        return true
    }

    /** Удалить записи отчисленных, срок хранения которых истёк. Возвращает число удалённых. */
    fun cleanupExpired(today: LocalDate = LocalDate.now()): Int {
        val expelled = loadExpelled()
        val kept = expelled.filter { !it.keepUntil.isBefore(today) }
        if (kept.size != expelled.size) saveExpelled(kept)
        return expelled.size - kept.size
    }

    // -------------------------------------------- преподаватели и состав

    private fun groupTeachersKey(groupId: String) = "group_teachers|$groupId"

    fun loadTeachers(): List<String> {
        val raw = kv.get("teachers") ?: return DemoData.teachers()
        return raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun saveTeachers(list: List<String>) {
        kv.put("teachers", list.joinToString("\n"))
    }

    /** Добавить преподавателя в общий список. Ложь, если имя пустое или уже есть. */
    fun addTeacher(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        val list = loadTeachers()
        if (list.any { it.equals(trimmed, ignoreCase = true) }) return false
        saveTeachers(list + trimmed)
        return true
    }

    fun loadGroupTeachers(groupId: String = DemoData.GROUP_ID): List<String> {
        val raw = kv.get(groupTeachersKey(groupId))
            ?: return DemoData.groupTeachers(groupId).filter { it in loadTeachers() }
        return raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun saveGroupTeachers(groupId: String, teachers: List<String>) {
        kv.put(groupTeachersKey(groupId), teachers.joinToString("\n"))
    }

    /** Назначить преподавателя на группу. Ложь, если уже назначен. */
    fun assignTeacherToGroup(groupId: String, teacher: String): Boolean {
        val list = loadGroupTeachers(groupId)
        if (list.any { it.equals(teacher, ignoreCase = true) }) return false
        saveGroupTeachers(groupId, list + teacher)
        return true
    }

    fun removeTeacherFromGroup(groupId: String, teacher: String) {
        saveGroupTeachers(groupId, loadGroupTeachers(groupId).filterNot { it.equals(teacher, ignoreCase = true) })
    }

    // ------------------------------------------------- группы и кураторы

    fun loadGroups(): List<String> {
        val raw = kv.get("groups") ?: return DemoData.groups()
        return raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun saveGroups(list: List<String>) {
        kv.put("groups", list.joinToString("\n"))
    }

    /** Создать новую группу. Ложь, если имя пустое или уже есть. */
    fun createGroup(name: String): Boolean {
        val groupName = name.trim()
        if (groupName.isEmpty() || loadGroups().any { it.equals(groupName, ignoreCase = true) }) return false
        saveGroups(loadGroups() + groupName)
        saveStudents(groupName, emptyList())
        saveGroupTeachers(groupName, emptyList())
        return true
    }

    fun loadCurators(): List<String> {
        val raw = kv.get("curators") ?: return DemoData.curators()
        return raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun saveCurators(list: List<String>) {
        kv.put("curators", list.joinToString("\n"))
    }

    fun loadCuratorGroups(curator: String): List<String> {
        val raw = kv.get("curator_groups|$curator") ?: return DemoData.curatorGroups(curator)
        return raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun saveCuratorGroups(curator: String, groups: List<String>) {
        kv.put("curator_groups|$curator", groups.joinToString("\n"))
    }

    /** Назначить куратора на существующую группу. Ложь, если уже назначен. */
    fun assignCuratorToGroup(curator: String, groupId: String): Boolean {
        if (loadGroups().none { it == groupId }) return false
        val list = loadCuratorGroups(curator)
        if (list.any { it == groupId }) return false
        saveCuratorGroups(curator, list + groupId)
        return true
    }

    fun removeCuratorFromGroup(curator: String, groupId: String): Boolean {
        val list = loadCuratorGroups(curator)
        if (list.none { it == groupId }) return false
        saveCuratorGroups(curator, list.filterNot { it == groupId })
        return true
    }

    /** Группы, доступные роли с учётом назначений кураторов. */
    fun groupsForRole(role: Role, userName: String): List<String> = when (role) {
        Role.DIRECTOR -> loadGroups()
        Role.CURATOR -> loadCuratorGroups(userName).filter { it in loadGroups() }.ifEmpty { listOf(currentGroup) }
        Role.STUDENT -> listOf(currentGroup)
        else -> loadGroups()
    }

    /** Локальная версия последней синхронизации с сервером (в резервную копию не входит). */
    var syncVersion: Long
        get() = kv.get("sync_version")?.toLongOrNull() ?: 0L
        set(value) { kv.put("sync_version", value.toString()) }

    /** Токен сессии сервера (только локально, в резервную копию не входит). */
    var authToken: String
        get() = kv.get("auth_token") ?: ""
        set(value) {
            if (value.isBlank()) kv.remove("auth_token") else kv.put("auth_token", value)
        }

    /** Текущая выбранная учебная группа (не входит в резервную копию). */
    var currentGroup: String
        get() = kv.get("current_group")?.takeIf { it.isNotBlank() } ?: DemoData.GROUP_ID
        set(value) { kv.put("current_group", value.trim()) }

    // ------------------------------------------------- резервная копия

    private fun isJournalKey(key: String): Boolean =
        key.startsWith("marks|") || key.startsWith("closed|") || key.startsWith("students|") ||
            key.startsWith("group_teachers|") || key.startsWith("curator_groups|") ||
            key == "archive" || key == "requests" || key == "teachers" ||
            key == "groups" || key == "curators" || key == "expelled" || key == "retention_days"

    /**
     * Экспорт всего журнала в текстовый формат (одинаков на Android и Windows).
     * Строки: base64(ключ)=base64(значение). Подходит для резервной копии и sync.
     */
    fun exportBackup(): String {
        val sb = StringBuilder(BACKUP_HEADER).append('\n')
        val encoder = Base64.getEncoder()
        kv.allKeys().filter(::isJournalKey).sorted().forEach { key ->
            val value = kv.get(key) ?: return@forEach
            sb.append(encoder.encodeToString(key.toByteArray(Charsets.UTF_8))).append('\t')
                .append(encoder.encodeToString(value.toByteArray(Charsets.UTF_8))).append('\n')
        }
        return sb.toString()
    }

    /**
     * Импорт резервной копии. Сначала проверяет весь файл; при ошибке данные не меняются.
     */
    fun importBackup(data: String): Boolean {
        val lines = data.replace("\r\n", "\n").trimEnd('\n', '\r').lines()
        if (lines.firstOrNull() != BACKUP_HEADER) return false
        val decoder = Base64.getDecoder()
        val parsed = linkedMapOf<String, String>()
        for (line in lines.drop(1)) {
            if (line.isBlank()) continue
            val tab = line.indexOf('\t')
            if (tab <= 0) return false
            val key = runCatching { String(decoder.decode(line.substring(0, tab).trim()), Charsets.UTF_8) }.getOrNull() ?: return false
            val value = runCatching { String(decoder.decode(line.substring(tab + 1).trim()), Charsets.UTF_8) }.getOrNull() ?: return false
            if (!isJournalKey(key)) return false
            parsed[key] = value
        }
        kv.allKeys().filter(::isJournalKey).forEach { key ->
            if (key !in parsed) kv.remove(key)
        }
        parsed.forEach { (key, value) -> kv.put(key, value) }
        return true
    }

    companion object {
        const val BACKUP_HEADER = "ATTENDANCE_JOURNAL_BACKUP_V1"
    }
}

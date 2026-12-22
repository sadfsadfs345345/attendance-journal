package com.attendance.shared

import java.time.LocalDate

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
    ARCHIVE("Архив"),
    REQUESTS("Заявки"),
    SETTINGS("Настройки"),
}

/** Какие вкладки доступны роли. */
fun tabsFor(role: Role): List<AppTab> = when (role) {
    Role.STUDENT -> listOf(AppTab.STATISTICS, AppTab.SETTINGS)
    Role.HEADMAN, Role.TEACHER -> listOf(AppTab.JOURNAL, AppTab.STATISTICS, AppTab.SETTINGS)
    Role.CURATOR, Role.DIRECTOR ->
        listOf(AppTab.JOURNAL, AppTab.STATISTICS, AppTab.STUDENTS, AppTab.ARCHIVE, AppTab.REQUESTS, AppTab.SETTINGS)
}

/** Демонстрационные справочники. */
object DemoData {
    const val GROUP_ID = "ИС-21"
    const val DEFAULT_SUBJECT = "Математика"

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
}

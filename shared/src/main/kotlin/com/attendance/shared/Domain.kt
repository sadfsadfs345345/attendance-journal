package com.attendance.shared

import java.time.LocalDate

/*
 * Единая модель данных журнала посещаемости.
 *
 * Этот каталог компилируется в ОБА приложения — Android и Windows — через
 * srcDir в их build.gradle.kts. Здесь нет ни Compose, ни Android API:
 * только чистый Kotlin и java.time (доступен с minSdk 26).
 *
 * Правило: ни одна платформа не заводит собственные копии этих типов.
 */

/** Роль пользователя. */
enum class Role(val displayName: String, val shortName: String) {
    STUDENT("Студент", "Студент"),
    HEADMAN("Староста", "С-Старосты"),
    TEACHER("Учитель", "Учитель"),
    CURATOR("Куратор", "Куратор"),
    DIRECTOR("Директор", "Директор");

    val isStaff: Boolean get() = this != STUDENT && this != HEADMAN

    companion object {
        fun fromName(name: String): Role? = entries.firstOrNull { it.name.equals(name.trim(), true) }
    }
}

/**
 * Статус посещаемости. Ровно три значения — как в прототипе (П / У / Н).
 *
 * [code] — однобуквенный код для хранения и CSV.
 * [emoji] — настоящая иконка; раньше в это поле ошибочно писали «УП»/«НП».
 */
enum class AttendanceStatus(val code: Char, val label: String, val short: String, val emoji: String) {
    PRESENT('P', "Присутствует", "Прис.", "✅"),
    EXCUSED('U', "Уважительная причина", "Уваж.", "🟡"),
    UNEXCUSED('N', "Неуважительная причина", "Неув.", "❌");

    companion object {
        fun fromCode(code: Char): AttendanceStatus? = entries.firstOrNull { it.code == code }

        fun fromCode(code: String): AttendanceStatus? =
            code.firstOrNull()?.let { fromCode(it) }

        fun fromName(name: String): AttendanceStatus? = entries.firstOrNull { it.name.equals(name.trim(), true) }
    }
}

/** Студент. [id] — строковый, общий для обеих платформ. */
data class Student(
    val id: String,
    val fullName: String,
    val groupId: String,
    val isHeadman: Boolean = false,
    val isExpelled: Boolean = false,
) {
    val firstName: String get() = fullName.trim().substringBefore(' ')
}

/** Учебная группа. */
data class Group(
    val id: String,
    val name: String,
    val curatorId: String? = null,
    val teacherIds: List<String> = emptyList(),
    val studentIds: List<String> = emptyList(),
)

/** Занятие: группа + предмет + дата. [id] стабилен и используется как ключ синхронизации. */
data class Lesson(
    val id: String,
    val groupId: String,
    val subject: String,
    val date: LocalDate,
) {
    /** Ключ для локального хранилища: дата в ISO + предмет. */
    val storageKey: String get() = "$date|${subject.trim()}"

    companion object {
        fun makeId(groupId: String, subject: String, date: LocalDate): String =
            "$groupId/${date}/${subject.trim()}"
    }
}

/**
 * Отметки одного студента за занятие — сердце сценария.
 *
 * Три независимые отметки: староста, учитель, куратор. Куратор выставляет
 * итоговую, разрешая расхождения между первыми двумя.
 */
data class AttendanceMarks(
    val studentId: String,
    val headman: AttendanceStatus? = null,
    val teacher: AttendanceStatus? = null,
    val curator: AttendanceStatus? = null,
) {
    /** Отметка старосты выставлена? (нужно для баннера «без отметки старосты»). */
    val isMarkedByHeadman: Boolean get() = headman != null

    /** Итоговый статус: приоритет у куратора, затем учителя, затем старосты. */
    val effective: AttendanceStatus
        get() = curator ?: teacher ?: headman ?: AttendanceStatus.PRESENT

    /** Расхождение между старостой и учителем ещё не разрешено куратором. */
    val hasConflict: Boolean
        get() = headman != null && teacher != null && headman != teacher && curator == null
}

/** Аудит-запись: кто, когда и какую отметку поставил. */
data class AttendanceRecord(
    val lessonId: String,
    val studentId: String,
    val status: AttendanceStatus,
    val markedByRole: Role,
    val timestampMillis: Long = System.currentTimeMillis(),
    val note: String? = null,
)

/** Сводная статистика по студенту. */
data class Statistics(
    val studentId: String,
    val studentName: String,
    val totalLessons: Int,
    val present: Int,
    val absentExcused: Int,
    val absentUnexcused: Int,
) {
    val attendancePercent: Int
        get() = if (totalLessons <= 0) 100 else (present * 100) / totalLessons

    val isAtRisk: Boolean get() = attendancePercent < AttendanceRules.MIN_ATTENDANCE_PERCENT

    val risk: RiskLevel get() = AttendanceRules.riskOf(absentUnexcused)
}

/** Уровень риска отчисления — совпадает с порогами прототипа (25+ / 30+). */
enum class RiskLevel { SAFE, WARNING, CRITICAL }

/** Закрытое занятие в архиве. Одна реализация на все платформы. */
data class ArchivedLesson(
    val id: String,
    val date: LocalDate,
    val subject: String,
    val groupId: String,
    val curatorId: String,
    val studentCount: Int,
    val present: Int,
    val absentExcused: Int,
    val absentUnexcused: Int,
    val closedAtMillis: Long = System.currentTimeMillis(),
)

/** Заявка на регистрацию от студента/учителя/куратора. */
data class RegistrationRequest(
    val id: String,
    val fullName: String,
    val email: String,
    val requestedRole: Role,
    val groupId: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val status: RequestStatus = RequestStatus.PENDING,
)

enum class RequestStatus { PENDING, APPROVED, REJECTED }

/** Отчисленный студент с датой автоматической очистки. */
data class ExpelledStudent(
    val studentId: String,
    val fullName: String,
    val groupId: String,
    val expelledOn: LocalDate,
    val keepUntil: LocalDate,
)

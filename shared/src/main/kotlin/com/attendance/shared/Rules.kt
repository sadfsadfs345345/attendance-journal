package com.attendance.shared

/*
 * Бизнес-правила журнала. Никаких платформенных зависимостей — этот файл
 * одинаково исполняется в Android и Windows и полностью покрыт тестами
 * (см. shared/src/test/kotlin/.../RulesTest.kt).
 *
 * Здесь живут все решения, которые раньше были размазаны по UI-коду обеих
 * платформ: что считать расхождением, можно ли закрыть занятие, когда студент
 * в зоне риска и как выглядит CSV.
 */

object AttendanceRules {

    /** Порог предупреждения по неуважительным пропускам (из прототипа). */
    const val WARNING_THRESHOLD = 25

    /** Порог риска отчисления. */
    const val CRITICAL_THRESHOLD = 30

    /** Минимальный процент посещаемости. */
    const val MIN_ATTENDANCE_PERCENT = 75

    // ---------------------------------------------------------------- риски

    fun riskOf(absentUnexcused: Int): RiskLevel = when {
        absentUnexcused >= CRITICAL_THRESHOLD -> RiskLevel.CRITICAL
        absentUnexcused >= WARNING_THRESHOLD -> RiskLevel.WARNING
        else -> RiskLevel.SAFE
    }

    fun attendancePercent(present: Int, total: Int): Int =
        if (total <= 0) 100 else (present * 100) / total

    // ------------------------------------------------------------ конфликты

    /** Все неразрешённые расхождения староста ↔ учитель. */
    fun conflicts(marks: List<AttendanceMarks>): List<AttendanceMarks> =
        marks.filter { it.hasConflict }

    fun hasConflicts(marks: List<AttendanceMarks>): Boolean = marks.any { it.hasConflict }

    /** Студенты, которых староста не отметил вовсе. */
    fun unfilledByHeadman(marks: List<AttendanceMarks>): List<AttendanceMarks> =
        marks.filter { !it.isMarkedByHeadman }

    /** Куратор принимает отметку старосты как итоговую. */
    fun acceptHeadman(mark: AttendanceMarks): AttendanceMarks =
        mark.copy(curator = mark.headman ?: AttendanceStatus.PRESENT)

    /** Куратор принимает отметку учителя как итоговую. */
    fun acceptTeacher(mark: AttendanceMarks): AttendanceMarks =
        mark.copy(curator = mark.teacher ?: AttendanceStatus.PRESENT)

    /** Куратор ставит свою отметку напрямую. */
    fun setByCurator(mark: AttendanceMarks, status: AttendanceStatus): AttendanceMarks =
        mark.copy(curator = status)

    // ------------------------------------------------------- закрытие занятия

    /**
     * Можно ли закрыть занятие.
     *
     * Правило из плана: закрытие запрещено, пока есть неразрешённые
     * расхождения. Неотмеченные старостой студенты — предупреждение, а не
     * запрет (куратор вправе закрыть, если расхождений нет).
     */
    fun canClose(marks: List<AttendanceMarks>): CloseDecision {
        if (marks.isEmpty()) {
            return CloseDecision(
                allowed = false,
                blockedBy = CloseBlock.NO_STUDENTS,
                unresolvedStudentIds = emptyList(),
                unfilledStudentIds = emptyList(),
                warnings = emptyList(),
            )
        }
        val unresolved = conflicts(marks).map { it.studentId }
        val unfilled = unfilledByHeadman(marks).map { it.studentId }
        val warnings = buildList {
            if (unfilled.isNotEmpty()) add(CloseWarning.HEADMAN_NOT_FILLED)
        }
        return CloseDecision(
            allowed = unresolved.isEmpty(),
            blockedBy = if (unresolved.isEmpty()) null else CloseBlock.UNRESOLVED_CONFLICTS,
            unresolvedStudentIds = unresolved,
            unfilledStudentIds = unfilled,
            warnings = warnings,
        )
    }

    // ---------------------------------------------------------- статистика

    /** Считает статистику по каждому студенту из его отметок. */
    fun statisticsOf(student: Student, marks: List<AttendanceMarks>, totalLessons: Int): Statistics {
        var present = 0
        var excused = 0
        var unexcused = 0
        for (mark in marks) {
            when (mark.effective) {
                AttendanceStatus.PRESENT -> present++
                AttendanceStatus.EXCUSED -> excused++
                AttendanceStatus.UNEXCUSED -> unexcused++
            }
        }
        return Statistics(
            studentId = student.id,
            studentName = student.fullName,
            totalLessons = if (totalLessons > 0) totalLessons else marks.size,
            present = present,
            absentExcused = excused,
            absentUnexcused = unexcused,
        )
    }

    /** Сортировка как в прототипе: сначала 30+, затем 25+, затем по имени. */
    fun sortByRisk(stats: List<Statistics>): List<Statistics> = stats.sortedWith(
        compareBy<Statistics> {
            when (it.risk) {
                RiskLevel.CRITICAL -> 0
                RiskLevel.WARNING -> 1
                RiskLevel.SAFE -> 2
            }
        }.thenBy { it.studentName },
    )

    // ---------------------------------------------------------------- CSV

    /** Экранирование поля по RFC 4180: кавычки, запятые и переводы строк. */
    fun csvField(value: String): String {
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) "\"" + value.replace("\"", "\"\"") + "\"" else value
    }

    /** Экспорт журнала в CSV. Заголовок и порядок строк одинаковы на обеих платформах. */
    fun toCsv(stats: List<Statistics>, groupName: String = ""): String {
        val sb = StringBuilder()
        sb.append("Группа,").append(csvField(groupName)).append('\n')
        sb.append("Студент,Всего занятий,Присутствовал,Уважительных,Неуважительных,Процент,Риск\n")
        for (s in stats) {
            sb.append(csvField(s.studentName)).append(',')
                .append(s.totalLessons).append(',')
                .append(s.present).append(',')
                .append(s.absentExcused).append(',')
                .append(s.absentUnexcused).append(',')
                .append(s.attendancePercent).append("%,,")
                .append(s.risk.name)
                .append('\n')
        }
        return sb.toString()
    }

    /** CSV одного занятия: дата, предмет, студент, итоговая отметка. */
    fun lessonCsv(lesson: Lesson, students: List<Student>, marks: List<AttendanceMarks>): String {
        val byId = marks.associateBy { it.studentId }
        val sb = StringBuilder("Дата,Предмет,Студент,Статус\n")
        for (student in students) {
            val status = byId[student.id]?.effective ?: AttendanceStatus.PRESENT
            sb.append(csvField(lesson.date.toString())).append(',')
                .append(csvField(lesson.subject)).append(',')
                .append(csvField(student.fullName)).append(',')
                .append(csvField(status.label)).append('\n')
        }
        return sb.toString()
    }
}

/** Причина, по которой занятие нельзя закрыть. */
enum class CloseBlock {
    NO_STUDENTS,
    UNRESOLVED_CONFLICTS,
}

/** Предупреждение при закрытии: не блокирует, но показывается куратору. */
enum class CloseWarning {
    HEADMAN_NOT_FILLED,
}

/** Решение о закрытии занятия. */
data class CloseDecision(
    val allowed: Boolean,
    val blockedBy: CloseBlock?,
    val unresolvedStudentIds: List<String>,
    val unfilledStudentIds: List<String>,
    val warnings: List<CloseWarning>,
) {
    val hasWarnings: Boolean get() = warnings.isNotEmpty()
}

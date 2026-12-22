package com.attendance.shared

import java.time.LocalDate
import kotlin.system.exitProcess

/*
 * Самодостаточный прогон правил без JUnit и Android SDK:
 *   kotlinc ... -include-runtime -d rules.jar && java -jar rules.jar
 * Ненулевой код возврата означает проваленный тест.
 */

private var passed = 0
private var failed = 0

private fun ok(name: String, condition: Boolean, detail: String = "") {
    if (condition) {
        passed++
        println("PASS  $name")
    } else {
        failed++
        println("FAIL  $name" + if (detail.isNotEmpty()) "   → $detail" else "")
    }
}

private fun eq(name: String, actual: Any?, expected: Any?) =
    ok(name, actual == expected, "получено=$actual ожидалось=$expected")

fun main() {
    // --- статусы
    eq("код P → PRESENT", AttendanceStatus.fromCode('P'), AttendanceStatus.PRESENT)
    eq("код u → EXCUSED (регистр не важен по смыслу)", AttendanceStatus.fromCode("U"), AttendanceStatus.EXCUSED)
    eq("код N → UNEXCUSED", AttendanceStatus.fromCode('N'), AttendanceStatus.UNEXCUSED)
    eq("неизвестный код → null", AttendanceStatus.fromCode('X'), null)
    eq("имя PRESENT → статус", AttendanceStatus.fromName("PRESENT"), AttendanceStatus.PRESENT)
    ok(
        "emoji — настоящая иконка, а не текст статуса",
        AttendanceStatus.EXCUSED.emoji != "УП" && AttendanceStatus.UNEXCUSED.emoji != "НП",
        "EXCUSED=${AttendanceStatus.EXCUSED.emoji}",
    )

    // --- конфликты
    val clean = AttendanceMarks("s1", AttendanceStatus.PRESENT, AttendanceStatus.PRESENT)
    val conflict = AttendanceMarks("s2", AttendanceStatus.PRESENT, AttendanceStatus.UNEXCUSED)
    ok("совпадение отметок — не расхождение", !clean.hasConflict)
    ok("разные отметки — расхождение", conflict.hasConflict)
    eq("эффективный статус до разрешения — от учителя", conflict.effective, AttendanceStatus.UNEXCUSED)

    val acceptedTeacher = AttendanceRules.acceptTeacher(conflict)
    ok("после «принять учителя» расхождение снято", !acceptedTeacher.hasConflict)
    eq("итоговая отметка = отметка учителя", acceptedTeacher.effective, AttendanceStatus.UNEXCUSED)
    eq("куратор записан как итоговый", acceptedTeacher.curator, AttendanceStatus.UNEXCUSED)

    val acceptedHeadman = AttendanceRules.acceptHeadman(conflict)
    eq("«принять старосту» даёт PRESENT", acceptedHeadman.effective, AttendanceStatus.PRESENT)

    eq("подсчёт расхождений", AttendanceRules.conflicts(listOf(clean, conflict)).size, 1)

    // --- закрытие занятия
    val blocked = AttendanceRules.canClose(listOf(clean, conflict))
    ok("закрытие запрещено при расхождениях", !blocked.allowed)
    eq("причина запрета", blocked.blockedBy, CloseBlock.UNRESOLVED_CONFLICTS)
    eq("в списке неразрешённых ровно один", blocked.unresolvedStudentIds, listOf("s2"))

    val resolved = AttendanceStatus.PRESENT
    val okDecision = AttendanceRules.canClose(listOf(clean, conflict.copy(curator = resolved)))
    ok("закрытие разрешено после разрешения", okDecision.allowed)
    eq("причина запрета отсутствует", okDecision.blockedBy, null)
    ok("предупреждений нет", !okDecision.hasWarnings)

    val empty = AttendanceRules.canClose(emptyList())
    ok("пустой список — закрыть нельзя", !empty.allowed)
    eq("причина — нет студентов", empty.blockedBy, CloseBlock.NO_STUDENTS)

    val unmarked = AttendanceMarks("s3")
    val warnOnly = AttendanceRules.canClose(listOf(clean, unmarked))
    ok("без отметки старосты закрыть можно", warnOnly.allowed)
    ok("но с предупреждением", warnOnly.warnings.contains(CloseWarning.HEADMAN_NOT_FILLED))
    eq("неотмеченных — один", warnOnly.unfilledStudentIds, listOf("s3"))

    // --- риски
    eq("24 пропуска — SAFE", AttendanceRules.riskOf(24), RiskLevel.SAFE)
    eq("25 пропусков — WARNING", AttendanceRules.riskOf(25), RiskLevel.WARNING)
    eq("29 пропусков — WARNING", AttendanceRules.riskOf(29), RiskLevel.WARNING)
    eq("30 пропусков — CRITICAL", AttendanceRules.riskOf(30), RiskLevel.CRITICAL)
    eq("процент 3 из 4", AttendanceRules.attendancePercent(3, 4), 75)
    eq("процент при нуле занятий", AttendanceRules.attendancePercent(0, 0), 100)

    val risk = Statistics("s2", "Иванов Иван", 10, 6, 1, 3)
    eq("процент в статистике", risk.attendancePercent, 60)
    ok("ниже 75% — в зоне риска", risk.isAtRisk)

    // --- сортировка
    val list = listOf(
        Statistics("a", "Без риска", 10, 10, 0, 1),
        Statistics("b", "Критический", 10, 5, 0, 31),
        Statistics("c", "Предупреждение", 10, 8, 0, 26),
    )
    eq(
        "сортировка по риску",
        AttendanceRules.sortByRisk(list).map { it.studentName },
        listOf("Критический", "Предупреждение", "Без риска"),
    )

    // --- статистика из отметок
    val student = Student("s2", "Иванов Иван", "ИС-21")
    val marks = listOf(
        AttendanceMarks("s2", curator = AttendanceStatus.PRESENT),
        AttendanceMarks("s2", curator = AttendanceStatus.PRESENT),
        AttendanceMarks("s2", curator = AttendanceStatus.EXCUSED),
        AttendanceMarks("s2", curator = AttendanceStatus.UNEXCUSED),
    )
    val stat = AttendanceRules.statisticsOf(student, marks, 4)
    eq("присутствий", stat.present, 2)
    eq("уважительных", stat.absentExcused, 1)
    eq("неуважительных", stat.absentUnexcused, 1)
    eq("процент", stat.attendancePercent, 50)

    // --- CSV
    eq("простое поле без кавычек", AttendanceRules.csvField("Иванов"), "Иванов")
    eq("поле с запятой в кавычках", AttendanceRules.csvField("Иванов, Иван"), "\"Иванов, Иван\"")
    eq("кавычки удваиваются", AttendanceRules.csvField("Он сказал \"да\""), "\"Он сказал \"\"да\"\"\"")
    val csv = AttendanceRules.toCsv(listOf(stat), "ИС-21")
    ok("CSV содержит заголовок", csv.startsWith("Группа,ИС-21\n"))
    ok("CSV содержит строку студента", csv.contains("Иванов Иван,4,2,1,1,50%,,"), csv.lines().getOrNull(2) ?: "")

    // --- занятие и ключ хранения
    val lesson = Lesson(Lesson.makeId("ИС-21", "Математика", LocalDate.of(2026, 9, 20)), "ИС-21", "Математика", LocalDate.of(2026, 9, 20))
    eq("ключ хранения", lesson.storageKey, "2026-09-20|Математика")
    eq("id занятия", lesson.id, "ИС-21/2026-09-20/Математика")

    println()
    println("Итого: $passed прошло, $failed упало")
    if (failed > 0) exitProcess(1)
}

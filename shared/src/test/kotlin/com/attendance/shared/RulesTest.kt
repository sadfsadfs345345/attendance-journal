package com.attendance.shared

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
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

    // --- JournalStore: единый формат хранения
    val kv = InMemoryStore()
    val store = JournalStore(kv)
    val groupId = DemoData.GROUP_ID
    val students = store.loadStudents(groupId)
    eq("демо-студентов 8", students.size, 8)

    var storeMarks = store.loadMarks(lesson, students)
    eq("по умолчанию отметок нет", storeMarks[0].headman, null)
    storeMarks = storeMarks.mapIndexed { i, m ->
        if (i == 0) m.copy(headman = AttendanceStatus.PRESENT, teacher = AttendanceStatus.UNEXCUSED) else m
    }
    store.saveMarks(lesson, storeMarks)
    val loaded = store.loadMarks(lesson, students)
    eq("сохранение/чтение headman", loaded[0].headman, AttendanceStatus.PRESENT)
    eq("сохранение/чтение teacher", loaded[0].teacher, AttendanceStatus.UNEXCUSED)
    ok("после чтения конфликт сохраняется", loaded[0].hasConflict)

    eq("closeLesson при конфликте возвращает null", store.closeLesson(lesson, loaded, "Куратор"), null)
    ok("занятие не помечено закрытым", !store.isLessonClosed(lesson.id))
    eq("архив пуст", store.loadArchive().size, 0)

    val storeResolved = loaded.mapIndexed { i, m -> if (i == 0) AttendanceRules.acceptTeacher(m) else m }
    store.saveMarks(lesson, storeResolved)
    val archived = store.closeLesson(lesson, storeResolved, "Куратор")
    ok("после разрешения занятие закрывается", archived != null)
    ok("занятие помечено закрытым", store.isLessonClosed(lesson.id))
    eq("в архиве одна запись", store.loadArchive().size, 1)
    eq("архив сохранил дату", store.loadArchive()[0].date, LocalDate.of(2026, 9, 20))
    eq("архив сохранил предмет", store.loadArchive()[0].subject, "Математика")
    eq("архив посчитал неуваж.", store.loadArchive()[0].absentUnexcused, 1)

    val store2 = JournalStore(kv)
    eq("архив переживает перезапуск", store2.loadArchive().size, 1)
    ok("признак закрытия переживает перезапуск", store2.isLessonClosed(lesson.id))

    val stats = store2.statisticsFor(groupId, students)
    eq("статистика по 8 студентам", stats.size, 8)
    eq("у первого одно неуваж.", stats[0].absentUnexcused, 1)
    eq("процент первого 0%", stats[0].attendancePercent, 0)
    eq("у второго 100%", stats[1].attendancePercent, 100)

    val newStudents = students + Student("s9", "Новый Студент", groupId)
    store2.saveStudents(groupId, newStudents)
    eq("студенты переживают перезапуск", JournalStore(kv).loadStudents(groupId).size, 9)

    eq("вкладки студента", tabsFor(Role.STUDENT).map { it.label }, listOf("Статистика", "Настройки"))
    ok("вкладки куратора содержат журнал и архив", tabsFor(Role.CURATOR).containsAll(listOf(AppTab.JOURNAL, AppTab.ARCHIVE)))

    // --- права доступа по ролям
    ok("староста может отмечать", RolePermissions.canEditJournal(Role.HEADMAN))
    ok("учитель может отмечать", RolePermissions.canEditJournal(Role.TEACHER))
    ok("куратор может отмечать", RolePermissions.canEditJournal(Role.CURATOR))
    ok("студент не может отмечать", !RolePermissions.canEditJournal(Role.STUDENT))
    ok("директор не может отмечать", !RolePermissions.canEditJournal(Role.DIRECTOR))
    ok("закрывать занятие может только куратор",
        RolePermissions.canCloseLesson(Role.CURATOR) &&
            !RolePermissions.canCloseLesson(Role.TEACHER) &&
            !RolePermissions.canCloseLesson(Role.DIRECTOR))
    ok("статистику группы видит не только студент", RolePermissions.canViewAllStatistics(Role.TEACHER))
    ok("студент не видит статистику группы", !RolePermissions.canViewAllStatistics(Role.STUDENT))

    // --- заявки: видимость и обработка
    val rkv = InMemoryStore()
    val rstore = JournalStore(rkv)
    val allRequests = rstore.loadRequests()
    eq("демо-заявок 4", allRequests.size, 4)
    eq("куратор видит 2 заявки студентов", rstore.requestsFor(Role.CURATOR).size, 2)
    eq("директор видит 2 заявки учителя и куратора", rstore.requestsFor(Role.DIRECTOR).size, 2)
    eq("учитель не видит заявок", rstore.requestsFor(Role.TEACHER).size, 0)
    eq("куратор не может одобрить заявку учителя",
        rstore.approveRequest("r3", Role.CURATOR), null)
    val approvedStudent = rstore.approveRequest("r1", Role.CURATOR)
    ok("куратор одобрил заявку студента", approvedStudent?.status == RequestStatus.APPROVED)
    ok("студент добавлен в группу", rstore.loadStudents(DemoData.GROUP_ID).any { it.fullName == "Зайцев Кирилл" })
    eq("повторно одобрить нельзя", rstore.approveRequest("r1", Role.CURATOR), null)
    val rejectedTeacher = rstore.rejectRequest("r3", Role.DIRECTOR)
    ok("директор отклонил заявку учителя", rejectedTeacher?.status == RequestStatus.REJECTED)
    ok("заявки переживают перезапуск", JournalStore(rkv).loadRequests().first { it.id == "r1" }.status == RequestStatus.APPROVED)

    // --- отчисление, восстановление, автоочистка
    val ekv = InMemoryStore()
    val estore = JournalStore(ekv)
    eq("срок хранения по умолчанию", estore.retentionDays, 30)
    estore.retentionDays = 14
    eq("срок хранения сохраняется", JournalStore(ekv).retentionDays, 14)
    val day = LocalDate.of(2026, 12, 22)
    val expelled1 = estore.expelStudent("s1", DemoData.GROUP_ID, keepDays = 30, today = day)
    ok("студент отчислен", expelled1 != null)
    eq("дата окончания хранения", expelled1?.keepUntil, LocalDate.of(2027, 1, 21))
    eq("активных студентов стало 7", estore.loadStudents(DemoData.GROUP_ID).size, 7)
    eq("отчисленных 1", estore.loadExpelled().size, 1)
    ok("отчисленный переживает перезапуск", JournalStore(ekv).loadExpelled().size == 1)
    ok("восстановление возвращает студента", estore.restoreStudent("s1"))
    eq("активных снова 8", estore.loadStudents(DemoData.GROUP_ID).size, 8)
    eq("отчисленных снова 0", estore.loadExpelled().size, 0)
    ok("восстановить несуществующего нельзя", !estore.restoreStudent("nope"))

    estore.expelStudent("s2", DemoData.GROUP_ID, keepDays = 5, today = day)
    eq("просроченная запись удаляется", estore.cleanupExpired(today = day.plusDays(6)), 1)
    eq("после очистки отчисленных нет", estore.loadExpelled().size, 0)
    ok("активный студент s2 не вернулся автоматически", estore.loadStudents(DemoData.GROUP_ID).none { it.id == "s2" })

    // --- преподаватели и состав группы
    val tkv = InMemoryStore()
    val tstore = JournalStore(tkv)
    eq("демо-преподавателей 4", tstore.loadTeachers().size, 4)
    eq("на группе назначено 2 преподавателя", tstore.loadGroupTeachers(DemoData.GROUP_ID).size, 2)
    ok("добавление нового преподавателя", tstore.addTeacher("Новиков Пётр"))
    ok("повторное добавление отклонено", !tstore.addTeacher("Новиков Пётр"))
    ok("назначение преподавателя на группу", tstore.assignTeacherToGroup(DemoData.GROUP_ID, "Фомин Сергей"))
    eq("на группе теперь 3 преподавателя", tstore.loadGroupTeachers(DemoData.GROUP_ID).size, 3)
    ok("повторное назначение отклонено", !tstore.assignTeacherToGroup(DemoData.GROUP_ID, "Фомин Сергей"))
    tstore.removeTeacherFromGroup(DemoData.GROUP_ID, "Фомин Сергей")
    eq("после снятия снова 2", tstore.loadGroupTeachers(DemoData.GROUP_ID).size, 2)
    ok("состав переживает перезапуск", JournalStore(tkv).loadTeachers().contains("Новиков Пётр"))
    ok("вкладка «Состав» доступна куратору", tabsFor(Role.CURATOR).contains(AppTab.MANAGEMENT))
    ok("вкладка «Состав» недоступна учителю", !tabsFor(Role.TEACHER).contains(AppTab.MANAGEMENT))

    // --- резервная копия
    val bkv = InMemoryStore()
    val bstore = JournalStore(bkv)
    val bStudents = bstore.loadStudents(DemoData.GROUP_ID)
    val bLesson = lesson.copy(id = Lesson.makeId(DemoData.GROUP_ID, "Физика", LocalDate.of(2026, 10, 1)), subject = "Физика", date = LocalDate.of(2026, 10, 1))
    val bMarks = bStudents.mapIndexed { i, st ->
        if (i == 0) AttendanceMarks(st.id, headman = AttendanceStatus.PRESENT, teacher = AttendanceStatus.PRESENT, curator = AttendanceStatus.PRESENT)
        else AttendanceMarks(st.id)
    }
    bstore.saveMarks(bLesson, bMarks)
    bstore.closeLesson(bLesson, bMarks, "Смирнова Елена")
    bstore.expelStudent("s7", DemoData.GROUP_ID, keepDays = 10, today = LocalDate.of(2026, 10, 2))
    bstore.addTeacher("Романов Илья")
    bstore.assignTeacherToGroup(DemoData.GROUP_ID, "Романов Илья")
    bstore.retentionDays = 21
    bstore.approveRequest("r1", Role.CURATOR)
    val backup = bstore.exportBackup()
    ok("заголовок резервной копии", backup.startsWith(JournalStore.BACKUP_HEADER + "\n"))
    val restoredKv = InMemoryStore()
    val restoredStore = JournalStore(restoredKv)
    ok("импорт резервной копии", restoredStore.importBackup(backup))
    eq("архив восстановлен", restoredStore.loadArchive().size, 1)
    ok("закрытие занятия восстановлено", restoredStore.isLessonClosed(bLesson.id))
    eq("отметки восстановлены", restoredStore.loadMarks(bLesson, restoredStore.loadStudents(DemoData.GROUP_ID))[0].curator, AttendanceStatus.PRESENT)
    ok("отчисленный восстановлен", restoredStore.loadExpelled().any { it.studentId == "s7" })
    ok("преподаватель восстановлен", restoredStore.loadTeachers().contains("Романов Илья"))
    ok("состав группы восстановлен", restoredStore.loadGroupTeachers(DemoData.GROUP_ID).contains("Романов Илья"))
    eq("срок хранения восстановлен", restoredStore.retentionDays, 21)
    eq("заявка восстановлена", restoredStore.loadRequests().first { it.id == "r1" }.status, RequestStatus.APPROVED)
    ok("битый файл отклонён", !restoredStore.importBackup("не резервная копия"))
    eq("битый импорт не тронул архив", restoredStore.loadArchive().size, 1)

    // --- синхронизация клиента с mock-сервером
    val httpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val serverVersion = AtomicLong(0)
    val serverSnapshot = AtomicReference("")
    httpServer.createContext("/api/groups/") { ex ->
        val path = ex.requestURI.path
        if (!path.endsWith("/snapshot")) {
            ex.sendResponseHeaders(404, -1)
            ex.close()
            return@createContext
        }
        when (ex.requestMethod) {
            "GET" -> {
                val body = serverSnapshot.get().toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("X-Snapshot-Version", serverVersion.get().toString())
                if (body.isEmpty()) ex.sendResponseHeaders(200, -1) else {
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
            }
            "PUT" -> {
                val base = ex.requestHeaders.getFirst("X-Base-Version")?.toLongOrNull() ?: 0L
                val incoming = ex.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() }
                if (base != serverVersion.get()) {
                    val current = serverSnapshot.get().toByteArray(Charsets.UTF_8)
                    ex.responseHeaders.add("X-Snapshot-Version", serverVersion.get().toString())
                    if (current.isEmpty()) ex.sendResponseHeaders(409, -1) else {
                        ex.sendResponseHeaders(409, current.size.toLong())
                        ex.responseBody.use { it.write(current) }
                    }
                } else {
                    serverSnapshot.set(incoming)
                    val v = serverVersion.incrementAndGet()
                    ex.responseHeaders.add("X-Snapshot-Version", v.toString())
                    ex.sendResponseHeaders(200, -1)
                }
            }
            else -> ex.sendResponseHeaders(405, -1)
        }
        ex.close()
    }
    httpServer.start()
    try {
        val syncBase = "http://127.0.0.1:${httpServer.address.port}"
        val first = JournalStore(InMemoryStore())
        val r1 = first.syncWithServer(syncBase)
        ok("первая синхронизация отправляет данные", r1.success && first.syncVersion == 1L, r1.message)
        val second = JournalStore(InMemoryStore())
        second.retentionDays = 9
        val r2 = second.syncWithServer(syncBase)
        ok("второе устройство получает данные", r2.success && second.syncVersion == 1L, r2.message)
        eq("второе устройство получило срок хранения с сервера", second.retentionDays, 30)
        second.retentionDays = 17
        val r3 = second.syncWithServer(syncBase)
        ok("второе устройство отправляет изменение", r3.success && second.syncVersion == 2L, r3.message)
        val r4 = first.syncWithServer(syncBase)
        ok("первое устройство получает изменение", r4.success && first.syncVersion == 2L, r4.message)
        eq("изменение доехало до первого устройства", first.retentionDays, 17)
        ok("URL без сервера даёт ошибку",
            !JournalStore(InMemoryStore()).syncWithServer("http://127.0.0.1:1").success)
    } finally {
        httpServer.stop(0)
    }

    // --- MiniJson и токен авторизации
    val jsonMap = MiniJson.parse(
        MiniJson.stringify(mapOf("email" to "a@b.ru", "n" to 5, "ok" to true, "name" to "Ирина \"Куратор\""))
    ) as Map<*, *>
    eq("MiniJson: строка", jsonMap["email"], "a@b.ru")
    eq("MiniJson: число", jsonMap["n"], 5L)
    eq("MiniJson: boolean", jsonMap["ok"], true)
    eq("MiniJson: экранирование", jsonMap["name"], "Ирина \"Куратор\"")
    val nestedJson = MiniJson.parse("{\"user\":{\"role\":\"CURATOR\",\"name\":\"Ирина\"}}") as Map<*, *>
    eq("MiniJson: вложенный объект", (nestedJson["user"] as Map<*, *>)["role"], "CURATOR")

    val tokenStore = JournalStore(InMemoryStore())
    tokenStore.authToken = "secret-token"
    eq("токен сохраняется локально", tokenStore.authToken, "secret-token")
    val backupCopy = JournalStore(InMemoryStore())
    backupCopy.importBackup(tokenStore.exportBackup())
    eq("токен не попадает в резервную копию", backupCopy.authToken, "")
    tokenStore.authToken = ""
    eq("токен очищается", tokenStore.authToken, "")

    // --- группы и кураторы
    val gkv = InMemoryStore()
    val gstore = JournalStore(gkv)
    eq("групп по умолчанию 3", gstore.loadGroups().size, 3)
    eq("кураторов по умолчанию 2", gstore.loadCurators().size, 2)
    eq("текущая группа по умолчанию", gstore.currentGroup, "ИС-21")
    gstore.currentGroup = "ИС-22"
    eq("текущая группа сохраняется", JournalStore(gkv).currentGroup, "ИС-22")
    ok("создание новой группы", gstore.createGroup("ИС-24"))
    ok("дубликат и пустое имя отклоняются", !gstore.createGroup("ИС-24") && !gstore.createGroup("  "))
    eq("групп стало 4", gstore.loadGroups().size, 4)
    ok("куратор назначается на группу", gstore.assignCuratorToGroup("Борисов Николай", "ИС-24"))
    ok("повторное назначение отклонено", !gstore.assignCuratorToGroup("Борисов Николай", "ИС-24"))
    ok("назначение на несуществующую группу отклонено", !gstore.assignCuratorToGroup("Смирнова Елена", "НЕТ"))
    ok("куратор видит назначенную группу", gstore.groupsForRole(Role.CURATOR, "Борисов Николай").contains("ИС-24"))
    val gRestored = JournalStore(InMemoryStore())
    ok("бэкап групп и кураторов импортируется", gRestored.importBackup(gstore.exportBackup()))
    ok("новая группа переживает бэкап", gRestored.loadGroups().contains("ИС-24"))
    ok("назначение куратора переживает бэкап", gRestored.loadCuratorGroups("Борисов Николай").contains("ИС-24"))
    ok("снятие куратора с группы", gstore.removeCuratorFromGroup("Борисов Николай", "ИС-24"))
    ok("куратор больше не видит группу в списке", !gstore.loadCuratorGroups("Борисов Николай").contains("ИС-24"))

    println()
    println("Итого: $passed прошло, $failed упало")
    if (failed > 0) exitProcess(1)
}

private class InMemoryStore : KeyValueStore {
    private val map = linkedMapOf<String, String>()
    override fun get(key: String): String? = map[key]
    override fun put(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
    override fun allKeys(): Set<String> = map.keys.toSet()
}

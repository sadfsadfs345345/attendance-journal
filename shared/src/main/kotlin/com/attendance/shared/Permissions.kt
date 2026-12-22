package com.attendance.shared

/**
 * Права доступа по ролям. Одна точка правды для Android и Windows:
 * UI не решает сам, кому что можно, а спрашивает RolePermissions.
 */
object RolePermissions {

    /** Кто может менять отметки в журнале (каждый — свою колонку). */
    fun canEditJournal(role: Role): Boolean =
        role == Role.HEADMAN || role == Role.TEACHER || role == Role.CURATOR

    /** Массово отмечать «Присутствует» может только староста. */
    fun canMarkAllPresent(role: Role): Boolean = role == Role.HEADMAN

    /** Разрешать расхождения староста ↔ учитель может только куратор. */
    fun canResolveConflicts(role: Role): Boolean = role == Role.CURATOR

    /** Закрывать занятие и отправлять его в архив может только куратор. */
    fun canCloseLesson(role: Role): Boolean = role == Role.CURATOR

    /** Ведение списка студентов — куратор и директор. */
    fun canManageStudents(role: Role): Boolean = role == Role.CURATOR || role == Role.DIRECTOR

    /** Назначение преподавателей на группу — куратор и директор. */
    fun canAssignTeachers(role: Role): Boolean = role == Role.CURATOR || role == Role.DIRECTOR

    /** Создавать группы и назначать кураторов может только директор. */
    fun canManageGroups(role: Role): Boolean = role == Role.DIRECTOR

    fun canManageCurators(role: Role): Boolean = role == Role.DIRECTOR

    /** Видеть статистику всей группы; студент видит только себя. */
    fun canViewAllStatistics(role: Role): Boolean = role != Role.STUDENT

    /** Заявки, которые видит роль: куратор — студентов, директор — учителей и кураторов. */
    fun visibleRequests(role: Role, requests: List<RegistrationRequest>): List<RegistrationRequest> = when (role) {
        Role.CURATOR -> requests.filter { it.requestedRole == Role.STUDENT }
        Role.DIRECTOR -> requests.filter { it.requestedRole == Role.TEACHER || it.requestedRole == Role.CURATOR }
        else -> emptyList()
    }

    /** Может ли роль одобрить/отклонить заявку. */
    fun canApproveRequest(role: Role, request: RegistrationRequest): Boolean = when (role) {
        Role.CURATOR -> request.requestedRole == Role.STUDENT
        Role.DIRECTOR -> request.requestedRole == Role.TEACHER || request.requestedRole == Role.CURATOR
        else -> false
    }
}

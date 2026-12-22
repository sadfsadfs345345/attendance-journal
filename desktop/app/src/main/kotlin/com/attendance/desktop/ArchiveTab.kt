package com.attendance.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.attendance.shared.ArchivedLesson

@Composable
fun ArchiveTab(archive: List<ArchivedLesson>) {
    var filter by remember { mutableStateOf<String?>(null) }
    val subjects = remember(archive) { archive.map { it.subject }.distinct().sorted() }
    val visible = archive.filter { filter == null || it.subject == filter }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { Text("Архив занятий", fontSize = 22.sp) }
        if (subjects.isNotEmpty()) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("Все предметы") })
                    subjects.forEach { subject ->
                        FilterChip(
                            selected = filter == subject,
                            onClick = { filter = if (filter == subject) null else subject },
                            label = { Text(subject) },
                        )
                    }
                }
            }
        }
        if (visible.isEmpty()) {
            item {
                Text(
                    if (archive.isEmpty()) "Архив пуст — закрытые занятия появятся здесь"
                    else "Нет записей по этому предмету",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(visible, key = { it.id }) { lesson ->
            Card(Modifier.fillMaxWidth()) {
                ListItem(
                    headlineContent = { Text("${lesson.date} · ${lesson.subject}") },
                    supportingContent = {
                        Text(
                            "${lesson.groupId} · ${lesson.studentCount} студентов · Куратор: ${lesson.curatorId} · " +
                                "Прис.: ${lesson.present} / Уваж.: ${lesson.absentExcused} / Неув.: ${lesson.absentUnexcused}"
                        )
                    }
                )
            }
        }
    }
}

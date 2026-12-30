package com.uxlancher.launcher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.uxlancher.launcher.ai.AssistantAction
import com.uxlancher.launcher.ai.RuleParser
import com.uxlancher.launcher.core.TaskEntity
import com.uxlancher.launcher.core.TaskRepository
import com.uxlancher.launcher.core.TaskState
import com.uxlancher.launcher.design.*
import com.uxlancher.launcher.layouts.HomeSheet
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date

/** "Call Ana tomorrow at 9" becomes the task "Call Ana" with a reminder. Plain text stays plain. */
fun parseTask(text: String, now: LocalDateTime = LocalDateTime.now()): Pair<String, LocalDateTime?> = (runCatching { RuleParser.parse("remind me to ${text.trim()}", now) }.getOrNull() as? AssistantAction.Reminder)?.let { it.title to it.at } ?: (text.trim() to null)

@Composable
fun TasksSheet(repo: TaskRepository, tasks: List<TaskEntity>, onNeedNotify: () -> Unit, onClose: () -> Unit) = HomeSheet("Tasks", onClose) {
    val scope = rememberCoroutineScope(); val ux = LocalUx.current
    val open = tasks.filter { it.state == TaskState.OPEN }; val closed = tasks.filter { it.state != TaskState.OPEN }.sortedByDescending { it.finishedAt }.take(10)
    Row(verticalAlignment = Alignment.CenterVertically) { Text("Tasks", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge); RoundButton(Glyphs.Close, "Close tasks", onClick = onClose) }
    InputRow("Add a task, for example “call Ana at 5”", false, null) { t -> val (title, at) = parseTask(t); if (at != null) onNeedNotify(); scope.launch { repo.add(title, at?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli(), at != null) } }
    if (tasks.isEmpty()) Text("Nothing here yet. Add a time to get a reminder.", color = ux.inkSoft)
    LazyColumn(Modifier.heightIn(max = 420.dp)) { items(open + closed, key = { it.id }) { t -> val isOpen = t.state == TaskState.OPEN
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).animateItem(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            RoundButton(if (isOpen) Glyphs.Clock else Glyphs.Check, if (isOpen) "Mark ${t.title} as done" else "Reopen ${t.title}", tint = if (isOpen) ux.ink else ux.accent) { scope.launch { if (isOpen) repo.done(t.id) else repo.reopen(t.id) } }
            Column(Modifier.weight(1f)) { Text(t.title, color = if (isOpen) ux.ink else ux.inkSoft, textDecoration = if (t.state == TaskState.DONE) TextDecoration.LineThrough else null); val d = t.dueAt; if (d != null) Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(d)), color = ux.inkSoft, style = MaterialTheme.typography.bodySmall) }
            RoundButton(Glyphs.Trash, "Delete ${t.title}", tint = ux.inkSoft) { scope.launch { repo.delete(t.id) } }
        }
    } }
}

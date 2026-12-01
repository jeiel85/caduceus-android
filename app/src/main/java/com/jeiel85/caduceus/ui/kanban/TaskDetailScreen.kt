package com.jeiel85.caduceus.ui.kanban

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.KanbanDetail
import com.jeiel85.caduceus.data.model.KanbanStatus
import com.jeiel85.caduceus.data.model.KanbanTask
import com.jeiel85.caduceus.data.model.KanbanWorkflow
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.net.KanbanApi
import com.jeiel85.caduceus.ui.chat.MarkdownText
import com.jeiel85.caduceus.ui.components.SectionTitle
import com.jeiel85.caduceus.ui.components.rememberHaptics

/** Everything the detail screen can ask for; the screen only reports what the user chose. */
class TaskActions(
  val onComment: (String, () -> Unit) -> Unit,
  val onAnswer: (String, () -> Unit) -> Unit,
  val onStart: () -> Unit,
  val onHold: () -> Unit,
  val onComplete: (String) -> Unit,
  val onAssign: (String?) -> Unit,
  val onArchive: () -> Unit,
  val onDelete: () -> Unit,
  val onOpenTask: (String) -> Unit,
)

/**
 * One card: what was asked, what came out, and its history as one timeline (comments and the
 * events a person cares about). A blocked card's input answers the bot and resumes it in one step.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(
  state: TaskDetailState,
  profiles: List<Profile>,
  workflow: KanbanWorkflow,
  toast: String?,
  onToastShown: () -> Unit,
  onBack: () -> Unit,
  actions: TaskActions,
) {
  val snack = remember { SnackbarHostState() }
  LaunchedEffect(toast) { toast?.let { onToastShown(); snack.showSnackbar(it) } }
  val task = state.detail?.task
  var menu by remember { mutableStateOf(false) }
  var dialog by remember { mutableStateOf<Dialog?>(null) }
  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(task?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
        actions = {
          if (task != null) Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, null) }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
              if (task.status != KanbanStatus.RUNNING) DropdownMenuItem(text = { Text(stringResource(R.string.tasks_action_assign)) }, onClick = { menu = false; dialog = Dialog.ASSIGN })
              if (task.status != KanbanStatus.DONE) DropdownMenuItem(text = { Text(stringResource(R.string.tasks_action_complete)) }, onClick = { menu = false; dialog = Dialog.COMPLETE })
              if (canHold(task, workflow)) DropdownMenuItem(text = { Text(stringResource(R.string.tasks_action_hold)) }, onClick = { menu = false; actions.onHold() })
              DropdownMenuItem(text = { Text(stringResource(R.string.tasks_action_archive)) }, onClick = { menu = false; actions.onArchive() })
              DropdownMenuItem(text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; dialog = Dialog.DELETE })
            }
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
      )
    },
    snackbarHost = { SnackbarHost(snack) },
    bottomBar = { if (task != null && task.status != KanbanStatus.ARCHIVED) InputBar(task, state.busy, actions) },
  ) { pad ->
    val d = state.detail
    when {
      d == null && state.loading -> Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
      d == null -> Box(Modifier.padding(pad).fillMaxSize().padding(32.dp)) {
        Text(stringResource(R.string.error_load, state.error.orEmpty()), color = MaterialTheme.colorScheme.error)
      }
      else -> Body(d, profiles, workflow, state.busy, actions, Modifier.padding(pad))
    }
  }
  if (task != null) when (dialog) {
    Dialog.COMPLETE -> CompleteDialog(task, onDismiss = { dialog = null }) { note -> dialog = null; actions.onComplete(note) }
    Dialog.ASSIGN -> AssignDialog(task, profiles, onDismiss = { dialog = null }) { p -> dialog = null; actions.onAssign(p) }
    Dialog.DELETE -> AlertDialog(
      onDismissRequest = { dialog = null },
      text = { Text(stringResource(R.string.tasks_delete_confirm, task.title)) },
      confirmButton = { TextButton(onClick = { dialog = null; actions.onDelete() }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) } },
      dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.action_cancel)) } },
    )
    null -> Unit
  }
}

private enum class Dialog { COMPLETE, ASSIGN, DELETE }

private fun canHold(t: KanbanTask, w: KanbanWorkflow) =
  t.status != KanbanStatus.RUNNING && t.status != KanbanStatus.SCHEDULED && w.canMove(t.status, KanbanStatus.SCHEDULED)

/** Start applies to a card with a bot that is not running, queued or finished. */
private fun canStart(t: KanbanTask, w: KanbanWorkflow) =
  !t.mine && t.status in setOf(KanbanStatus.SCHEDULED, KanbanStatus.TRIAGE, KanbanStatus.BLOCKED) && w.canMove(t.status, KanbanStatus.READY)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Body(d: KanbanDetail, profiles: List<Profile>, workflow: KanbanWorkflow, busy: Boolean, actions: TaskActions, modifier: Modifier) {
  val t = d.task
  val me = stringResource(R.string.tasks_only_me)
  val timeline = remember(d) { KanbanRules.timeline(d) }
  val list = rememberLazyListState()
  LazyColumn(modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    item {
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusBadge(t)
        Row(verticalAlignment = Alignment.CenterVertically) {
          AssigneeAvatar(t.assignee, profiles, 22.dp)
          Spacer(Modifier.size(6.dp))
          Text(assigneeLabel(t.assignee, profiles, me), style = MaterialTheme.typography.labelLarge)
        }
        KanbanRules.runningMinutes(t, System.currentTimeMillis() / 1000)?.let {
          Text(stringResource(R.string.tasks_running_for, it.toInt()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
        }
      }
    }
    // A held or idea card with a bot: starting it is the obvious next step. A blocked card resumes from its answer.
    if (canStart(t, workflow) && t.status != KanbanStatus.BLOCKED) item {
      FilledTonalButton(onClick = actions.onStart, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.tasks_action_start))
      }
    }
    // The latest summary of a card that is running again is the previous run's (often the question it asked).
    t.output?.takeIf { t.status == KanbanStatus.DONE || t.status == KanbanStatus.REVIEW }?.let { out ->
      item { SectionTitle(stringResource(R.string.tasks_detail_result)) }
      item {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
          androidx.compose.foundation.text.selection.SelectionContainer {
            MarkdownText(out, Modifier.padding(14.dp))
          }
        }
      }
    }
    if (t.body.isNotBlank()) {
      item { SectionTitle(stringResource(R.string.tasks_detail_body)) }
      item { Collapsible(t.body) }
    }
    if (d.parents.isNotEmpty() || d.children.isNotEmpty()) {
      if (d.parents.isNotEmpty()) {
        item { SectionTitle(stringResource(R.string.tasks_detail_parents)) }
        items(d.parents, key = { "p-" + it.id }) { l -> LinkRow(l, actions) }
      }
      if (d.children.isNotEmpty()) {
        item { SectionTitle(stringResource(R.string.tasks_detail_children)) }
        items(d.children, key = { "c-" + it.id }) { l -> LinkRow(l, actions) }
      }
    }
    if (timeline.isNotEmpty()) item { SectionTitle(stringResource(R.string.tasks_detail_history)) }
    items(timeline, key = { (if (it is TimelineItem.Comment) "c" else "e") + it.order }) { item -> TimelineRow(item, profiles, t) }
  }
}

@Composable
private fun StatusBadge(t: KanbanTask) {
  val (bg, fg) = when (t.status) {
    KanbanStatus.BLOCKED -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    KanbanStatus.RUNNING, KanbanStatus.REVIEW -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    KanbanStatus.DONE -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
  }
  // The user's own card is parked in `scheduled` by the app; "on hold" would misdescribe it.
  val label = if (t.mine && t.status != KanbanStatus.DONE && t.status != KanbanStatus.ARCHIVED) sectionLabel(TaskSection.MINE) else columnLabel(t.status)
  Text(
    label, style = MaterialTheme.typography.labelMedium, color = fg,
    modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
  )
}

@Composable
private fun Collapsible(text: String) {
  var open by rememberSaveable(text) { mutableStateOf(text.length <= 400) }
  Column {
    Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = if (open) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis)
    if (text.length > 400) TextButton(onClick = { open = !open }, contentPadding = PaddingValues(0.dp)) {
      Text(stringResource(if (open) R.string.tasks_less else R.string.tasks_more))
    }
  }
}

@Composable
private fun LinkRow(l: com.jeiel85.caduceus.data.model.KanbanLink, actions: TaskActions) {
  val shape = RoundedCornerShape(14.dp)
  Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = shape, modifier = Modifier.fillMaxWidth(), onClick = { actions.onOpenTask(l.id) }) {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
      Icon(if (l.status == KanbanStatus.DONE) Icons.Filled.Check else Icons.Filled.Pause, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
      Spacer(Modifier.size(8.dp))
      Text(l.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
      if (l.status.isNotEmpty()) Text(columnLabel(l.status), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun TimelineRow(item: TimelineItem, profiles: List<Profile>, t: KanbanTask) {
  when (item) {
    is TimelineItem.Note -> {
      val label = when (item.kind) {
        NoteKind.CREATED -> stringResource(R.string.tasks_note_created)
        NoteKind.STARTED -> stringResource(R.string.tasks_note_started)
        NoteKind.BLOCKED -> stringResource(R.string.tasks_note_blocked)
        NoteKind.RESUMED -> stringResource(R.string.tasks_note_resumed)
        NoteKind.READY -> stringResource(R.string.tasks_note_ready)
        NoteKind.WAITING_PARENTS -> stringResource(R.string.tasks_note_waiting)
        NoteKind.ASSIGNED -> item.detail?.let { stringResource(R.string.tasks_note_assigned, profileFor(it, profiles).label) } ?: stringResource(R.string.tasks_note_unassigned)
        NoteKind.HELD -> stringResource(R.string.tasks_note_held)
        NoteKind.COMPLETED -> stringResource(R.string.tasks_note_completed)
        NoteKind.REVIEW -> stringResource(R.string.tasks_note_review)
        NoteKind.FAILED -> stringResource(R.string.tasks_note_failed)
        NoteKind.RECLAIMED -> stringResource(R.string.tasks_note_reclaimed)
        NoteKind.ARCHIVED -> stringResource(R.string.tasks_note_archived)
      }
      // Notes carry their detail only when it adds something: a failure's error, a stop's reason.
      val extra = item.detail?.takeIf { item.kind == NoteKind.FAILED || item.kind == NoteKind.BLOCKED || item.kind == NoteKind.HELD }
      Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
          "${clock(item.at)} · $label", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )
        extra?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis) }
      }
    }
    is TimelineItem.Asked -> Surface(
      color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
    ) {
      Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Filled.HelpOutline, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
          Spacer(Modifier.size(6.dp))
          Text(stringResource(R.string.tasks_asked_label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
          Text(clock(item.at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(item.question, style = MaterialTheme.typography.bodyMedium)
      }
    }
    is TimelineItem.Comment -> {
      val mine = item.author in USER_AUTHORS
      Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        Surface(
          color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
          shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (mine) 18.dp else 4.dp, bottomEnd = if (mine) 4.dp else 18.dp),
          modifier = Modifier.widthIn(max = 320.dp),
        ) {
          Column(Modifier.padding(12.dp)) {
            Text(
              if (mine) stringResource(R.string.tasks_comment_you) else profileFor(item.author, profiles).label,
              style = MaterialTheme.typography.labelSmall,
              color = if (mine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.secondary,
            )
            Text(item.body, style = MaterialTheme.typography.bodyMedium, color = if (mine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
          }
        }
        Text(clock(item.at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp))
      }
    }
  }
}

/** Authors the board uses for a person (app, dashboard, CLI default). */
private val USER_AUTHORS = setOf(KanbanApi.AUTHOR, "dashboard", "user")

@Composable
private fun clock(epochSec: Long): String = com.jeiel85.caduceus.ui.components.relativeTime(epochSec.toDouble())

/** Comment on any card; on a blocked card the same field answers the bot and resumes it. */
@Composable
private fun InputBar(t: KanbanTask, busy: Boolean, actions: TaskActions) {
  var draft by rememberSaveable(t.id) { mutableStateOf("") }
  val haptics = rememberHaptics()
  val answering = t.status == KanbanStatus.BLOCKED
  Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 10.dp, vertical = 8.dp)) {
      if (t.mine && t.status != KanbanStatus.DONE) {
        // The user's own card: finishing it is the main thing to do here.
        CompleteInline(t, busy, actions)
        Spacer(Modifier.size(8.dp))
      }
      Row(verticalAlignment = Alignment.Bottom) {
        TextField(
          value = draft, onValueChange = { draft = it }, enabled = !busy,
          placeholder = { Text(stringResource(if (answering) R.string.tasks_input_answer else R.string.tasks_input_comment)) },
          modifier = Modifier.weight(1f), maxLines = 5, shape = RoundedCornerShape(24.dp),
          colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
          ),
        )
        Spacer(Modifier.size(8.dp))
        val ready = draft.isNotBlank() && !busy
        if (answering) {
          Button(onClick = { haptics.confirm(); actions.onAnswer(draft) { draft = "" } }, enabled = ready, modifier = Modifier.padding(bottom = 4.dp)) {
            Text(stringResource(R.string.tasks_send_resume))
          }
        } else {
          FilledIconButton(onClick = { haptics.tick(); actions.onComment(draft) { draft = "" } }, enabled = ready, modifier = Modifier.size(52.dp)) {
            Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.tasks_send))
          }
        }
      }
    }
  }
}

@Composable
private fun CompleteInline(t: KanbanTask, busy: Boolean, actions: TaskActions) {
  var asking by remember { mutableStateOf(false) }
  FilledTonalButton(onClick = { asking = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
    Icon(Icons.Filled.Check, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.tasks_action_complete))
  }
  if (asking) CompleteDialog(t, onDismiss = { asking = false }) { note -> asking = false; actions.onComplete(note) }
}

/** The server keeps a hand-finished card's evidence (a non-empty summary), so ask for one line. */
@Composable
private fun CompleteDialog(t: KanbanTask, onDismiss: () -> Unit, onDone: (String) -> Unit) {
  val default = if (t.mine) stringResource(R.string.tasks_complete_default) else ""
  var note by rememberSaveable(t.id) { mutableStateOf(default) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.tasks_complete_title)) },
    text = {
      OutlinedTextField(note, { note = it }, placeholder = { Text(stringResource(R.string.tasks_complete_hint)) }, maxLines = 4, modifier = Modifier.fillMaxWidth())
    },
    confirmButton = { TextButton(onClick = { onDone(note.trim()) }, enabled = note.isNotBlank()) { Text(stringResource(R.string.tasks_action_complete)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
  )
}

@Composable
private fun AssignDialog(t: KanbanTask, profiles: List<Profile>, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.tasks_action_assign)) },
    text = {
      LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { PickRow(null, profiles, selected = t.mine) { onPick(null) } }
        items(profiles, key = { it.name }) { p -> PickRow(p.name, profiles, selected = t.assignee == p.name) { onPick(p.name) } }
      }
    },
    confirmButton = {},
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
  )
}

@Composable
private fun PickRow(name: String?, profiles: List<Profile>, selected: Boolean, onClick: () -> Unit) {
  val me = stringResource(R.string.tasks_only_me)
  val shape = RoundedCornerShape(12.dp)
  Surface(
    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, shape = shape,
    modifier = Modifier.fillMaxWidth(), onClick = onClick,
  ) {
    Row(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
      AssigneeAvatar(name, profiles, 28.dp)
      Spacer(Modifier.size(10.dp))
      Text(assigneeLabel(name, profiles, me), style = MaterialTheme.typography.bodyLarge)
    }
  }
}

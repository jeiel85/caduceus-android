package com.jeiel85.caduceus.ui.kanban

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.KanbanDetail
import com.jeiel85.caduceus.data.model.KanbanLink
import com.jeiel85.caduceus.data.model.KanbanStatus
import com.jeiel85.caduceus.data.model.KanbanTask
import com.jeiel85.caduceus.data.model.KanbanWorkflow
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.net.KanbanApi
import com.jeiel85.caduceus.ui.chat.MarkdownText
import com.jeiel85.caduceus.ui.components.rememberHaptics
import com.jeiel85.caduceus.ui.kit.Ask
import com.jeiel85.caduceus.ui.kit.Bead
import com.jeiel85.caduceus.ui.kit.Fact
import com.jeiel85.caduceus.ui.kit.Field
import com.jeiel85.caduceus.ui.kit.LightButton
import com.jeiel85.caduceus.ui.kit.Note
import com.jeiel85.caduceus.ui.kit.OnRail
import com.jeiel85.caduceus.ui.kit.PartTitle
import com.jeiel85.caduceus.ui.kit.TextAction
import com.jeiel85.caduceus.ui.kit.Tone
import com.jeiel85.caduceus.ui.kit.TopLine
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.staff.AgentState
import com.jeiel85.caduceus.ui.staff.Mood
import com.jeiel85.caduceus.ui.staff.RailEdge
import com.jeiel85.caduceus.ui.staff.RailX
import com.jeiel85.caduceus.ui.staff.StaffMark
import com.jeiel85.caduceus.ui.theme.lume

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
  LaunchedEffect(toast) { toast?.let { snack.showSnackbar(it); onToastShown() } }
  val task = state.detail?.task
  var menu by remember { mutableStateOf(false) }
  var dialog by remember { mutableStateOf<Dialog?>(null) }
  val c = lume
  Column(Modifier.fillMaxSize().background(c.ground)) {
    TopLine(stringResource(R.string.tasks_detail_title), onBack = onBack) {
      if (task != null) Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.chats_more), tint = c.ink) }
        DropdownMenu(menu, onDismissRequest = { menu = false }, containerColor = c.high) {
          if (task.status != KanbanStatus.RUNNING) DropdownMenuItem(text = { Text(stringResource(R.string.tasks_action_assign)) }, onClick = { menu = false; dialog = Dialog.ASSIGN })
          if (task.status != KanbanStatus.DONE) DropdownMenuItem(text = { Text(stringResource(R.string.tasks_action_complete)) }, onClick = { menu = false; dialog = Dialog.COMPLETE })
          if (canHold(task, workflow)) DropdownMenuItem(text = { Text(stringResource(R.string.tasks_action_hold)) }, onClick = { menu = false; actions.onHold() })
          DropdownMenuItem(text = { Text(stringResource(R.string.tasks_action_archive)) }, onClick = { menu = false; actions.onArchive() })
          DropdownMenuItem(text = { Text(stringResource(R.string.action_delete), color = c.bad) }, onClick = { menu = false; dialog = Dialog.DELETE })
        }
      }
    }
    Column(Modifier.weight(1f).fillMaxWidth().imePadding()) {
      Box(Modifier.weight(1f).fillMaxWidth()) {
        val d = state.detail
        when {
          d == null && state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), strokeWidth = 2.dp, color = c.you)
          d == null -> Note(stringResource(R.string.error_load, state.error.orEmpty()), null, Modifier.align(Alignment.Center), mark = { StaffMark(AgentState(Mood.UNKNOWN), 72.dp) })
          else -> Body(d, profiles, workflow, state.busy, actions)
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
      }
      if (task != null && task.status != KanbanStatus.ARCHIVED) InputBar(task, state.busy, actions)
    }
  }
  if (task != null) when (dialog) {
    Dialog.COMPLETE -> CompleteDialog(task, onDismiss = { dialog = null }) { note -> dialog = null; actions.onComplete(note) }
    Dialog.ASSIGN -> AssignDialog(task, profiles, onDismiss = { dialog = null }) { p -> dialog = null; actions.onAssign(p) }
    Dialog.DELETE -> Ask(stringResource(R.string.tasks_delete_confirm, task.title), stringResource(R.string.action_delete), { dialog = null }, bad = true) { dialog = null; actions.onDelete() }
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
private fun Body(d: KanbanDetail, profiles: List<Profile>, workflow: KanbanWorkflow, busy: Boolean, actions: TaskActions) {
  val t = d.task; val c = lume
  val me = stringResource(R.string.tasks_only_me)
  val timeline = remember(d) { KanbanRules.timeline(d) }
  val side = Modifier.padding(horizontal = 20.dp)
  val onLine = Modifier.padding(start = RailEdge, end = 16.dp)
  LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
    item {
      Column(side, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Words(t.title, style = MaterialTheme.typography.headlineMedium, title = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          // The user's own card is parked in `scheduled` by the app; "on hold" would misdescribe it.
          val own = t.mine && t.status != KanbanStatus.DONE && t.status != KanbanStatus.ARCHIVED
          Fact(if (own) sectionLabel(TaskSection.MINE) else columnLabel(t.status), sectionInk(if (own) TaskSection.MINE else KanbanRules.section(t)))
          Row(verticalAlignment = Alignment.CenterVertically) {
            AssigneeAvatar(t.assignee, profiles, 26.dp)
            Spacer(Modifier.size(8.dp))
            Text(assigneeLabel(t.assignee, profiles, me), style = MaterialTheme.typography.labelLarge, color = c.ink)
          }
          KanbanRules.runningMinutes(t, System.currentTimeMillis() / 1000)?.let { Text(stringResource(R.string.tasks_running_for, it.toInt()), Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.labelMedium, color = c.agent) }
        }
        // A held or idea card with a bot: starting it is the obvious next step. A blocked card resumes from its answer.
        if (canStart(t, workflow) && t.status != KanbanStatus.BLOCKED) LightButton(stringResource(R.string.tasks_action_start), actions.onStart, Modifier.fillMaxWidth(), icon = Icons.Filled.PlayArrow, enabled = !busy)
      }
    }
    // The latest summary of a card that is running again is the previous run's (often the question it asked).
    t.output?.takeIf { t.status == KanbanStatus.DONE || t.status == KanbanStatus.REVIEW }?.let { out ->
      item { PartTitle(stringResource(R.string.tasks_detail_result), side) }
      item { SelectionContainer(side) { MarkdownText(out) } }
    }
    if (t.body.isNotBlank()) {
      item { PartTitle(stringResource(R.string.tasks_detail_body), side) }
      item { Collapsible(t.body, side) }
    }
    if (d.parents.isNotEmpty()) {
      item { PartTitle(stringResource(R.string.tasks_detail_parents), side) }
      items(d.parents, key = { "p-" + it.id }) { l -> LinkRow(l, actions) }
    }
    if (d.children.isNotEmpty()) {
      item { PartTitle(stringResource(R.string.tasks_detail_children), side) }
      items(d.children, key = { "c-" + it.id }) { l -> LinkRow(l, actions) }
    }
    if (timeline.isNotEmpty()) item { PartTitle(stringResource(R.string.tasks_detail_history), onLine) }
    items(timeline, key = { (if (it is TimelineItem.Comment) "c" else "e") + it.order }) { item ->
      Box(Modifier.drawBehind { drawLine(c.rod.copy(alpha = .5f), Offset(RailX.toPx(), 0f), Offset(RailX.toPx(), size.height), 1.5.dp.toPx()) }) { TimelineRow(item, profiles) }
    }
  }
}

@Composable
private fun Collapsible(text: String, modifier: Modifier) {
  var open by rememberSaveable(text) { mutableStateOf(text.length <= 400) }
  Column(modifier) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = lume.ink, maxLines = if (open) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis)
    if (text.length > 400) TextAction(stringResource(if (open) R.string.tasks_less else R.string.tasks_more), { open = !open }, Modifier.offset(x = (-14).dp))
  }
}

@Composable
private fun LinkRow(l: KanbanLink, actions: TaskActions) {
  val c = lume
  Row(Modifier.fillMaxWidth().clickable { actions.onOpenTask(l.id) }.heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Bead(if (l.status == KanbanStatus.DONE) c.agent else c.faint, hollow = l.status != KanbanStatus.DONE)
    Spacer(Modifier.size(14.dp))
    Text(l.title, style = MaterialTheme.typography.bodyLarge, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    if (l.status.isNotEmpty()) Text(columnLabel(l.status), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelMedium, color = c.soft)
  }
}

@Composable
private fun TimelineRow(item: TimelineItem, profiles: List<Profile>) {
  val c = lume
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
      val failed = item.kind == NoteKind.FAILED || item.kind == NoteKind.RECLAIMED
      OnRail(if (failed) c.bad else if (item.kind == NoteKind.COMPLETED) c.agent else c.faint, at = 18.dp, size = 7.dp) {
        Column(Modifier.padding(top = 8.dp, bottom = 8.dp, end = 16.dp)) {
          Row { Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.soft); Text(clock(item.at), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelSmall, color = c.faint) }
          extra?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (failed) c.bad else c.soft, maxLines = 4, overflow = TextOverflow.Ellipsis) }
        }
      }
    }
    is TimelineItem.Asked -> Said(c.gate, stringResource(R.string.tasks_asked_label), item.at, item.question, c.gateWash)
    is TimelineItem.Comment -> {
      val mine = item.author in USER_AUTHORS
      Said(if (mine) c.you else c.agent, if (mine) stringResource(R.string.tasks_comment_you) else profileFor(item.author, profiles).label, item.at, item.body, if (mine) c.youWash else null)
    }
  }
}

/** Words on the line: who said it, when, and what. */
@Composable
private fun Said(ink: Color, who: String, at: Long, text: String, wash: Color?) {
  OnRail(ink, at = 22.dp, size = 11.dp) {
    Column(Modifier.fillMaxWidth().padding(end = 14.dp, top = 4.dp, bottom = 4.dp).then(if (wash != null) Modifier.clip(RoundedCornerShape(18.dp)).background(wash).padding(horizontal = 14.dp) else Modifier).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
      Row { Text(who, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = ink); Text(clock(at), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelSmall, color = lume.soft) }
      Text(text, style = MaterialTheme.typography.bodyLarge, color = lume.ink)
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
  val c = lume; val ready = draft.isNotBlank() && !busy
  Column(
    Modifier.fillMaxWidth().background(c.ground).drawBehind { drawLine(c.hair, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // The user's own card: finishing it is the main thing to do here.
    if (t.mine && t.status != KanbanStatus.DONE) CompleteInline(t, busy, actions)
    Row(verticalAlignment = Alignment.Bottom) {
      val hint = stringResource(if (answering) R.string.tasks_input_answer else R.string.tasks_input_comment)
      BasicTextField(
        draft, { draft = it }, Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(if (c.dark) c.raised else Color.White).heightIn(min = 52.dp).padding(horizontal = 18.dp, vertical = 13.dp).semantics { if (draft.isEmpty()) contentDescription = hint },
        enabled = !busy, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink), maxLines = 5, cursorBrush = SolidColor(c.you),
        decorationBox = { f -> Box { if (draft.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis); f() } },
      )
      if (!answering) {
        Spacer(Modifier.size(8.dp))
        Box(Modifier.size(52.dp).alpha(if (ready) 1f else .45f).clip(CircleShape).background(c.you).clickable(enabled = ready) { haptics.tick(); actions.onComment(draft) { draft = "" } }, contentAlignment = Alignment.Center) {
          Icon(Icons.Filled.ArrowUpward, stringResource(R.string.tasks_send), tint = c.onYou)
        }
      }
    }
    if (answering) LightButton(stringResource(R.string.tasks_send_resume), { haptics.confirm(); actions.onAnswer(draft) { draft = "" } }, Modifier.fillMaxWidth(), Tone.GATE, enabled = ready)
  }
}

@Composable
private fun CompleteInline(t: KanbanTask, busy: Boolean, actions: TaskActions) {
  var asking by remember { mutableStateOf(false) }
  LightButton(stringResource(R.string.tasks_action_complete), { asking = true }, Modifier.fillMaxWidth(), icon = Icons.Filled.Check, enabled = !busy)
  if (asking) CompleteDialog(t, onDismiss = { asking = false }) { note -> asking = false; actions.onComplete(note) }
}

/** The server keeps a hand-finished card's evidence (a non-empty summary), so ask for one line. */
@Composable
private fun CompleteDialog(t: KanbanTask, onDismiss: () -> Unit, onDone: (String) -> Unit) {
  val default = if (t.mine) stringResource(R.string.tasks_complete_default) else ""
  var note by rememberSaveable(t.id) { mutableStateOf(default) }
  AlertDialog(
    onDismissRequest = onDismiss, containerColor = lume.raised,
    title = { Text(stringResource(R.string.tasks_complete_title)) },
    text = { Field(note, { note = it }, stringResource(R.string.tasks_complete_hint), maxLines = 4) },
    confirmButton = { TextAction(stringResource(R.string.tasks_action_complete), { onDone(note.trim()) }, enabled = note.isNotBlank()) },
    dismissButton = { TextAction(stringResource(R.string.action_cancel), onDismiss, color = lume.soft) },
  )
}

@Composable
private fun AssignDialog(t: KanbanTask, profiles: List<Profile>, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss, containerColor = lume.raised,
    title = { Text(stringResource(R.string.tasks_action_assign)) },
    text = {
      LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { PickRow(null, profiles, selected = t.mine) { onPick(null) } }
        items(profiles, key = { it.name }) { p -> PickRow(p.name, profiles, selected = t.assignee == p.name) { onPick(p.name) } }
      }
    },
    confirmButton = {},
    dismissButton = { TextAction(stringResource(R.string.action_cancel), onDismiss, color = lume.soft) },
  )
}

@Composable
private fun PickRow(name: String?, profiles: List<Profile>, selected: Boolean, onClick: () -> Unit) {
  val me = stringResource(R.string.tasks_only_me)
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (selected) lume.youWash else Color.Transparent).clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    AssigneeAvatar(name, profiles, 32.dp)
    Spacer(Modifier.size(12.dp))
    Text(assigneeLabel(name, profiles, me), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = lume.ink)
    if (selected) Icon(Icons.Filled.Check, null, tint = lume.you)
  }
}

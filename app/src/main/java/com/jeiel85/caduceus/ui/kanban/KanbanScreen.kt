package com.jeiel85.caduceus.ui.kanban

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.ViewKanban
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.jeiel85.caduceus.ui.InnerSwipeGuard
import com.jeiel85.caduceus.ui.KeepSidewaysDrag
import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.KanbanStatus
import com.jeiel85.caduceus.data.model.KanbanTask
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.ui.components.SectionTitle
import com.jeiel85.caduceus.ui.components.SkeletonList
import com.jeiel85.caduceus.ui.components.pressScale
import com.jeiel85.caduceus.ui.components.rememberHaptics
import com.jeiel85.caduceus.ui.home.BotAvatar
import kotlinx.coroutines.launch

/** The Tasks tab (docs/DESIGN.md §3.9): four groups, each a list, or the server's columns; both page sideways. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KanbanScreen(
  state: KanbanState,
  profiles: List<Profile>,
  group: TaskGroup,
  onGroup: (TaskGroup) -> Unit,
  onRefresh: () -> Unit,
  onOpen: (KanbanTask) -> Unit,
  /** The main tabs' pager this screen is a page of (see [InnerSwipeGuard]). */
  tabs: androidx.compose.foundation.pager.PagerState,
  /** The server's columns instead of the four groups; switched from the top bar (AppRoot). */
  boardView: Boolean,
) {
  val tasks = state.board?.tasks.orEmpty()
  val columns = KanbanRules.columns(tasks)
  val pager = rememberPagerState(initialPage = columns.indexOfFirst { it.second.isNotEmpty() }.coerceAtLeast(0)) { columns.size }
  // The list pages sideways through the four groups, as the board does through its columns (docs/DESIGN.md §3.9).
  val groups = rememberPagerState(initialPage = group.ordinal) { TaskGroup.entries.size }
  LaunchedEffect(group) { if (groups.targetPage != group.ordinal) groups.animateScrollToPage(group.ordinal) }
  // A swipe that settled on another group: tell the owner. Not the page it starts on, which may be a restored one.
  LaunchedEffect(groups) { snapshotFlow { groups.settledPage }.drop(1).collect { onGroup(TaskGroup.entries[it]) } }
  val scope = rememberCoroutineScope()
  val minFling = with(androidx.compose.ui.platform.LocalDensity.current) { 400.dp.toPx() }
  val guard = remember(tabs, minFling) { InnerSwipeGuard(tabs, minFling) }
  Column(Modifier.fillMaxSize().nestedScroll(guard)) {
    // The chips run the full width, on the same 16dp edge as the cards below; chips that do not fit scroll
    // off the screen's edge, and the row follows the page so the selected chip is never out of sight.
    val chips = rememberLazyListState()
    val selected = if (boardView) pager.currentPage else groups.targetPage
    LaunchedEffect(boardView, selected) { chips.animateScrollToItem((selected - 1).coerceAtLeast(0)) }
    LazyRow(
      Modifier.fillMaxWidth().nestedScroll(KeepSidewaysDrag), state = chips,
      horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
    ) {
      if (boardView) {
        // One chip per server column; a tap jumps straight to it.
        items(columns.size) { i ->
          val (status, cards) = columns[i]
          FilterChip(
            selected = pager.currentPage == i, onClick = { scope.launch { pager.animateScrollToPage(i) } },
            label = { Text("${columnLabel(status)} ${cards.size}") },
          )
        }
      } else {
        items(TaskGroup.entries, key = { it.name }) { g ->
          val n = KanbanRules.count(tasks, g)
          FilterChip(
            selected = groups.targetPage == g.ordinal, onClick = { onGroup(g) },
            label = { Text(if (n > 0 && g != TaskGroup.DONE) "${groupLabel(g)} $n" else groupLabel(g)) },
          )
        }
      }
    }
    PullToRefreshBox(isRefreshing = state.loading, onRefresh = onRefresh, modifier = Modifier.weight(1f).fillMaxWidth()) {
      when {
        state.unavailable -> Message(stringResource(R.string.tasks_unavailable))
        state.board == null && state.error != null -> Message(stringResource(R.string.error_load, state.error))
        state.board == null -> Box(Modifier.padding(16.dp)) { SkeletonList(rows = 4, height = 84.dp) }
        tasks.isEmpty() -> Message(stringResource(R.string.tasks_empty_board))
        boardView -> BoardView(columns, pager, profiles, onOpen)
        else -> HorizontalPager(groups, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { TaskGroup.entries[it].name }) { page ->
          GroupList(tasks, TaskGroup.entries[page], profiles, onOpen)
        }
      }
    }
  }
}

/** Words in the middle of the page (above the New task button); a list, so pulling down still refreshes. */
@Composable
private fun Message(text: String, icon: ImageVector = Icons.Filled.ViewKanban) {
  LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 32.dp, end = 32.dp, bottom = 96.dp)) {
    item {
      Column(
        Modifier.fillParentMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
      }
    }
  }
}

/** The list/board switch for the main top bar while the Tasks tab shows. */
@Composable
fun BoardViewButton(boardView: Boolean, onChange: (Boolean) -> Unit) {
  IconButton(onClick = { onChange(!boardView) }) {
    Icon(
      if (boardView) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.ViewKanban,
      stringResource(if (boardView) R.string.tasks_view_list else R.string.tasks_view_board),
    )
  }
}

@Composable
private fun GroupList(tasks: List<KanbanTask>, group: TaskGroup, profiles: List<Profile>, onOpen: (KanbanTask) -> Unit) {
  val sections = KanbanRules.sections(tasks, group)
  if (sections.isEmpty()) {
    if (group == TaskGroup.NEEDS_YOU) Message(stringResource(R.string.tasks_empty_needs_you), Icons.Filled.TaskAlt)
    else Message(stringResource(R.string.tasks_empty_group), Icons.Filled.Inbox)
    return
  }
  LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    sections.forEach { (section, cards) ->
      item(key = "s-" + section.name) { SectionTitle(sectionLabel(section)) }
      items(cards, key = { it.id }) { t -> Box(Modifier.animateItem()) { TaskCard(t, profiles, section, onOpen) } }
    }
  }
}

/** One server column per page; the next column peeks in from the right (the chips above jump between them). */
@Composable
private fun BoardView(
  columns: List<Pair<String, List<KanbanTask>>>, pager: androidx.compose.foundation.pager.PagerState, profiles: List<Profile>, onOpen: (KanbanTask) -> Unit,
) {
  Column(Modifier.fillMaxSize()) {
    HorizontalPager(
      pager, Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 48.dp), pageSpacing = 10.dp,
    ) { page ->
      val (status, cards) = columns[page]
      LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SectionTitle(columnLabel(status)) }
        if (cards.isEmpty()) item { Text(stringResource(R.string.tasks_empty_group), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(cards, key = { it.id }) { t -> TaskCard(t, profiles, KanbanRules.section(t), onOpen) }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskCard(t: KanbanTask, profiles: List<Profile>, section: TaskSection?, onOpen: (KanbanTask) -> Unit) {
  val src = remember { MutableInteractionSource() }
  val haptics = rememberHaptics()
  val waiting = section == TaskSection.ASKED || section == TaskSection.STOPPED
  val shape = RoundedCornerShape(20.dp)
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainer, shape = shape,
    border = if (waiting) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)) else null,
    modifier = Modifier.fillMaxWidth().pressScale(src, 0.98f).clip(shape).clickable(src, LocalIndication.current) { haptics.tick(); onOpen(t) },
  ) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        AssigneeAvatar(t.assignee, profiles, 24.dp)
        Spacer(Modifier.size(10.dp))
        Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
      }
      val line = when {
        t.status == KanbanStatus.RUNNING -> KanbanRules.runningMinutes(t, System.currentTimeMillis() / 1000)?.let { stringResource(R.string.tasks_running_for, it.toInt()) }
        else -> null
      }
      // What the card has to say: a stopped card's error, a question or result, a running card's latest summary.
      val preview = when {
        section == TaskSection.STOPPED -> t.lastFailureError ?: t.output
        t.status == KanbanStatus.BLOCKED || t.status == KanbanStatus.DONE -> t.output
        else -> null
      }?.let(com.jeiel85.caduceus.ui.notify.ActivityNotifier::plainText)
      line?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary) }
      preview?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
      val chips = buildList {
        t.progress?.let { (done, total) -> add(Chip("$done/$total", Icons.Filled.AccountTree, false)) }
        if (t.commentCount > 0) add(Chip("${t.commentCount}", Icons.Filled.ChatBubbleOutline, false))
        if (t.consecutiveFailures > 0 && t.status != KanbanStatus.DONE) add(Chip(null, null, true, failures = t.consecutiveFailures))
        if (t.warnings > 0 && t.status != KanbanStatus.DONE) add(Chip(null, null, true))
      }
      if (chips.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        chips.forEach { ChipView(it) }
      }
    }
  }
}

private data class Chip(val text: String?, val icon: androidx.compose.ui.graphics.vector.ImageVector?, val alert: Boolean, val failures: Int = 0)

@Composable
private fun ChipView(c: Chip) {
  val bg = if (c.alert) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHighest
  val fg = if (c.alert) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
  Row(Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
    c.icon?.let { Icon(it, null, Modifier.size(13.dp), tint = fg); Spacer(Modifier.size(4.dp)) }
    val text = c.text ?: if (c.failures > 0) stringResource(R.string.tasks_chip_failed, c.failures) else stringResource(R.string.tasks_chip_warning)
    Text(text, style = MaterialTheme.typography.labelSmall, color = fg)
  }
}

/** The card's bot as the chat list shows it; the user's own cards get a person icon. */
@Composable
fun AssigneeAvatar(assignee: String?, profiles: List<Profile>, size: Dp) {
  if (assignee.isNullOrBlank()) {
    Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
      Icon(Icons.Filled.Person, null, Modifier.size(size * 0.62f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    return
  }
  BotAvatar(profileFor(assignee, profiles), size)
}

/** The roster entry for [name], or a bare one for a profile the app has not loaded. */
fun profileFor(name: String, profiles: List<Profile>): Profile =
  profiles.firstOrNull { it.name == name } ?: Profile(name, "", "", false, false, 0, "")

fun assigneeLabel(name: String?, profiles: List<Profile>, me: String): String =
  if (name.isNullOrBlank()) me else profileFor(name, profiles).label

@Composable
fun groupLabel(g: TaskGroup): String = stringResource(
  when (g) {
    TaskGroup.NEEDS_YOU -> R.string.tasks_group_needs_you
    TaskGroup.ACTIVE -> R.string.tasks_group_active
    TaskGroup.WAITING -> R.string.tasks_group_waiting
    TaskGroup.DONE -> R.string.tasks_group_done
  },
)

@Composable
fun sectionLabel(s: TaskSection): String = stringResource(
  when (s) {
    TaskSection.ASKED -> R.string.tasks_section_asked
    TaskSection.STOPPED -> R.string.tasks_section_stopped
    TaskSection.MINE -> R.string.tasks_section_mine
    TaskSection.RUNNING -> R.string.tasks_section_running
    TaskSection.REVIEW -> R.string.tasks_section_review
    TaskSection.READY -> R.string.tasks_section_ready
    TaskSection.AFTER_PARENTS -> R.string.tasks_section_after_parents
    TaskSection.HELD -> R.string.tasks_section_held
    TaskSection.IDEA -> R.string.tasks_section_idea
    TaskSection.DONE -> R.string.tasks_section_done
  },
)

@Composable
fun columnLabel(status: String): String = when (status) {
  KanbanStatus.TRIAGE -> stringResource(R.string.tasks_col_triage)
  KanbanStatus.TODO -> stringResource(R.string.tasks_col_todo)
  KanbanStatus.SCHEDULED -> stringResource(R.string.tasks_col_scheduled)
  KanbanStatus.READY -> stringResource(R.string.tasks_col_ready)
  KanbanStatus.RUNNING -> stringResource(R.string.tasks_col_running)
  KanbanStatus.BLOCKED -> stringResource(R.string.tasks_col_blocked)
  KanbanStatus.REVIEW -> stringResource(R.string.tasks_col_review)
  KanbanStatus.DONE -> stringResource(R.string.tasks_col_done)
  else -> status
}

/**
 * New task: a title and a bot are enough. "Only me" makes it the user's own card (no bot, parked);
 * with a bot it either starts within a minute or waits on hold (see KanbanApi.create).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateTaskSheet(profiles: List<Profile>, initialBot: String?, onDismiss: () -> Unit, onCreate: (title: String, body: String?, assignee: String?, start: Boolean) -> Unit) {
  val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var title by rememberSaveable { mutableStateOf("") }
  var body by rememberSaveable { mutableStateOf("") }
  var showBody by rememberSaveable { mutableStateOf(false) }
  var bot by rememberSaveable { mutableStateOf(initialBot ?: profiles.firstOrNull { it.isDefault }?.name ?: profiles.firstOrNull()?.name) }
  var start by rememberSaveable { mutableStateOf(true) }
  val haptics = rememberHaptics()
  ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
      Text(stringResource(R.string.tasks_new), style = MaterialTheme.typography.titleLarge)
      OutlinedTextField(
        value = title, onValueChange = { title = it }, modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.tasks_create_what)) }, maxLines = 3,
      )
      if (showBody) {
        OutlinedTextField(
          value = body, onValueChange = { body = it }, modifier = Modifier.fillMaxWidth(),
          label = { Text(stringResource(R.string.tasks_create_body)) }, minLines = 3, maxLines = 8,
        )
      } else {
        TextButton(onClick = { showBody = true }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.tasks_create_body)) }
      }
      Text(stringResource(R.string.tasks_create_bot), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
          selected = bot == null, onClick = { bot = null },
          label = { Text(stringResource(R.string.tasks_only_me)) }, leadingIcon = { AssigneeAvatar(null, profiles, 20.dp) },
        )
        profiles.forEach { p ->
          FilterChip(
            selected = bot == p.name, onClick = { bot = p.name },
            label = { Text(p.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }, leadingIcon = { BotAvatar(p, 20.dp) },
          )
        }
      }
      if (bot != null) {
        Text(stringResource(R.string.tasks_create_when), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
          SegmentedButton(selected = start, onClick = { start = true }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.tasks_create_now)) }
          SegmentedButton(selected = !start, onClick = { start = false }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.tasks_create_hold)) }
        }
      }
      val botLabel = bot?.let { profileFor(it, profiles).let { p -> p.displayName.ifEmpty { p.label } } }
      Text(
        stringResource(
          when {
            botLabel == null -> R.string.tasks_create_mine_hint
            start -> R.string.tasks_create_go_hint
            else -> R.string.tasks_create_hold_hint
          },
        ),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Button(
        onClick = { haptics.confirm(); onCreate(title.trim(), body.trim().ifEmpty { null }, bot, start && bot != null) },
        enabled = title.isNotBlank(), modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          when {
            botLabel == null -> stringResource(R.string.tasks_create_mine_go)
            start -> stringResource(R.string.tasks_create_go, botLabel)
            else -> stringResource(R.string.tasks_create_hold_go)
          },
        )
      }
    }
  }
}

/** The Home card: how many tasks wait on the user; tapping opens that group. */
@Composable
fun TasksWaitingCard(count: Int, onOpen: () -> Unit) {
  val shape = RoundedCornerShape(20.dp)
  Surface(
    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f), shape = shape,
    modifier = Modifier.fillMaxWidth().clip(shape).clickable(onClick = onOpen),
  ) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
      Icon(Icons.Filled.ViewKanban, null, tint = MaterialTheme.colorScheme.onErrorContainer)
      Spacer(Modifier.size(10.dp))
      Text(
        stringResource(R.string.tasks_home_waiting, count), color = MaterialTheme.colorScheme.onErrorContainer,
        style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
      )
    }
  }
}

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ViewKanban
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.KanbanStatus
import com.jeiel85.caduceus.data.model.KanbanTask
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.ui.InnerSwipeGuard
import com.jeiel85.caduceus.ui.KeepSidewaysDrag
import com.jeiel85.caduceus.ui.components.SkeletonList
import com.jeiel85.caduceus.ui.components.pressScale
import com.jeiel85.caduceus.ui.components.rememberHaptics
import com.jeiel85.caduceus.ui.home.BotAvatar
import com.jeiel85.caduceus.ui.kit.Field
import com.jeiel85.caduceus.ui.kit.LightButton
import com.jeiel85.caduceus.ui.kit.Note
import com.jeiel85.caduceus.ui.kit.OnRail
import com.jeiel85.caduceus.ui.kit.PartTitle
import com.jeiel85.caduceus.ui.kit.Pick
import com.jeiel85.caduceus.ui.kit.TextAction
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.staff.AgentState
import com.jeiel85.caduceus.ui.staff.Mood
import com.jeiel85.caduceus.ui.staff.Rail
import com.jeiel85.caduceus.ui.staff.RailEdge
import com.jeiel85.caduceus.ui.staff.StaffMark
import com.jeiel85.caduceus.ui.theme.lume
import kotlinx.coroutines.flow.drop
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
      horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
    ) {
      if (boardView) {
        // One chip per server column; a tap jumps straight to it.
        items(columns.size) { i ->
          val (status, cards) = columns[i]
          Pick(columnLabel(status), pager.currentPage == i, { scope.launch { pager.animateScrollToPage(i) } }, count = cards.size)
        }
      } else {
        items(TaskGroup.entries, key = { it.name }) { g ->
          val n = KanbanRules.count(tasks, g)
          Pick(groupLabel(g), groups.targetPage == g.ordinal, { onGroup(g) }, count = n.takeIf { g != TaskGroup.DONE })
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

/** Words in the middle of the page; a list, so pulling down still refreshes. */
@Composable
private fun Message(text: String) {
  LazyColumn(Modifier.fillMaxSize()) {
    item {
      Column(Modifier.fillParentMaxHeight().fillMaxWidth(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Note(text, null, mark = { StaffMark(AgentState(Mood.REST), 52.dp) })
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
      stringResource(if (boardView) R.string.tasks_view_list else R.string.tasks_view_board), tint = lume.ink,
    )
  }
}

@Composable
private fun GroupList(tasks: List<KanbanTask>, group: TaskGroup, profiles: List<Profile>, onOpen: (KanbanTask) -> Unit) {
  val sections = KanbanRules.sections(tasks, group)
  if (sections.isEmpty()) {
    Message(stringResource(if (group == TaskGroup.NEEDS_YOU) R.string.tasks_empty_needs_you else R.string.tasks_empty_group))
    return
  }
  Box(Modifier.fillMaxSize()) {
    Rail()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
      sections.forEach { (section, cards) ->
        item(key = "s-" + section.name) { PartTitle(sectionLabel(section), Modifier.padding(start = RailEdge, end = 16.dp)) }
        items(cards, key = { it.id }) { t -> Box(Modifier.animateItem()) { TaskRow(t, profiles, section, onOpen) } }
      }
    }
  }
}

/** One server column per page; the next column peeks in from the right (the chips above jump between them). */
@Composable
private fun BoardView(
  columns: List<Pair<String, List<KanbanTask>>>, pager: androidx.compose.foundation.pager.PagerState, profiles: List<Profile>, onOpen: (KanbanTask) -> Unit,
) {
  HorizontalPager(pager, Modifier.fillMaxSize(), contentPadding = PaddingValues(end = 52.dp)) { page ->
    val (status, cards) = columns[page]
    Box(Modifier.fillMaxSize()) {
      Rail()
      LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
        item { PartTitle(columnLabel(status), Modifier.padding(start = RailEdge)) }
        if (cards.isEmpty()) item { Words(stringResource(R.string.tasks_empty_group), Modifier.padding(start = RailEdge, top = 8.dp), MaterialTheme.typography.bodyMedium, lume.soft) }
        items(cards, key = { it.id }) { t -> TaskRow(t, profiles, KanbanRules.section(t), onOpen) }
      }
    }
  }
}

/** Who a card waits for, in the app's colours: the user, the agent, or nobody. */
@Composable
internal fun sectionInk(s: TaskSection?): Color = when (s) {
  TaskSection.ASKED -> lume.gate
  TaskSection.STOPPED -> lume.bad
  TaskSection.MINE -> lume.you
  TaskSection.RUNNING, TaskSection.REVIEW, TaskSection.READY -> lume.agent
  else -> lume.faint
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskRow(t: KanbanTask, profiles: List<Profile>, section: TaskSection?, onOpen: (KanbanTask) -> Unit) {
  val src = remember { MutableInteractionSource() }; val haptics = rememberHaptics(); val c = lume; val ink = sectionInk(section)
  val waiting = section == TaskSection.ASKED || section == TaskSection.STOPPED
  OnRail(ink, at = 31.dp, hollow = section == TaskSection.RUNNING || section == TaskSection.HELD || section == TaskSection.IDEA || section == TaskSection.AFTER_PARENTS, size = if (waiting || section == TaskSection.RUNNING) 11.dp else 9.dp) {
    Column(
      Modifier.fillMaxWidth().padding(end = 14.dp, top = 4.dp, bottom = 4.dp).pressScale(src, 0.985f).clip(RoundedCornerShape(18.dp))
        .then(if (waiting) Modifier.background(if (section == TaskSection.STOPPED) c.badWash else c.gateWash) else Modifier)
        .clickable(src, LocalIndication.current) { haptics.tick(); onOpen(t) }.padding(start = if (waiting) 14.dp else 0.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        AssigneeAvatar(t.assignee, profiles, 28.dp)
        Spacer(Modifier.size(11.dp))
        Text(t.title, style = MaterialTheme.typography.titleMedium, color = if (section == TaskSection.DONE) c.soft else c.ink, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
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
      line?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = c.agent) }
      preview?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (waiting) c.ink else c.soft, maxLines = if (waiting) 3 else 2, overflow = TextOverflow.Ellipsis) }
      val marks = buildList {
        t.progress?.let { (done, total) -> add(Triple("$done/$total", Icons.Filled.AccountTree, false)) }
        if (t.commentCount > 0) add(Triple("${t.commentCount}", Icons.Filled.ChatBubbleOutline, false))
        if (t.consecutiveFailures > 0 && t.status != KanbanStatus.DONE) add(Triple(stringResource(R.string.tasks_chip_failed, t.consecutiveFailures), null, true))
        if (t.warnings > 0 && t.status != KanbanStatus.DONE) add(Triple(stringResource(R.string.tasks_chip_warning), null, true))
      }
      if (marks.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        marks.forEach { (text, icon, alert) ->
          Row(verticalAlignment = Alignment.CenterVertically) {
            icon?.let { Icon(it, null, Modifier.size(15.dp), tint = c.soft); Spacer(Modifier.size(5.dp)) }
            Text(text, style = MaterialTheme.typography.labelMedium, color = if (alert) c.bad else c.soft)
          }
        }
      }
    }
  }
}

/** The card's bot as the chat list shows it; the user's own cards get a person icon. */
@Composable
fun AssigneeAvatar(assignee: String?, profiles: List<Profile>, size: Dp) {
  if (assignee.isNullOrBlank()) {
    Box(Modifier.size(size).clip(CircleShape).background(lume.youWash), contentAlignment = Alignment.Center) {
      Icon(Icons.Filled.Person, null, Modifier.size(size * 0.62f), tint = lume.you)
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
  val c = lume
  ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = c.raised) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(start = 22.dp, end = 22.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
      Words(stringResource(R.string.tasks_new), style = MaterialTheme.typography.headlineSmall, title = true)
      Field(title, { title = it }, stringResource(R.string.tasks_create_what), maxLines = 3)
      if (showBody) Field(body, { body = it }, stringResource(R.string.tasks_create_body), maxLines = 8)
      else TextAction(stringResource(R.string.tasks_create_body), { showBody = true }, Modifier.offset(x = (-14).dp))
      Words(stringResource(R.string.tasks_create_bot), style = MaterialTheme.typography.titleSmall, color = c.soft)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Pick(stringResource(R.string.tasks_only_me), bot == null, { bot = null }, mark = { AssigneeAvatar(null, profiles, 24.dp) })
        profiles.forEach { p -> Pick(p.label, bot == p.name, { bot = p.name }, mark = { BotAvatar(p, 24.dp) }) }
      }
      if (bot != null) {
        Words(stringResource(R.string.tasks_create_when), style = MaterialTheme.typography.titleSmall, color = c.soft)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Pick(stringResource(R.string.tasks_create_now), start, { start = true })
          Pick(stringResource(R.string.tasks_create_hold), !start, { start = false })
        }
      }
      val botLabel = bot?.let { profileFor(it, profiles).let { p -> p.displayName.ifEmpty { p.label } } }
      Words(
        stringResource(when { botLabel == null -> R.string.tasks_create_mine_hint; start -> R.string.tasks_create_go_hint; else -> R.string.tasks_create_hold_hint }),
        style = MaterialTheme.typography.bodyMedium, color = c.soft,
      )
      LightButton(
        when { botLabel == null -> stringResource(R.string.tasks_create_mine_go); start -> stringResource(R.string.tasks_create_go, botLabel); else -> stringResource(R.string.tasks_create_hold_go) },
        { haptics.confirm(); onCreate(title.trim(), body.trim().ifEmpty { null }, bot, start && bot != null) }, Modifier.fillMaxWidth(), enabled = title.isNotBlank(),
      )
    }
  }
}

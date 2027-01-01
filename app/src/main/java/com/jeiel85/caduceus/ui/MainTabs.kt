package com.jeiel85.caduceus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewKanban
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.ui.admin.AdminPage
import com.jeiel85.caduceus.ui.admin.AdminViewModel
import com.jeiel85.caduceus.ui.admin.ManageScreen
import com.jeiel85.caduceus.ui.components.rememberHaptics
import com.jeiel85.caduceus.ui.home.CronScreen
import com.jeiel85.caduceus.ui.home.HomeScreen
import com.jeiel85.caduceus.ui.home.LocalBotAvatars
import com.jeiel85.caduceus.ui.home.SessionsScreen
import com.jeiel85.caduceus.ui.home.Trouble
import com.jeiel85.caduceus.ui.kanban.BoardViewButton
import com.jeiel85.caduceus.ui.kanban.CreateTaskSheet
import com.jeiel85.caduceus.ui.kanban.KanbanScreen
import com.jeiel85.caduceus.ui.kanban.KanbanViewModel
import com.jeiel85.caduceus.ui.kanban.TaskGroup
import com.jeiel85.caduceus.ui.kit.LightButton
import com.jeiel85.caduceus.ui.kit.Note
import com.jeiel85.caduceus.ui.kit.TextAction
import com.jeiel85.caduceus.ui.kit.Tone
import com.jeiel85.caduceus.ui.kit.TopLine
import com.jeiel85.caduceus.ui.notify.NotificationCenterButton
import com.jeiel85.caduceus.ui.notify.rememberNotificationAsk
import com.jeiel85.caduceus.ui.staff.AgentState
import com.jeiel85.caduceus.ui.staff.Moods
import com.jeiel85.caduceus.ui.staff.StaffMark
import com.jeiel85.caduceus.ui.theme.lume
import com.jeiel85.caduceus.watch.WatchPrefs
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

internal enum class Tab(val label: Int, val icon: ImageVector) {
  HOME(R.string.nav_home, Icons.Filled.Home), CHATS(R.string.nav_chats, Icons.AutoMirrored.Filled.Chat), TASKS(R.string.nav_tasks, Icons.Filled.ViewKanban),
  CRON(R.string.nav_cron, Icons.Filled.Schedule), MANAGE(R.string.nav_manage, Icons.Filled.Tune),
}

/** The five main screens, side by side, and the line under them. */
@Composable
internal fun MainTabs(
  main: MainViewModel, dash: DashboardViewModel, admin: AdminViewModel, kanban: KanbanViewModel,
  link: LinkState, tab: Tab, onTab: (Tab) -> Unit, go: (Route) -> Unit,
) {
  val kanbanState by kanban.state.collectAsStateWithLifecycle()
  val tasksWaiting by kanban.needsYou.collectAsStateWithLifecycle()
  val kanbanToast by kanban.toast.collectAsStateWithLifecycle()
  var taskGroup by rememberSaveable { mutableStateOf(TaskGroup.NEEDS_YOU) }
  var creating by rememberSaveable { mutableStateOf(false) }
  var boardView by rememberSaveable { mutableStateOf(false) }
  val bots by dash.bots.collectAsStateWithLifecycle()
  val avatars by dash.avatars.collectAsStateWithLifecycle()
  var byBot by rememberSaveable { mutableStateOf(true) }
  val servers by main.servers.collectAsStateWithLifecycle()
  val pairing by admin.pairing.collectAsStateWithLifecycle()
  val pendingPairings = pairing.data?.pending?.size ?: 0
  val overview by dash.overview.collectAsStateWithLifecycle()
  val sessions by dash.sessions.collectAsStateWithLifecycle()
  // The bot list is built from the recent sessions, not the archive: back on it (also after returning from a
  // conversation, when this screen starts on the bot list again), the archive view is left.
  LaunchedEffect(byBot, sessions.archived, sessions.query) {
    if (byBot && sessions.archived && sessions.query.isBlank()) dash.showArchived(false)
  }
  val toast by dash.toast.collectAsStateWithLifecycle()
  val renamed = stringResource(R.string.chats_renamed); val deleted = stringResource(R.string.chats_deleted)
  val pinnedDone = stringResource(R.string.chats_pin_done); val unpinnedDone = stringResource(R.string.chats_unpin_done)
  val archivedDone = stringResource(R.string.chats_archive_done); val unarchivedDone = stringResource(R.string.chats_unarchive_done)
  val snack = remember { SnackbarHostState() }
  // Consumed after it was shown: consuming first changes this effect's key, which cancels the snackbar at once.
  LaunchedEffect(toast) { toast?.let { snack.showSnackbar(it); dash.consumeToast() } }
  LaunchedEffect(kanbanToast) { kanbanToast?.let { snack.showSnackbar(it); kanban.consumeToast() } }
  val active = servers.firstOrNull { it.id == main.activeId }
  // Cron results are notified from the background (on by default), so ask for the permission once here.
  val askNotifications = rememberNotificationAsk()
  val context = LocalContext.current
  LaunchedEffect(Unit) { if (WatchPrefs.cronAlerts(context)) askNotifications() }

  // One-hand navigation (docs/DESIGN.md §3.8): the tabs are pages that follow the finger. [tab] (saved
  // across routes and recreation) is the settled page; the line below shows [shown] while a page moves.
  val pager = rememberPagerState(initialPage = tab.ordinal) { Tab.entries.size }
  val scope = rememberCoroutineScope()
  val haptics = rememberHaptics()
  val dragged by pager.interactionSource.collectIsDraggedAsState()
  val shown = Tab.entries[shownPage(dragged, pager.currentPage, pager.targetPage)]
  // A tapped tab settles without the swipe tick; -1 = none pending.
  val tapped = remember { intArrayOf(-1) }
  val select: (Tab) -> Unit = { t ->
    if (t.ordinal != pager.settledPage) tapped[0] = t.ordinal
    scope.launch { pager.animateScrollToPage(t.ordinal) }
  }
  val settledTab by rememberUpdatedState(onTab)
  LaunchedEffect(pager) {
    snapshotFlow { pager.settledPage }.drop(1).collect { p ->
      if (p != tapped[0]) haptics.tick()
      tapped[0] = -1
      settledTab(Tab.entries[p])
    }
  }

  val running = kanbanState.board?.tasks?.count { it.status == "running" } ?: 0
  val agent = Moods.of(link, overview.status?.gatewayRunning, running)
  val online = link is LinkState.Online

  CompositionLocalProvider(LocalBotAvatars provides avatars) {
    if (creating) {
      val added = stringResource(R.string.tasks_created)
      CreateTaskSheet(overview.profiles, initialBot = null, onDismiss = { creating = false }) { title, body, bot, start ->
        creating = false
        // Show where the new card lands: the user's own and held cards wait, a started one is queued.
        taskGroup = if (bot == null) TaskGroup.NEEDS_YOU else TaskGroup.WAITING
        kanban.create(title, body, bot, start, added) {}
      }
    }
    Column(Modifier.fillMaxSize().background(lume.ground)) {
      Box(Modifier.weight(1f).fillMaxWidth()) {
        MainTabPager(pager, Modifier.fillMaxSize()) { page ->
          val pageTab = Tab.entries[page]
          if (pageTab == Tab.HOME) Column(Modifier.fillMaxSize()) {
            // GitHub build: "a new version is out" (Play build: nothing). It takes the status bar's room itself.
            var banner by remember { mutableStateOf(false) }
            Box(Modifier.onSizeChanged { banner = it.height > 0 }) { com.jeiel85.caduceus.update.UpdateBanner() }
            Box(Modifier.weight(1f).then(if (banner) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
              HomeScreen(
                agent, serverName = active?.name ?: "", version = (link as? LinkState.Online)?.version, overview = overview,
                onRefresh = { dash.refreshOverview(); admin.loadPairing() },
                onNewChat = { p -> main.activeId?.let { go(Route.Thread(it, p.name, p.label, fresh = true)) } },
                onOpenBot = { p -> main.activeId?.let { go(Route.Thread(it, p.name, p.label)) } },
                onOpenCron = { select(Tab.CRON) },
                trouble = trouble(link, main::reconnect) { go(Route.Connect(main.activeId)) }, tasksRunning = running,
                pendingPairings = pendingPairings, onOpenPairing = { go(Route.Admin(AdminPage.MESSAGING)) },
                tasksWaiting = tasksWaiting, onOpenTasks = { taskGroup = TaskGroup.NEEDS_YOU; select(Tab.TASKS) },
              )
              // Below the banner: over it, it would cover the button that puts the banner away.
              Box(Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.statusBars).padding(6.dp)) { NotificationCenterButton { go(Route.Center) } }
            }
          } else Column(Modifier.fillMaxSize()) {
            TopLine(stringResource(pageTab.label)) {
              if (pageTab == Tab.CHATS && online && !byBot) IconButton({ go(Route.Chat(null, null)) }) { Icon(Icons.Filled.Edit, stringResource(R.string.chat_new), tint = lume.you) }
              if (pageTab == Tab.TASKS && online) {
                if (!kanbanState.board?.tasks.isNullOrEmpty()) BoardViewButton(boardView) { boardView = it }
                if (!kanbanState.unavailable && kanbanState.board != null) IconButton({ creating = true }) { Icon(Icons.Filled.Add, stringResource(R.string.tasks_new), tint = lume.you) }
              }
              NotificationCenterButton { go(Route.Center) }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
              if (pageTab != Tab.MANAGE && !online) Offline(agent, trouble(link, main::reconnect) { go(Route.Connect(main.activeId)) })
              else when (pageTab) {
                Tab.CHATS -> SessionsScreen(
                  sessions, overview.profiles, bots, byBot, onByBot = { byBot = it },
                  onOpenBot = { b -> main.activeId?.let { go(Route.Thread(it, b.profile.name, b.profile.label)) } },
                  onQuery = dash::setQuery,
                  onRefresh = { dash.refreshOverview(); dash.refreshSessions() }, onOpen = { go(Route.Chat(it.id, it.profile, it.title)) },
                  onRename = { s, t -> dash.renameSession(s, t, renamed) }, onDelete = { dash.deleteSession(it, deleted) },
                  onLoadMore = dash::loadMoreSessions,
                  onPin = { s, on -> dash.pinSession(s, on, if (on) pinnedDone else unpinnedDone) },
                  onArchive = { s, on -> dash.archiveSession(s, on, if (on) archivedDone else unarchivedDone) },
                  onArchivedView = dash::showArchived,
                )
                Tab.TASKS -> {
                  // Live updates only while the tab is the settled page.
                  val visible = pager.settledPage == Tab.TASKS.ordinal
                  DisposableEffect(visible) {
                    if (visible) kanban.watch()
                    onDispose { if (visible) kanban.unwatch() }
                  }
                  KanbanScreen(
                    kanbanState, overview.profiles, taskGroup, onGroup = { taskGroup = it }, onRefresh = { kanban.refresh() },
                    onOpen = { go(Route.Task(it.id)) }, tabs = pager, boardView = boardView,
                  )
                }
                Tab.CRON -> {
                  val started = stringResource(R.string.cron_triggered, "%s")
                  CronScreen(
                    overview.cron, overview.loading, onRefresh = { dash.refreshOverview() },
                    onAction = { job, action -> dash.cronAction(job, action, if (action == "trigger") started.format(job.name) else null) },
                    loadRuns = { dash.cronRuns(it) }, onOpenRun = { run, job -> go(Route.Chat(run.sessionId, job.profile, job.name)) },
                  )
                }
                else -> ManageScreen(pendingPairings) { go(Route.Admin(it)) }
              }
            }
          }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
      }
      TabLine(pager, shown, { when (it) { Tab.MANAGE -> pendingPairings; Tab.TASKS -> tasksWaiting; else -> 0 } }, select)
    }
  }
}

@Composable
private fun trouble(link: LinkState, onRetry: () -> Unit, onEdit: () -> Unit): Trouble? = when (link) {
  is LinkState.Failed -> Trouble(failureText(link), link.needsSignIn, onRetry, onEdit)
  is LinkState.Idle -> Trouble(stringResource(R.string.offline), false, onRetry, onEdit)
  else -> null
}

/** A tab that has nothing to show without the server. Home says the same at length. */
@Composable
internal fun Offline(agent: AgentState, trouble: Trouble?) {
  Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
    Note(
      stringResource(if (trouble == null) R.string.connecting else R.string.home_said_down), trouble?.why, Modifier.padding(vertical = 32.dp),
      mark = { StaffMark(agent, 104.dp) },
      action = trouble?.let { t ->
        {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (t.needsSignIn) LightButton(stringResource(R.string.action_sign_in), t.onEdit)
            else { LightButton(stringResource(R.string.action_retry), t.onRetry); TextAction(stringResource(R.string.connect_edit_title), t.onEdit) }
          }
        }
      },
    )
  }
}

/**
 * The staff laid on its side: one line along the bottom, with the bead that glides to the page in view.
 * It follows the finger with the pages ([indicatorCenter]).
 */
@Composable
internal fun TabLine(pager: PagerState, shown: Tab, badge: (Tab) -> Int, onSelect: (Tab) -> Unit) {
  val c = lume
  // Icon centres in window coordinates.
  val centres = remember { mutableStateListOf(*Array(Tab.entries.size) { Offset.Unspecified }) }
  var origin by remember { mutableStateOf(Offset.Zero) }
  // Five names share the width of a phone: they grow with the font size up to what the longest of them leaves room for.
  val d = LocalDensity.current; val measure = rememberTextMeasurer(); val style = MaterialTheme.typography.labelSmall
  val names = Tab.entries.map { stringResource(it.label) }
  val widest = remember(names, style, d.density) { names.maxOf { measure.measure(it, style, maxLines = 1, density = Density(d.density)).size.width } }
  BoxWithConstraints { CompositionLocalProvider(LocalDensity provides Density(d.density, minOf(d.fontScale, 1.25f, (constraints.maxWidth - 24 * d.density) / names.size / widest))) {
    Row(
      Modifier.fillMaxWidth().background(c.ground).onGloballyPositioned { origin = it.positionInWindow() }
        .drawBehind {
          val y = 1.5.dp.toPx(); val w = 1.5.dp.toPx()
          drawLine(Brush.horizontalGradient(listOf(c.rod.copy(alpha = .12f), c.rod.copy(alpha = .55f), c.rod.copy(alpha = .12f))), Offset(0f, y), Offset(size.width, y), w)
          val at = indicatorCenter(centres, pager.currentPage + pager.currentPageOffsetFraction) ?: return@drawBehind
          val x = at.x - origin.x; val r = 4.5.dp.toPx()
          // The two streams close in on the bead.
          val span = 46.dp.toPx()
          drawLine(Brush.horizontalGradient(listOf(c.you.copy(alpha = 0f), c.you), x - span, x), Offset(x - span, y), Offset(x, y), w * 1.5f)
          drawLine(Brush.horizontalGradient(listOf(c.agent, c.agent.copy(alpha = 0f)), x, x + span), Offset(x, y), Offset(x + span, y), w * 1.5f)
          drawCircle(Brush.radialGradient(listOf(c.rod.copy(alpha = if (c.dark) .34f else .22f), Color.Transparent), Offset(x, y), r * 4), r * 4, Offset(x, y))
          drawCircle(c.ground, r * 1.5f, Offset(x, y)); drawCircle(c.rod, r, Offset(x, y)); drawCircle(Color.White.copy(alpha = .6f), r * .4f, Offset(x, y))
        }
        .windowInsetsPadding(WindowInsets.navigationBars).selectableGroup().padding(horizontal = 2.dp),
    ) { Tab.entries.forEach { t -> TabItem(t, shown == t, badge(t), { centres[t.ordinal] = it }) { onSelect(t) } } }
  } }
}

@Composable
private fun RowScope.TabItem(t: Tab, on: Boolean, badge: Int, onCentre: (Offset) -> Unit, onClick: () -> Unit) {
  val c = lume; val name = stringResource(t.label); val waiting = if (badge > 0) name + ", " + stringResource(R.string.nav_waiting, badge) else null
  Column(
    Modifier.weight(1f).selectable(on, remember { MutableInteractionSource() }, null, role = Role.Tab, onClick = onClick).semantics { waiting?.let { contentDescription = it } }.heightIn(min = 66.dp).padding(top = 14.dp, bottom = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Box(Modifier.onGloballyPositioned { onCentre(it.boundsInWindow().center) }) {
      Icon(t.icon, null, Modifier.size(24.dp), tint = if (on) c.ink else c.faint)
      if (badge > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 13.dp, y = (-7).dp).clip(CircleShape).background(c.gate).widthIn(min = 18.dp).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
        Text(if (badge > 99) "99+" else "$badge", style = MaterialTheme.typography.labelSmall, color = c.onGate, maxLines = 1)
      }
    }
    Spacer(Modifier.size(4.dp))
    Text(name, style = MaterialTheme.typography.labelSmall, color = lerp(c.soft, c.ink, if (on) 1f else 0f), maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}

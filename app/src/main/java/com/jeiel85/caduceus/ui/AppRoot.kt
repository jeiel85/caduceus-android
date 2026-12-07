package com.jeiel85.caduceus.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ViewKanban
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jeiel85.caduceus.AppLocale
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.ui.admin.AdminFrame
import com.jeiel85.caduceus.ui.admin.AdminPage
import com.jeiel85.caduceus.ui.admin.AdminViewModel
import com.jeiel85.caduceus.ui.admin.LogsContent
import com.jeiel85.caduceus.ui.admin.ManageScreen
import com.jeiel85.caduceus.ui.admin.McpContent
import com.jeiel85.caduceus.ui.admin.MessagingContent
import com.jeiel85.caduceus.ui.admin.SkillsContent
import com.jeiel85.caduceus.ui.admin.SystemContent
import com.jeiel85.caduceus.ui.admin.UsageContent
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import com.jeiel85.caduceus.ui.chat.ChatScreen
import com.jeiel85.caduceus.ui.chat.ChatViewModel
import com.jeiel85.caduceus.ui.components.BrandMark
import com.jeiel85.caduceus.ui.connect.ConnectScreen
import com.jeiel85.caduceus.ui.home.CronScreen
import com.jeiel85.caduceus.ui.home.HomeScreen
import com.jeiel85.caduceus.ui.home.SessionsScreen
import com.jeiel85.caduceus.ui.settings.SettingsScreen

private enum class Tab(val label: Int) { HOME(R.string.nav_home), CHATS(R.string.nav_chats), TASKS(R.string.nav_tasks), CRON(R.string.nav_cron), MANAGE(R.string.nav_manage) }

/**
 * Navigation state that must outlive an activity recreation (rotation, dark-mode switch): the
 * current route, and one view-model store per open chat so the live session is kept, not closed.
 */
internal class NavViewModel : androidx.lifecycle.ViewModel() {
  val route = mutableStateOf<Route>(Route.Main)
  private val stores = HashMap<Long, androidx.lifecycle.ViewModelStore>()
  /** The stored session each open chat is on (a new chat's route has none), so a tapped notification for it does not reopen it. */
  val storedIds = HashMap<Long, String>()

  fun storeOwner(nonce: Long) = object : androidx.lifecycle.ViewModelStoreOwner {
    override val viewModelStore = stores.getOrPut(nonce) { androidx.lifecycle.ViewModelStore() }
  }

  /** The chat route was really left: clearing runs ChatViewModel.onCleared (session.close). */
  fun release(nonce: Long) {
    stores.remove(nonce)?.clear()
    storedIds.remove(nonce)
  }

  override fun onCleared() {
    stores.values.forEach { it.clear() }
    stores.clear()
  }
}

internal sealed interface Route {
  data object Main : Route
  data class Chat(val storedId: String?, val profile: String?, val title: String = "", val nonce: Long = System.nanoTime()) : Route
  /**
   * A bot's whole conversation on one server (docs/DECISIONS.md D-016): two servers can both have a
   * "default" bot. [fresh] starts a new session instead of continuing the latest.
   */
  data class Thread(
    val serverId: String, val profile: String, val label: String, val fresh: Boolean = false, val nonce: Long = System.nanoTime(),
    /** Shared from another app: put into the message box when the conversation opens. */
    val share: com.jeiel85.caduceus.ui.chat.SharedContent? = null,
  ) : Route
  data class Connect(val editId: String?, val prefill: com.jeiel85.caduceus.data.ConnectLink? = null) : Route
  data class Admin(val page: AdminPage) : Route
  /** One kanban card on the active server (docs/DECISIONS.md D-020). */
  /** [back]: the cards opened on the way here (a linked parent or child), so Back returns to them. */
  data class Task(val id: String, val back: List<String> = emptyList()) : Route
  data object Center : Route
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(
  main: MainViewModel = viewModel(), dash: DashboardViewModel = viewModel(), admin: AdminViewModel = viewModel(),
  kanban: com.jeiel85.caduceus.ui.kanban.KanbanViewModel = viewModel(),
) {
  val nav: NavViewModel = viewModel()
  val photoOnly = stringResource(R.string.chat_photo_only)
  val servers by main.servers.collectAsStateWithLifecycle()
  val link by main.link.collectAsStateWithLifecycle()
  var route by nav.route
  var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
  val incoming = LocalContext.current.container.incomingLink
  val link0 by incoming.collectAsStateWithLifecycle()
  LaunchedEffect(link0) { link0?.let { route = Route.Connect(null, it); incoming.value = null } }
  // A tapped reply or cron notification: switch to its server if needed, then open the conversation
  // (the chat retries until the switched link is online).
  val openChat = LocalContext.current.container.openChat
  val botNames = LocalContext.current.container.botNames
  val open0 by openChat.collectAsStateWithLifecycle()
  LaunchedEffect(open0) {
    val o = open0 ?: return@LaunchedEffect
    openChat.value = null
    if (main.activeId != o.serverId) servers.firstOrNull { it.id == o.serverId }?.let { main.connect(it) }
    val current = route
    if (o.taskId != null) {
      // A kanban alert opens its card (D-022); the card page retries until the switched link is online.
      if ((current as? Route.Task)?.id != o.taskId) route = Route.Task(o.taskId)
    } else if (o.profile != null) {
      // Telegram style: an alert opens its bot's conversation, where the run or reply is the latest part.
      // Same bot on another server is another conversation: its route (and view models) are recreated.
      val open = current as? Route.Thread
      if (open?.serverId != o.serverId || open.profile != o.profile) route = Route.Thread(o.serverId, o.profile, botNames.label(o.serverId, o.profile))
    } else if (o.sessionId != null) {
      val openId = (current as? Route.Chat)?.let { it.storedId ?: nav.storedIds[it.nonce] }
      if (openId != o.sessionId) route = Route.Chat(o.sessionId, null, o.title)
    }
  }
  // A tapped alert with no conversation of its own (ntfy, a cron run without its session).
  val openCenter = LocalContext.current.container.openCenter
  val center0 by openCenter.collectAsStateWithLifecycle()
  LaunchedEffect(center0) {
    if (!center0) return@LaunchedEffect
    openCenter.value = false
    if (route !is Route.Connect) route = Route.Center
  }

  if (servers.isEmpty() && route !is Route.Connect) {
    ConnectScreen(existing = null, hasSavedPassword = false, link = link, onSubmit = main::saveAndConnect, onBack = null, prefill = null)
    return
  }

  // Shared from another app: the user picks the bot, and its conversation opens with the content in the message box.
  val incomingShare = LocalContext.current.container.incomingShare
  val share0 by incomingShare.collectAsStateWithLifecycle()
  share0?.takeIf { route !is Route.Connect }?.let { shared ->
    val overview by dash.overview.collectAsStateWithLifecycle()
    val avatars by dash.avatars.collectAsStateWithLifecycle()
    androidx.compose.runtime.CompositionLocalProvider(com.jeiel85.caduceus.ui.home.LocalBotAvatars provides avatars) {
      com.jeiel85.caduceus.ui.chat.ShareTargetDialog(
        shared, if (link is LinkState.Online) overview.profiles else emptyList(),
        onPick = { p ->
          incomingShare.value = null
          main.activeId?.let { route = Route.Thread(it, p.name, p.label, share = shared) }
        },
        onDismiss = { incomingShare.value = null },
      )
    }
  }

  AnimatedContent(route, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "route") { r ->
    when (r) {
      is Route.Connect -> {
        val existing = r.editId?.let { id -> servers.firstOrNull { it.id == id } }
        var submitted by remember { mutableStateOf(false) }
        BackHandler { route = Route.Main }
        // The state at the moment of sending: editing a server the app is online to starts from Online,
        // which is not yet this attempt's answer (connecting begins a moment later, off the main thread).
        var sentFrom by remember { mutableStateOf<LinkState?>(null) }
        LaunchedEffect(link, submitted) { if (submitted && link is LinkState.Online && link !== sentFrom) route = Route.Main }
        ConnectScreen(
          existing = existing, hasSavedPassword = existing?.let { main.hasSavedPassword(it.id) } ?: false,
          savedHeaderNames = existing?.let { main.savedHeaderNames(it.id) } ?: emptyList(),
          link = if (submitted) link else LinkState.Idle,
          onSubmit = { sentFrom = link; submitted = true; main.saveAndConnect(it) }, onBack = { route = Route.Main }, prefill = r.prefill,
        )
      }
      is Route.Chat -> {
        BackHandler { route = Route.Main; dash.refreshSessions() }
        val c = LocalContext.current.container
        // Scoped to this chat: leaving it clears the view model (closing the live session), but an
        // activity recreation does not, because the store lives in NavViewModel.
        val owner = remember(r.nonce) { nav.storeOwner(r.nonce) }
        val activity = androidx.activity.compose.LocalActivity.current
        androidx.compose.runtime.DisposableEffect(r.nonce) {
          // Locking takes the screen away, not the chat: its live session is kept like across a rotation.
          onDispose { if (activity?.isChangingConfigurations != true && !c.appLock.locked.value) nav.release(r.nonce) }
        }
        val vm: ChatViewModel = viewModel(
          viewModelStoreOwner = owner,
          key = "chat-${r.storedId}-${r.nonce}",
          factory = viewModelFactory { initializer { ChatViewModel(c.connection, r.storedId, r.profile, r.title, c.notifier, c.foreground, c.inputActions) } },
        )
        val st by vm.state.collectAsStateWithLifecycle()
        LaunchedEffect(st.storedId) { st.storedId?.let { nav.storedIds[r.nonce] = it } }
        ChatScreen(
          st, onBack = { route = Route.Main; dash.refreshSessions() }, onSend = { t, i, r, f -> vm.send(t, i, photoOnly, r, f) }, onStop = vm::stop, onApproval = vm::answerApproval,
          onCancelQueued = vm::cancelQueued, onPrefillTaken = vm::prefillTaken,
          onClarify = vm::answerClarify, onSkipClarify = vm::skipClarify, onRetry = vm::retryNow, onTranscribe = vm::transcribe,
          models = remember(vm) { modelControls(vm) },
        )
      }
      is Route.Thread -> {
        val leave: () -> Unit = { dash.markBotSeen(r.profile); route = Route.Main; dash.refreshSessions() }
        BackHandler { leave() }
        val c = LocalContext.current.container
        val owner = remember(r.nonce) { nav.storeOwner(r.nonce) }
        val activity = androidx.activity.compose.LocalActivity.current
        androidx.compose.runtime.DisposableEffect(r.nonce) {
          dash.markBotSeen(r.profile)
          onDispose { if (activity?.isChangingConfigurations != true && !c.appLock.locked.value) nav.release(r.nonce) }
        }
        val logDir = com.jeiel85.caduceus.watch.WatchPrefs.alertLogDir(LocalContext.current)
        val thread: com.jeiel85.caduceus.ui.chat.ThreadViewModel = viewModel(
          viewModelStoreOwner = owner, key = "thread-${r.nonce}",
          factory = viewModelFactory { initializer { com.jeiel85.caduceus.ui.chat.ThreadViewModel(c.connection, r.serverId, r.profile, c.alertHistory.entries, alertLogDir = logDir, fresh = r.fresh, foreground = c.foreground) } },
        )
        val ts by thread.state.collectAsStateWithLifecycle()
        if (!ts.resolved) {
          Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
        } else {
          // A fresh start (targetId null) leaves the latest session among the older parts and opens a new one below.
          val target = ts.targetId
          val vm: ChatViewModel = viewModel(
            viewModelStoreOwner = owner, key = "thread-chat-${r.nonce}",
            factory = viewModelFactory {
              initializer { ChatViewModel(c.connection, target, r.profile, r.label, c.notifier, c.foreground, c.inputActions, hidePrompt = target != null && ts.targetIsCron) }
            },
          )
          val st by vm.state.collectAsStateWithLifecycle()
          LaunchedEffect(st.storedId) { st.storedId?.let { nav.storedIds[r.nonce] = it }; thread.live(st.storedId) }
          LaunchedEffect(ts.arrivals, ts.afterLive) { vm.showArrivals(ts.arrivals, ts.afterLive) }
          ChatScreen(
            st, onBack = leave, onSend = { t, i, r, f -> vm.send(t, i, photoOnly, r, f) }, onStop = vm::stop, onApproval = vm::answerApproval,
            onCancelQueued = vm::cancelQueued, onPrefillTaken = vm::prefillTaken,
            onClarify = vm::answerClarify, onSkipClarify = vm::skipClarify, onRetry = vm::retryNow, onTranscribe = vm::transcribe,
            titleOverride = r.label, share = r.share, models = remember(vm) { modelControls(vm) },
            history = ts.blocks, hasOlder = ts.hasOlder, loadingOlder = ts.loadingOlder, onLoadOlder = thread::loadOlder,
            onNewConversation = { route = Route.Thread(r.serverId, r.profile, r.label, fresh = true) },
            avatar = rememberAvatarEdit(dash, r.profile),
          )
        }
      }
      is Route.Admin -> {
        BackHandler { route = Route.Main }
        AdminRoute(r.page, main, dash, admin, onBack = { route = Route.Main }, go = { route = it })
      }
      Route.Center -> {
        BackHandler { route = Route.Main }
        val c = LocalContext.current.container
        com.jeiel85.caduceus.ui.notify.NotificationCenterScreen(
          onBack = { route = Route.Main },
          canOpen = { o -> servers.any { it.id == o.serverId } },
          onOpen = { c.openChat.value = it },
        )
      }
      is Route.Task -> {
        val back: () -> Unit = {
          if (r.back.isEmpty()) { kanban.close(); route = Route.Main } else route = Route.Task(r.back.last(), r.back.dropLast(1))
        }
        BackHandler { back() }
        androidx.compose.runtime.DisposableEffect(r.id) {
          kanban.open(r.id); kanban.watch()
          onDispose { kanban.unwatch() }
        }
        val st by kanban.detail.collectAsStateWithLifecycle()
        val toast by kanban.toast.collectAsStateWithLifecycle()
        val overview by dash.overview.collectAsStateWithLifecycle()
        val avatars by dash.avatars.collectAsStateWithLifecycle()
        val s = st ?: com.jeiel85.caduceus.ui.kanban.TaskDetailState(r.id)
        val answered = stringResource(R.string.tasks_answered); val started = stringResource(R.string.tasks_started)
        val held = stringResource(R.string.tasks_held); val completed = stringResource(R.string.tasks_completed)
        val assigned = stringResource(R.string.tasks_assigned); val archived = stringResource(R.string.tasks_archived)
        val deleted = stringResource(R.string.tasks_deleted)
        androidx.compose.runtime.CompositionLocalProvider(com.jeiel85.caduceus.ui.home.LocalBotAvatars provides avatars) {
          com.jeiel85.caduceus.ui.kanban.TaskDetailScreen(
            s, overview.profiles, kanban.workflow, toast, onToastShown = kanban::consumeToast, onBack = back,
            actions = com.jeiel85.caduceus.ui.kanban.TaskActions(
              onComment = { text, done -> kanban.comment(r.id, text, done) },
              onAnswer = { text, done -> kanban.answer(r.id, text, answered, done) },
              onStart = { kanban.start(r.id, started) },
              onHold = { kanban.hold(r.id, held) },
              onComplete = { note -> s.detail?.task?.let { kanban.complete(it, note, completed) } },
              onAssign = { p -> s.detail?.task?.let { kanban.assign(it, p, assigned) } },
              onArchive = { kanban.archive(r.id, archived, back) },
              onDelete = { kanban.delete(r.id, deleted, back) },
              onOpenTask = { id -> if (id != r.id) route = Route.Task(id, (r.back + r.id).takeLast(20)) },
            ),
          )
        }
      }
      Route.Main -> MainScaffold(main, dash, admin, kanban, link, tab, onTab = { tab = it }, go = { route = it })
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(
  main: MainViewModel, dash: DashboardViewModel, admin: AdminViewModel, kanban: com.jeiel85.caduceus.ui.kanban.KanbanViewModel,
  link: LinkState, tab: Tab, onTab: (Tab) -> Unit, go: (Route) -> Unit,
) {
  val kanbanState by kanban.state.collectAsStateWithLifecycle()
  val tasksWaiting by kanban.needsYou.collectAsStateWithLifecycle()
  val kanbanToast by kanban.toast.collectAsStateWithLifecycle()
  var taskGroup by rememberSaveable { mutableStateOf(com.jeiel85.caduceus.ui.kanban.TaskGroup.NEEDS_YOU) }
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
  val renamed = stringResource(R.string.chats_renamed)
  val deleted = stringResource(R.string.chats_deleted)
  val pinnedDone = stringResource(R.string.chats_pin_done); val unpinnedDone = stringResource(R.string.chats_unpin_done)
  val archivedDone = stringResource(R.string.chats_archive_done); val unarchivedDone = stringResource(R.string.chats_unarchive_done)
  val snack = remember { SnackbarHostState() }
  // Consumed after it was shown: consuming first changes this effect's key, which cancels the snackbar at once.
  LaunchedEffect(toast) { toast?.let { snack.showSnackbar(it); dash.consumeToast() } }
  LaunchedEffect(kanbanToast) { kanbanToast?.let { snack.showSnackbar(it); kanban.consumeToast() } }
  val active = servers.firstOrNull { it.id == main.activeId }
  // Cron results are notified from the background (on by default), so ask for the permission once here.
  val askNotifications = com.jeiel85.caduceus.ui.notify.rememberNotificationAsk()
  val context = LocalContext.current
  LaunchedEffect(Unit) { if (com.jeiel85.caduceus.watch.WatchPrefs.cronAlerts(context)) askNotifications() }

  // One-hand navigation (docs/DESIGN.md §3.8): the tabs are pages that follow the finger. [tab] (saved
  // across routes and recreation) is the settled page; the chrome shows [shown] while a page moves.
  val pager = rememberPagerState(initialPage = tab.ordinal) { Tab.entries.size }
  val scope = rememberCoroutineScope()
  val haptics = com.jeiel85.caduceus.ui.components.rememberHaptics()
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
  // Icon centers in window coordinates, for the indicator pill that slides with the pages.
  val iconCenters = remember { mutableStateListOf(*Array(Tab.entries.size) { Offset.Unspecified }) }
  var barOrigin by remember { mutableStateOf(Offset.Zero) }

  Scaffold(
    topBar = {
      CenterAlignedTopAppBar(
        title = { Text(stringResource(shown.label), style = MaterialTheme.typography.titleLarge) },
        actions = {
          // The Tasks tab's list/board switch sits here so its chips get the whole width (docs/DESIGN.md §3.9).
          if (shown == Tab.TASKS && link is LinkState.Online && !kanbanState.board?.tasks.isNullOrEmpty()) {
            com.jeiel85.caduceus.ui.kanban.BoardViewButton(boardView) { boardView = it }
          }
          com.jeiel85.caduceus.ui.notify.NotificationCenterButton { go(Route.Center) }
        },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
      )
    },
    bottomBar = {
      // The bar draws its own indicator pill (Material's per-item pill can only jump between items),
      // so the bar's background sits on this Box and the pill between the two.
      val pill = MaterialTheme.colorScheme.secondaryContainer
      Box(
        Modifier
          .background(MaterialTheme.colorScheme.surfaceContainerLow)
          .onGloballyPositioned { barOrigin = it.positionInWindow() }
          .drawBehind {
            val c = indicatorCenter(iconCenters, pager.currentPage + pager.currentPageOffsetFraction) ?: return@drawBehind
            val size = Size(64.dp.toPx(), 32.dp.toPx())
            drawRoundRect(pill, topLeft = c - barOrigin - Offset(size.width / 2, size.height / 2), size = size, cornerRadius = CornerRadius(size.height / 2))
          },
      ) {
        NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
          Tab.entries.forEach { t ->
            NavigationBarItem(
              selected = shown == t, onClick = { select(t) }, label = { Text(stringResource(t.label)) },
              colors = NavigationBarItemDefaults.colors(indicatorColor = Color.Transparent),
              icon = {
                val vector = when (t) {
                  Tab.HOME -> Icons.Filled.Home; Tab.CHATS -> Icons.AutoMirrored.Filled.Chat; Tab.TASKS -> Icons.Filled.ViewKanban
                  Tab.CRON -> Icons.Filled.Schedule; Tab.MANAGE -> Icons.Filled.Tune
                }
                val badge = when (t) { Tab.MANAGE -> pendingPairings; Tab.TASKS -> tasksWaiting; else -> 0 }
                Box(Modifier.onGloballyPositioned { iconCenters[t.ordinal] = it.boundsInWindow().center }) {
                  if (badge > 0) BadgedBox(badge = { Badge { Text(if (badge > 99) "99+" else "$badge") } }) { Icon(vector, null) }
                  else Icon(vector, null)
                }
              },
            )
          }
        }
      }
    },
    floatingActionButton = {
      // In the bot list a new conversation starts inside a bot (its top-bar +); the session list keeps the button.
      if (shown == Tab.CHATS && link is LinkState.Online && !byBot) {
        ExtendedFloatingActionButton(onClick = { go(Route.Chat(null, null)) }, icon = { Icon(Icons.Filled.Edit, null) }, text = { Text(stringResource(R.string.chat_new)) })
      }
      if (shown == Tab.TASKS && link is LinkState.Online && !kanbanState.unavailable && kanbanState.board != null) {
        ExtendedFloatingActionButton(onClick = { creating = true }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text(stringResource(R.string.tasks_new)) })
      }
    },
    snackbarHost = { SnackbarHost(snack) },
  ) { pad ->
    if (creating) androidx.compose.runtime.CompositionLocalProvider(com.jeiel85.caduceus.ui.home.LocalBotAvatars provides avatars) {
      val added = stringResource(R.string.tasks_created)
      com.jeiel85.caduceus.ui.kanban.CreateTaskSheet(overview.profiles, initialBot = null, onDismiss = { creating = false }) { title, body, bot, start ->
        creating = false
        // Show where the new card lands: the user's own and held cards wait, a started one is queued.
        taskGroup = if (bot == null) com.jeiel85.caduceus.ui.kanban.TaskGroup.NEEDS_YOU else com.jeiel85.caduceus.ui.kanban.TaskGroup.WAITING
        kanban.create(title, body, bot, start, added) {}
      }
    }
    Column(Modifier.padding(pad).fillMaxSize()) {
    // GitHub build: "a new version is out" (Play build: nothing).
    com.jeiel85.caduceus.update.UpdateBanner()
    MainTabPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
    val pageTab = Tab.entries[page]
    Box(Modifier.fillMaxSize()) {
      if (pageTab != Tab.MANAGE && link !is LinkState.Online) {
        LinkBanner(link, onRetry = main::reconnect, onEdit = { go(Route.Connect(main.activeId)) })
        return@Box
      }
      when (pageTab) {
        Tab.HOME -> androidx.compose.runtime.CompositionLocalProvider(com.jeiel85.caduceus.ui.home.LocalBotAvatars provides avatars) {
          HomeScreen(
            serverName = active?.name ?: "", version = (link as? LinkState.Online)?.version, overview = overview,
            onRefresh = { dash.refreshOverview(); admin.loadPairing() }, onNewChat = { p -> main.activeId?.let { go(Route.Thread(it, p.name, p.label, fresh = true)) } }, onOpenCron = { select(Tab.CRON) },
            pendingPairings = pendingPairings, onOpenPairing = { go(Route.Admin(AdminPage.MESSAGING)) },
            tasksWaiting = tasksWaiting, onOpenTasks = { taskGroup = com.jeiel85.caduceus.ui.kanban.TaskGroup.NEEDS_YOU; select(Tab.TASKS) },
          )
        }
        Tab.CHATS -> androidx.compose.runtime.CompositionLocalProvider(com.jeiel85.caduceus.ui.home.LocalBotAvatars provides avatars) {
          SessionsScreen(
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
        }
        Tab.TASKS -> androidx.compose.runtime.CompositionLocalProvider(com.jeiel85.caduceus.ui.home.LocalBotAvatars provides avatars) {
          // Live updates only while the tab is the settled page.
          val visible = pager.settledPage == Tab.TASKS.ordinal
          androidx.compose.runtime.DisposableEffect(visible) {
            if (visible) kanban.watch()
            onDispose { if (visible) kanban.unwatch() }
          }
          com.jeiel85.caduceus.ui.kanban.KanbanScreen(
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
        Tab.MANAGE -> ManageScreen(pendingPairings) { go(Route.Admin(it)) }
      }
    }
    }
    }
  }
}

/** A connect failure in the user's language; unknown causes show the raw message. */
@Composable
fun failureText(f: LinkState.Failed): String = when (f.code) {
  "auth_bad_credentials" -> stringResource(R.string.auth_bad_credentials)
  "auth_rate_limited" -> stringResource(R.string.auth_rate_limited)
  "auth_expired" -> stringResource(R.string.auth_expired)
  "auth_unsupported" -> stringResource(R.string.auth_unsupported)
  "auth_bad_token" -> stringResource(R.string.auth_bad_token)
  "auth_use_token" -> stringResource(R.string.auth_use_token)
  "auth_key_lost" -> stringResource(R.string.auth_key_lost)
  "proxy_auth" -> stringResource(R.string.err_proxy_auth, f.detail.orEmpty())
  "not_hermes" -> stringResource(R.string.err_not_hermes, f.detail.orEmpty())
  "old_version" -> stringResource(R.string.err_old_version, f.detail.orEmpty())
  "host_key" -> stringResource(R.string.err_host_key)
  "unreachable" -> stringResource(R.string.err_unreachable)
  else -> f.message
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdminRoute(page: AdminPage, main: MainViewModel, dash: DashboardViewModel, admin: AdminViewModel, onBack: () -> Unit, go: (Route) -> Unit) {
  val snack = remember { SnackbarHostState() }
  val toast by admin.toast.collectAsStateWithLifecycle()
  val offline = stringResource(R.string.error_offline)
  LaunchedEffect(toast) { toast?.let { snack.showSnackbar(if (it == AdminViewModel.OFFLINE) offline else it); admin.consumeToast() } }
  Box(Modifier.fillMaxSize()) {
    when (page) {
      AdminPage.USAGE -> {
        val s by admin.usage.collectAsStateWithLifecycle(); val days by admin.usageDays.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { if (s.data == null) admin.loadUsage() }
        AdminFrame(stringResource(R.string.manage_usage), s.loading, s.error, onBack, { admin.loadUsage() }) { UsageContent(s.data, days, admin::loadUsage) }
      }
      AdminPage.SYSTEM -> {
        val s by admin.system.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { admin.loadSystem() }
        val done = stringResource(R.string.sys_restart_done)
        AdminFrame(stringResource(R.string.manage_system), s.loading, s.error, onBack, { admin.loadSystem() }) { SystemContent(s.data) { admin.restartGateway(done) } }
      }
      AdminPage.MESSAGING -> {
        val p by admin.platforms.collectAsStateWithLifecycle(); val pr by admin.pairing.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { admin.loadPlatforms() }
        val approved = stringResource(R.string.msg_approved_done, "%s"); val revoked = stringResource(R.string.msg_revoked)
        AdminFrame(stringResource(R.string.manage_messaging), p.loading || pr.loading, p.error ?: pr.error, onBack, { admin.loadPlatforms() }) {
          MessagingContent(p.data, pr.data, onApprove = { admin.approve(it, approved.format(it.userName.ifEmpty { it.userId })) }, onRevoke = { admin.revoke(it, revoked) })
        }
      }
      AdminPage.SKILLS -> {
        val s by admin.skills.collectAsStateWithLifecycle(); val profile by admin.skillsProfile.collectAsStateWithLifecycle()
        val overview by dash.overview.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { admin.loadSkills() }
        AdminFrame(stringResource(R.string.manage_skills), s.loading, s.error, onBack, { admin.loadSkills() }) {
          SkillsContent(s.data, overview.profiles, profile, onProfile = { admin.loadSkills(it) }, onToggle = admin::setSkill)
        }
      }
      AdminPage.MCP -> {
        val s by admin.mcp.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { admin.loadMcp() }
        val saved = stringResource(R.string.mcp_saved)
        AdminFrame(stringResource(R.string.manage_mcp), s.loading, s.error, onBack, { admin.loadMcp() }) { McpContent(s.data) { m, on -> admin.setMcp(m, on, saved) } }
      }
      AdminPage.LOGS -> {
        val s by admin.logs.collectAsStateWithLifecycle(); val file by admin.logFile.collectAsStateWithLifecycle(); val level by admin.logLevel.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { admin.loadLogs() }
        AdminFrame(stringResource(R.string.manage_logs), s.loading, s.error, onBack, { admin.loadLogs() }) {
          LogsContent(s.data, file, level, onFile = { admin.loadLogs(file = it) }, onLevel = { admin.loadLogs(level = it) })
        }
      }
      AdminPage.SETTINGS -> {
        val servers by main.servers.collectAsStateWithLifecycle(); val theme by main.theme.collectAsStateWithLifecycle()
        val check by main.check.collectAsStateWithLifecycle()
        val activity = androidx.activity.compose.LocalActivity.current!!
        AdminFrame(stringResource(R.string.manage_settings), false, null, onBack, null) {
          SettingsScreen(
            servers, main.activeId, theme, onTheme = main::setTheme,
            language = AppLocale.get(activity), onLanguage = { AppLocale.set(activity, it); activity.recreate() },
            onSelect = { main.connect(it) }, onEdit = { go(Route.Connect(it.id)) }, onDelete = { main.remove(it.id) },
            onAdd = { go(Route.Connect(null)) },
            check = check, onCheck = main::checkConnection, onCheckDismiss = main::dismissCheck,
          )
        }
      }
    }
    SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
  }
}

@Composable
private fun LinkBanner(link: LinkState, onRetry: () -> Unit, onEdit: () -> Unit) {
  Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
    BrandMark(size = 88.dp)
    when (link) {
      is LinkState.Connecting -> Text(stringResource(R.string.connecting), style = MaterialTheme.typography.titleMedium)
      is LinkState.Failed -> {
        Text(stringResource(R.string.offline), style = MaterialTheme.typography.titleMedium)
        Text(failureText(link), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        if (link.needsSignIn) Button(onClick = onEdit) { Text(stringResource(R.string.action_sign_in)) }
        else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          Button(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
          androidx.compose.material3.OutlinedButton(onClick = onEdit) { Text(stringResource(R.string.connect_edit_title)) }
        }
      }
      else -> Button(onClick = onRetry) { Text(stringResource(R.string.action_connect)) }
    }
  }
}

private fun modelControls(vm: ChatViewModel) = com.jeiel85.caduceus.ui.chat.ModelControls(
  onOpen = vm::loadModelChoices, onModel = { p, m -> vm.setModel(p, m) }, onEffort = vm::setEffort,
  onConfirm = { c -> vm.setModel(c.provider, c.model, confirmed = true) }, onDismissConfirm = vm::dismissModelConfirm,
)

/** Why Hermes refused a profile picture (`profiles.set_asset` error codes), in the app's words; null for anything else. */
internal fun avatarRefusal(code: Int?): Int? = when (code) {
  4069 -> R.string.avatar_too_big
  4070 -> R.string.avatar_bad_format
  else -> null
}

/** Change or remove [profile]'s picture from its conversation; the outcome is a short toast. */
@Composable
private fun rememberAvatarEdit(dash: DashboardViewModel, profile: String): com.jeiel85.caduceus.ui.chat.AvatarEdit {
  val avatars by dash.avatars.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  fun toast(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
  fun apply(jpeg: ByteArray?, done: Int) = scope.launch {
    dash.setAvatar(profile, jpeg)
      .onSuccess { toast(context.getString(done)) }
      .onFailure { e ->
        val known = avatarRefusal((e as? com.jeiel85.caduceus.data.net.RpcException)?.code)
        toast(if (known != null) context.getString(known) else context.getString(R.string.avatar_failed, e.message ?: e.javaClass.simpleName))
      }
  }
  return com.jeiel85.caduceus.ui.chat.AvatarEdit(
    hasPicture = profile in avatars,
    onPick = { uri ->
      scope.launch {
        val jpeg = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
          com.jeiel85.caduceus.ui.chat.ImagePrep.avatar(context.contentResolver, uri)
        }
        if (jpeg == null) toast(context.getString(R.string.avatar_unreadable)) else apply(jpeg, R.string.avatar_saved)
      }
    },
    onRemove = { apply(null, R.string.avatar_removed) },
  )
}

package com.jeiel85.caduceus.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Edit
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
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.ui.chat.ChatScreen
import com.jeiel85.caduceus.ui.chat.ChatViewModel
import com.jeiel85.caduceus.ui.components.BrandMark
import com.jeiel85.caduceus.ui.connect.ConnectScreen
import com.jeiel85.caduceus.ui.home.CronScreen
import com.jeiel85.caduceus.ui.home.HomeScreen
import com.jeiel85.caduceus.ui.home.SessionsScreen
import com.jeiel85.caduceus.ui.settings.SettingsScreen

private enum class Tab(val label: Int) { HOME(R.string.nav_home), CHATS(R.string.nav_chats), CRON(R.string.nav_cron), SETTINGS(R.string.nav_settings) }

private sealed interface Route {
  data object Main : Route
  data class Chat(val storedId: String?, val profile: String?, val title: String = "", val nonce: Long = System.nanoTime()) : Route
  data class Connect(val editId: String?) : Route
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(main: MainViewModel = viewModel(), dash: DashboardViewModel = viewModel()) {
  val servers by main.servers.collectAsStateWithLifecycle()
  val link by main.link.collectAsStateWithLifecycle()
  var route by remember { mutableStateOf<Route>(Route.Main) }
  var tab by rememberSaveable { mutableStateOf(Tab.HOME) }

  if (servers.isEmpty() && route !is Route.Connect) {
    ConnectScreen(existing = null, hasSavedPassword = false, link = link, onSubmit = main::saveAndConnect, onBack = null)
    return
  }

  AnimatedContent(route, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "route") { r ->
    when (r) {
      is Route.Connect -> {
        val existing = r.editId?.let { id -> servers.firstOrNull { it.id == id } }
        var submitted by remember { mutableStateOf(false) }
        BackHandler { route = Route.Main }
        LaunchedEffect(link, submitted) { if (submitted && link is LinkState.Online) route = Route.Main }
        ConnectScreen(
          existing = existing, hasSavedPassword = existing?.let { main.hasSavedPassword(it.id) } ?: false,
          link = if (submitted) link else LinkState.Idle,
          onSubmit = { submitted = true; main.saveAndConnect(it) }, onBack = { route = Route.Main },
        )
      }
      is Route.Chat -> {
        BackHandler { route = Route.Main; dash.refreshSessions() }
        val connection = LocalContext.current.container.connection
        val vm: ChatViewModel = viewModel(key = "chat-${r.storedId}-${r.nonce}", factory = viewModelFactory { initializer { ChatViewModel(connection, r.storedId, r.profile, r.title) } })
        val st by vm.state.collectAsStateWithLifecycle()
        ChatScreen(st, onBack = { route = Route.Main; dash.refreshSessions() }, onSend = vm::send, onStop = vm::stop, onApproval = vm::answerApproval)
      }
      Route.Main -> MainScaffold(main, dash, link, tab, onTab = { tab = it }, go = { route = it })
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(main: MainViewModel, dash: DashboardViewModel, link: LinkState, tab: Tab, onTab: (Tab) -> Unit, go: (Route) -> Unit) {
  val servers by main.servers.collectAsStateWithLifecycle()
  val theme by main.theme.collectAsStateWithLifecycle()
  val overview by dash.overview.collectAsStateWithLifecycle()
  val sessions by dash.sessions.collectAsStateWithLifecycle()
  val toast by dash.toast.collectAsStateWithLifecycle()
  val snack = remember { SnackbarHostState() }
  LaunchedEffect(toast) { toast?.let { snack.showSnackbar(it); dash.consumeToast() } }
  val active = servers.firstOrNull { it.id == main.activeId }

  Scaffold(
    topBar = {
      CenterAlignedTopAppBar(
        title = { Text(stringResource(tab.label), style = MaterialTheme.typography.titleLarge) },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
      )
    },
    bottomBar = {
      NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Tab.entries.forEach { t ->
          NavigationBarItem(
            selected = tab == t, onClick = { onTab(t) }, label = { Text(stringResource(t.label)) },
            icon = { Icon(when (t) { Tab.HOME -> Icons.Filled.Home; Tab.CHATS -> Icons.AutoMirrored.Filled.Chat; Tab.CRON -> Icons.Filled.Schedule; Tab.SETTINGS -> Icons.Filled.Settings }, null) },
          )
        }
      }
    },
    floatingActionButton = {
      if (tab == Tab.CHATS && link is LinkState.Online) {
        ExtendedFloatingActionButton(onClick = { go(Route.Chat(null, sessions.profile)) }, icon = { Icon(Icons.Filled.Edit, null) }, text = { Text(stringResource(R.string.chat_new)) })
      }
    },
    snackbarHost = { SnackbarHost(snack) },
  ) { pad ->
    Box(Modifier.padding(pad).fillMaxSize()) {
      if (tab != Tab.SETTINGS && link !is LinkState.Online) {
        LinkBanner(link, onRetry = main::reconnect, onEdit = { go(Route.Connect(main.activeId)) })
        return@Box
      }
      when (tab) {
        Tab.HOME -> HomeScreen(
          serverName = active?.name ?: "", version = (link as? LinkState.Online)?.version, overview = overview,
          onRefresh = { dash.refreshOverview() }, onNewChat = { go(Route.Chat(null, it.name)) }, onOpenCron = { onTab(Tab.CRON) },
        )
        Tab.CHATS -> SessionsScreen(
          sessions, overview.profiles, onQuery = dash::setQuery, onProfile = dash::setProfileFilter,
          onRefresh = { dash.refreshSessions() }, onOpen = { go(Route.Chat(it.id, sessions.profile, it.title)) },
        )
        Tab.CRON -> {
          val started = stringResource(R.string.cron_triggered, "%s")
          CronScreen(overview.cron, overview.loading, onRefresh = { dash.refreshOverview() }) { job, action ->
            dash.cronAction(job, action, if (action == "trigger") started.format(job.name) else null)
          }
        }
        Tab.SETTINGS -> SettingsScreen(
          servers, main.activeId, theme, onTheme = main::setTheme,
          onSelect = { main.connect(it) }, onEdit = { go(Route.Connect(it.id)) }, onDelete = { main.remove(it.id) },
          onAdd = { go(Route.Connect(null)) },
        )
      }
    }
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
        Text(link.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        if (link.needsSignIn) Button(onClick = onEdit) { Text(stringResource(R.string.action_sign_in)) }
        else Button(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
      }
      else -> Button(onClick = onRetry) { Text(stringResource(R.string.action_connect)) }
    }
  }
}

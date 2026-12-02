package com.jeiel85.caduceus.ui.home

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.jeiel85.caduceus.data.model.CronRun
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.jeiel85.caduceus.ui.components.SkeletonList
import com.jeiel85.caduceus.ui.components.breathingAlpha
import com.jeiel85.caduceus.ui.components.pressScale
import com.jeiel85.caduceus.ui.components.rememberHaptics
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.SessionSummary
import com.jeiel85.caduceus.ui.Overview
import com.jeiel85.caduceus.ui.chat.BotRow
import com.jeiel85.caduceus.ui.SessionsState
import com.jeiel85.caduceus.ui.components.BrandMark
import com.jeiel85.caduceus.ui.components.GlassCard
import com.jeiel85.caduceus.ui.components.Health
import com.jeiel85.caduceus.ui.components.Pill
import com.jeiel85.caduceus.ui.components.SectionTitle
import com.jeiel85.caduceus.ui.components.relativeTime
import com.jeiel85.caduceus.ui.components.sourceLabel
import com.jeiel85.caduceus.ui.components.statusLabel
import com.jeiel85.caduceus.ui.theme.Brand

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
  serverName: String,
  version: String?,
  overview: Overview,
  onRefresh: () -> Unit,
  onNewChat: (Profile) -> Unit,
  onOpenCron: () -> Unit,
  pendingPairings: Int = 0,
  onOpenPairing: () -> Unit = {},
  tasksWaiting: Int = 0,
  onOpenTasks: () -> Unit = {},
) {
  PullToRefreshBox(isRefreshing = overview.loading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxSize()) {
      item {
        val glow = breathingAlpha()
        Box(
          Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brand.heroGradient)
            .background(Brush.radialGradient(listOf(Brand.Gold.copy(alpha = glow * 0.35f), Color.Transparent), radius = 520f))
            .padding(20.dp),
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              BrandMark(size = 44.dp)
              Spacer(Modifier.size(12.dp))
              Column(Modifier.weight(1f)) {
                Text(serverName, style = MaterialTheme.typography.titleLarge, color = Brand.GoldSoft)
                Text(version?.let { stringResource(R.string.hermes_version, it) } ?: stringResource(R.string.connecting), style = MaterialTheme.typography.bodySmall, color = Brand.Sky)
              }
            }
            overview.status?.let { st ->
              Pill(
                if (st.gatewayRunning) stringResource(R.string.home_gateway_running) else stringResource(R.string.home_gateway_stopped, statusLabel(st.gatewayState)),
                if (st.gatewayRunning) Health.OK else Health.BAD,
              )
            }
          }
        }
      }
      overview.error?.let { item { Text(stringResource(R.string.error_load, it), color = MaterialTheme.colorScheme.error) } }
      if (pendingPairings > 0) item {
        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(20.dp),
          modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = onOpenPairing)) {
          Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.PersonAdd, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Spacer(Modifier.size(10.dp))
            Text(stringResource(R.string.home_pairing_waiting, pendingPairings), color = MaterialTheme.colorScheme.onTertiaryContainer,
              style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
          }
        }
      }
      if (tasksWaiting > 0) item { com.jeiel85.caduceus.ui.kanban.TasksWaitingCard(tasksWaiting, onOpenTasks) }
      overview.status?.platforms?.takeIf { it.isNotEmpty() }?.let { platforms ->
        item {
          SectionTitle(stringResource(R.string.home_platforms))
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            platforms.forEach { p ->
              Pill(p.name, when { p.needsAttention -> Health.WARN; p.state == "connected" -> Health.OK; else -> Health.IDLE })
            }
          }
        }
      }
      if (overview.cron.isNotEmpty()) {
        item {
          val active = overview.cron.count { it.enabled && !it.paused }
          val paused = overview.cron.count { it.paused || !it.enabled }
          val failing = overview.cron.count { it.lastStatus == "error" || it.lastStatus == "failed" || !it.lastError.isNullOrEmpty() }
          val src = remember { MutableInteractionSource() }
          GlassCard(Modifier.pressScale(src).clip(RoundedCornerShape(24.dp)).clickable(src, LocalIndication.current, onClick = onOpenCron)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Filled.Schedule, null, tint = MaterialTheme.colorScheme.secondary)
              Spacer(Modifier.size(10.dp))
              Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.home_cron_summary), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.home_cron_counts, active, paused, failing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
              if (failing > 0) Pill("$failing", Health.BAD)
            }
          }
        }
      }
      if (overview.profiles.isNotEmpty()) item { SectionTitle(stringResource(R.string.home_profiles)) }
      items(overview.profiles, key = { "p-" + it.name }) { p -> Box(Modifier.animateItem()) { ProfileCard(p, onNewChat) } }
      if (overview.loading && overview.status == null) item { SkeletonList(rows = 3, height = 110.dp) }
    }
  }
}

@Composable
private fun ProfileCard(p: Profile, onNewChat: (Profile) -> Unit) {
  val haptics = rememberHaptics()
  val src = remember { MutableInteractionSource() }
  GlassCard(Modifier.pressScale(src, 0.98f)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      val picture = LocalBotAvatars.current[p.name]
      if (picture != null) {
        androidx.compose.foundation.Image(picture, p.label, Modifier.size(42.dp).clip(CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
      } else {
        Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
          Icon(if (p.isDefault) Icons.Filled.Bolt else Icons.Filled.SmartToy, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
      }
      Spacer(Modifier.size(12.dp))
      Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(p.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
          // The id beside the bot's name, except "default", which the badge already says.
          if (p.label != p.name && !p.isDefault) { Spacer(Modifier.size(6.dp)); Text(p.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline) }
          if (p.isDefault) { Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.home_default), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
        }
        Text("${p.model} · ${stringResource(R.string.home_skills, p.skillCount)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.description.isNotEmpty()) Text(p.description, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
      }
    }
    FilledTonalButton(onClick = { haptics.confirm(); onNewChat(p) }, modifier = Modifier.fillMaxWidth(), interactionSource = src) {
      Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.home_new_chat))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(
  state: SessionsState,
  profiles: List<Profile>,
  /** One row per bot (docs/DECISIONS.md D-016); shown instead of sessions while [byBot] and not searching. */
  bots: List<BotRow>,
  byBot: Boolean,
  onByBot: (Boolean) -> Unit,
  onOpenBot: (BotRow) -> Unit,
  onQuery: (String) -> Unit,
  onRefresh: () -> Unit,
  onOpen: (SessionSummary) -> Unit,
  onRename: (SessionSummary, String) -> Unit,
  onDelete: (SessionSummary) -> Unit,
  onLoadMore: () -> Unit = {},
  onPin: (SessionSummary, Boolean) -> Unit = { _, _ -> },
  /** Archives a session (true) or brings it back to the list (false). */
  onArchive: (SessionSummary, Boolean) -> Unit = { _, _ -> },
  /** Switches the session list between the list and the archive ([SessionsState.archived]). */
  onArchivedView: (Boolean) -> Unit = {},
) {
  var renaming by remember { mutableStateOf<SessionSummary?>(null) }
  var deleting by remember { mutableStateOf<SessionSummary?>(null) }
  renaming?.let { s ->
    var title by remember(s.id) { mutableStateOf(s.title) }
    AlertDialog(
      onDismissRequest = { renaming = null },
      title = { Text(stringResource(R.string.chats_rename)) },
      text = { OutlinedTextField(title, { title = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
      confirmButton = { TextButton(onClick = { onRename(s, title.trim()); renaming = null }, enabled = title.isNotBlank()) { Text(stringResource(R.string.action_ok)) } },
      dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.action_cancel)) } },
    )
  }
  deleting?.let { s ->
    com.jeiel85.caduceus.ui.admin.ConfirmDialog(
      stringResource(R.string.chats_delete_confirm, s.title.ifEmpty { s.preview.ifEmpty { s.id } }), stringResource(R.string.action_delete),
      { deleting = null },
    ) { onDelete(s); deleting = null }
  }
  PullToRefreshBox(isRefreshing = state.loading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
      item {
        OutlinedTextField(
          state.query, onQuery, singleLine = true, modifier = Modifier.fillMaxWidth(),
          leadingIcon = { Icon(Icons.Filled.Search, null) }, placeholder = { Text(stringResource(R.string.chats_search)) },
          shape = RoundedCornerShape(50),
        )
      }
      state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
      val labelOf = { p: String? -> profiles.firstOrNull { it.name == (p ?: "default") }?.label ?: p }
      if (byBot && state.query.isBlank()) {
        if (state.loading && bots.isEmpty()) item { SkeletonList(rows = 4) }
        items(bots, key = { "bot-" + it.profile.name }) { b -> Box(Modifier.animateItem()) { BotListRow(b) { onOpenBot(b) } } }
        if (bots.isNotEmpty()) item(key = "by-session") {
          Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(onClick = { onByBot(false) }) { Text(stringResource(R.string.chats_by_session)) }
          }
        }
        return@LazyColumn
      }
      if (state.query.isBlank()) item(key = "by-bot") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
          // The archive is a view of the session list, so it leads back there, not to the bots.
          if (state.archived) TextButton(onClick = { onArchivedView(false) }) { Text(stringResource(R.string.chats_archive_leave)) }
          else {
            TextButton(onClick = { onByBot(true) }) { Text(stringResource(R.string.chats_by_bot)) }
            TextButton(onClick = { onArchivedView(true) }) { Text(stringResource(R.string.chats_archive_show)) }
          }
        }
      }
      if (!state.loading && state.items.isEmpty()) item {
        Text(stringResource(if (state.archived && state.query.isBlank()) R.string.chats_archive_empty else R.string.chats_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
      }
      if (state.loading && state.items.isEmpty()) item { SkeletonList(rows = 5) }
      items(state.items, key = { it.key }) { s ->
        // No swipe-to-delete here: a sideways swipe changes the category (long press still deletes).
        Box(Modifier.animateItem()) { SessionRow(s, labelOf(s.profile), onOpen, onRename = { renaming = it }, onDelete = { deleting = it }, onPin = onPin, onArchive = onArchive) }
      }
      // Reaching this row asks for the next page (the server caps a page at 100).
      val total = state.total
      if (total != null && state.items.isNotEmpty() && state.nextOffset < total) item(key = "more") {
        LaunchedEffect(state.nextOffset) { onLoadMore() }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
          CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
          Spacer(Modifier.size(10.dp))
          Text(stringResource(R.string.chats_loading_more), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(
  s: SessionSummary, bot: String?, onOpen: (SessionSummary) -> Unit, onRename: (SessionSummary) -> Unit, onDelete: (SessionSummary) -> Unit,
  onPin: (SessionSummary, Boolean) -> Unit, onArchive: (SessionSummary, Boolean) -> Unit,
) {
  var menu by remember { mutableStateOf(false) }
  val src = remember { MutableInteractionSource() }
  val haptics = rememberHaptics()
  Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(20.dp),
    modifier = Modifier.fillMaxWidth().pressScale(src, 0.97f).clip(RoundedCornerShape(20.dp))
      .combinedClickable(src, LocalIndication.current, onLongClick = { haptics.confirm(); menu = true }) { haptics.tick(); onOpen(s) }) {
    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Icon(sourceIcon(s.source), null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
      }
      Spacer(Modifier.size(12.dp))
      Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          if (s.pinned) {
            Icon(Icons.Filled.PushPin, stringResource(R.string.chats_pinned), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.size(4.dp))
          }
          Text(s.title.ifEmpty { s.preview.ifEmpty { s.id } }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (s.preview.isNotEmpty() && s.title.isNotEmpty()) Text(s.preview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text((bot?.let { "$it · " } ?: "") + "${sourceLabel(s.source)} · ${stringResource(R.string.chats_messages, s.messageCount)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
      }
      Text(relativeTime(s.lastActiveEpochSec), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.chats_more)) }
        DropdownMenu(menu, { menu = false }) {
          DropdownMenuItem(text = { Text(stringResource(R.string.chats_rename)) }, onClick = { menu = false; onRename(s) })
          if (!s.archived) DropdownMenuItem(
            text = { Text(stringResource(if (s.pinned) R.string.chats_unpin else R.string.chats_pin)) }, onClick = { menu = false; onPin(s, !s.pinned) },
          )
          DropdownMenuItem(
            text = { Text(stringResource(if (s.archived) R.string.chats_unarchive else R.string.chats_archive)) }, onClick = { menu = false; onArchive(s, !s.archived) },
          )
          DropdownMenuItem(text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onDelete(s) })
        }
      }
    }
  }
}

/** A bot in the chat list, Telegram style: avatar, name, its latest message, unread count. */
@Composable
private fun BotListRow(b: BotRow, onOpen: () -> Unit) {
  val src = remember { MutableInteractionSource() }
  val haptics = rememberHaptics()
  Row(
    Modifier.fillMaxWidth().pressScale(src, 0.98f).clip(RoundedCornerShape(20.dp))
      .clickable(src, LocalIndication.current) { haptics.tick(); onOpen() }.padding(horizontal = 4.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    BotAvatar(b.profile, 52.dp)
    Spacer(Modifier.size(14.dp))
    Column(Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(b.profile.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(relativeTime(b.atEpochSec), style = MaterialTheme.typography.labelSmall, color = if (b.unread > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
      }
      Row(verticalAlignment = Alignment.CenterVertically) {
        if (b.cron) { Icon(Icons.Filled.Schedule, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.size(4.dp)) }
        Text(b.preview, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (b.unread > 0) {
          Spacer(Modifier.size(8.dp))
          androidx.compose.material3.Badge(containerColor = MaterialTheme.colorScheme.primary) { Text(if (b.unread > 99) "99+" else "${b.unread}") }
        }
      }
    }
  }
}

/** Each bot's picture by profile name, provided where bots are listed (DashboardViewModel.avatars). */
val LocalBotAvatars = androidx.compose.runtime.compositionLocalOf<Map<String, androidx.compose.ui.graphics.ImageBitmap>> { emptyMap() }

/** A bot's round avatar: its picture when the server has one, else the first letter of its name on a colour of its own. */
@Composable
fun BotAvatar(p: Profile, size: androidx.compose.ui.unit.Dp) {
  LocalBotAvatars.current[p.name]?.let { img ->
    androidx.compose.foundation.Image(
      img, p.label, Modifier.size(size).clip(CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop,
    )
    return
  }
  val bg = Color(com.jeiel85.caduceus.ui.BotLook.color(p.name))
  Box(Modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
    val initial = com.jeiel85.caduceus.ui.BotLook.initial(p.label)
    Text(initial, color = Color.White, style = if (size >= 48.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall)
  }
}

private fun sourceIcon(source: String): ImageVector = when (source) {
  "cron" -> Icons.Filled.Schedule
  "tui", "cli" -> Icons.Filled.Terminal
  else -> Icons.AutoMirrored.Filled.Chat
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CronScreen(
  jobs: List<CronJob>, loading: Boolean, onRefresh: () -> Unit, onAction: (CronJob, String) -> Unit,
  loadRuns: suspend (CronJob) -> List<CronRun>, onOpenRun: (CronRun, CronJob) -> Unit,
) {
  var detail by remember { mutableStateOf<CronJob?>(null) }
  detail?.let { j ->
    var runs by remember(j.id) { mutableStateOf<List<CronRun>?>(null) }
    LaunchedEffect(j.id) { runs = runCatching { loadRuns(j) }.getOrDefault(emptyList()) }
    ModalBottomSheet(onDismissRequest = { detail = null }) {
      LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(j.name.ifEmpty { j.id }, style = MaterialTheme.typography.titleLarge) }
        item { Text("${j.scheduleDisplay} · ${j.profile}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { SectionTitle(stringResource(R.string.cron_prompt)) }
        item {
          Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp)) {
            Text(j.prompt, Modifier.padding(14.dp).fillMaxWidth(), style = MaterialTheme.typography.bodySmall, maxLines = 14, overflow = TextOverflow.Ellipsis)
          }
        }
        item { SectionTitle(stringResource(R.string.cron_runs)) }
        val r = runs
        if (r == null) item { CircularProgressIndicator(Modifier.padding(8.dp)) }
        else if (r.isEmpty()) item { Text(stringResource(R.string.cron_runs_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        else items(r, key = { "run-" + it.sessionId }) { run ->
          // A run that never woke the agent (unchanged monitor tick, script-only job) is an output
          // doc, not a conversation: it shows what the doc says and opens nothing.
          val quiet = run.suppressed || (!run.isSession && com.jeiel85.caduceus.watch.CronWatch.isSilentDoc(run.preview))
          val output = if (run.isSession || quiet) null
            else com.jeiel85.caduceus.watch.CronWatch.docText(run.preview)?.let(com.jeiel85.caduceus.ui.notify.ActivityNotifier::plainText)
          val shape = RoundedCornerShape(14.dp)
          Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = shape,
            modifier = Modifier.fillMaxWidth().clip(shape).then(if (run.isSession) Modifier.clickable { detail = null; onOpenRun(run, j) } else Modifier)) {
            Column(Modifier.padding(12.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Text(relativeTime(run.startedAt), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(
                  when {
                    run.isSession -> stringResource(R.string.chats_messages, run.messageCount)
                    quiet -> stringResource(R.string.cron_run_quiet)
                    else -> stringResource(R.string.cron_run_output)
                  },
                  style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              output?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)) }
            }
          }
        }
      }
    }
  }
  PullToRefreshBox(isRefreshing = loading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
      if (jobs.isEmpty() && !loading) item { Text(stringResource(R.string.cron_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp)) }
      if (loading && jobs.isEmpty()) item { SkeletonList(rows = 3, height = 150.dp) }
      items(jobs, key = { it.id }) { j -> Box(Modifier.animateItem()) { CronCard(j, onAction) { detail = j } } }
    }
  }
}

@Composable
private fun CronCard(j: CronJob, onAction: (CronJob, String) -> Unit, onDetails: () -> Unit) {
  val haptics = rememberHaptics()
  var fired by remember(j.id) { mutableStateOf(false) }
  LaunchedEffect(fired) { if (fired) { kotlinx.coroutines.delay(1800); fired = false } }
  val failing = j.lastStatus == "error" || j.lastStatus == "failed" || !j.lastError.isNullOrEmpty()
  val paused = j.paused || !j.enabled
  GlassCard {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(if (paused) Icons.Filled.PauseCircle else Icons.Filled.PlayCircle, null,
        tint = when { failing -> MaterialTheme.colorScheme.error; paused -> MaterialTheme.colorScheme.outline; else -> MaterialTheme.colorScheme.secondary })
      Spacer(Modifier.size(10.dp))
      Column(Modifier.weight(1f)) {
        Text(j.name.ifEmpty { j.id }, style = MaterialTheme.typography.titleMedium)
        Text("${j.scheduleDisplay} · ${j.profile}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      IconButton(onClick = onDetails) { Icon(Icons.Filled.Info, stringResource(R.string.cron_details), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
      if (paused) Pill(stringResource(R.string.cron_paused), Health.IDLE) else j.lastStatus?.let { Pill(statusLabel(it), if (failing) Health.BAD else Health.OK) }
    }
    j.nextRunAt?.takeIf { !paused }?.let { Text(stringResource(R.string.cron_next, it.take(16).replace('T', ' ')), style = MaterialTheme.typography.bodySmall) }
    j.lastRunAt?.let { Text(stringResource(R.string.cron_last, it.take(16).replace('T', ' ')), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    j.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 3, overflow = TextOverflow.Ellipsis) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      FilledTonalButton(onClick = { haptics.confirm(); fired = true; onAction(j, "trigger") }, enabled = !fired, modifier = Modifier.weight(1f)) {
        AnimatedContent(fired, label = "run") { done ->
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (done) Icons.Filled.Check else Icons.Filled.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.size(4.dp)); Text(stringResource(R.string.cron_run_now))
          }
        }
      }
      OutlinedButton(onClick = { haptics.tick(); onAction(j, if (paused) "resume" else "pause") }, modifier = Modifier.weight(1f)) {
        Text(stringResource(if (paused) R.string.cron_resume else R.string.cron_pause))
      }
    }
  }
}

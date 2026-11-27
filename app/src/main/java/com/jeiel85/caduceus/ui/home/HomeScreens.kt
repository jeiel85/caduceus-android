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
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.CircularProgressIndicator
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
import com.jeiel85.caduceus.ui.SessionsState
import com.jeiel85.caduceus.ui.components.BrandMark
import com.jeiel85.caduceus.ui.components.GlassCard
import com.jeiel85.caduceus.ui.components.Health
import com.jeiel85.caduceus.ui.components.Pill
import com.jeiel85.caduceus.ui.components.SectionTitle
import com.jeiel85.caduceus.ui.components.relativeTime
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
) {
  PullToRefreshBox(isRefreshing = overview.loading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxSize()) {
      item {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brand.heroGradient).padding(20.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              BrandMark(size = 44.dp)
              Spacer(Modifier.size(12.dp))
              Column(Modifier.weight(1f)) {
                Text(serverName, style = MaterialTheme.typography.titleLarge, color = Brand.GoldSoft)
                Text(version?.let { "Hermes Agent v$it" } ?: stringResource(R.string.connecting), style = MaterialTheme.typography.bodySmall, color = Brand.Sky)
              }
            }
            overview.status?.let { st ->
              Pill(
                if (st.gatewayRunning) stringResource(R.string.home_gateway_running) else stringResource(R.string.home_gateway_stopped, st.gatewayState),
                if (st.gatewayRunning) Health.OK else Health.BAD,
              )
            }
          }
        }
      }
      overview.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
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
          GlassCard(Modifier.clickable(onClick = onOpenCron)) {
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
      items(overview.profiles, key = { "p-" + it.name }) { p -> ProfileCard(p, onNewChat) }
      if (overview.loading && overview.status == null) item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
    }
  }
}

@Composable
private fun ProfileCard(p: Profile, onNewChat: (Profile) -> Unit) {
  GlassCard {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Icon(if (p.isDefault) Icons.Filled.Bolt else Icons.Filled.SmartToy, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
      }
      Spacer(Modifier.size(12.dp))
      Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(p.name, style = MaterialTheme.typography.titleMedium)
          if (p.isDefault) { Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.home_default), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
        }
        Text("${p.model} · ${stringResource(R.string.home_skills, p.skillCount)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.description.isNotEmpty()) Text(p.description, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
      }
    }
    FilledTonalButton(onClick = { onNewChat(p) }, modifier = Modifier.fillMaxWidth()) {
      Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.home_new_chat))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(
  state: SessionsState,
  profiles: List<Profile>,
  onQuery: (String) -> Unit,
  onProfile: (String?) -> Unit,
  onRefresh: () -> Unit,
  onOpen: (SessionSummary) -> Unit,
) {
  PullToRefreshBox(isRefreshing = state.loading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
      item {
        OutlinedTextField(
          state.query, onQuery, singleLine = true, modifier = Modifier.fillMaxWidth(),
          leadingIcon = { Icon(Icons.Filled.Search, null) }, placeholder = { Text(stringResource(R.string.chats_search)) },
          shape = RoundedCornerShape(50),
        )
      }
      if (profiles.size > 1) item {
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          item { FilterChip(state.profile == null, { onProfile(null) }, label = { Text(stringResource(R.string.chats_all)) }) }
          items(profiles, key = { it.name }) { p -> FilterChip(state.profile == p.name, { onProfile(p.name) }, label = { Text(p.name) }) }
        }
      }
      state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
      if (!state.loading && state.items.isEmpty()) item {
        Text(stringResource(R.string.chats_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
      }
      items(state.items, key = { it.id }) { s -> SessionRow(s, onOpen) }
    }
  }
}

@Composable
private fun SessionRow(s: SessionSummary, onOpen: (SessionSummary) -> Unit) {
  Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { onOpen(s) }) {
    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Icon(sourceIcon(s.source), null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
      }
      Spacer(Modifier.size(12.dp))
      Column(Modifier.weight(1f)) {
        Text(s.title.ifEmpty { s.preview.ifEmpty { s.id } }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (s.preview.isNotEmpty() && s.title.isNotEmpty()) Text(s.preview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${s.source} · ${stringResource(R.string.chats_messages, s.messageCount)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
      }
      Text(relativeTime(s.startedAtEpochSec), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

private fun sourceIcon(source: String): ImageVector = when (source) {
  "cron" -> Icons.Filled.Schedule
  "tui", "cli" -> Icons.Filled.Terminal
  else -> Icons.AutoMirrored.Filled.Chat
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CronScreen(jobs: List<CronJob>, loading: Boolean, onRefresh: () -> Unit, onAction: (CronJob, String) -> Unit) {
  PullToRefreshBox(isRefreshing = loading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
      if (jobs.isEmpty() && !loading) item { Text(stringResource(R.string.cron_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp)) }
      items(jobs, key = { it.id }) { j -> CronCard(j, onAction) }
    }
  }
}

@Composable
private fun CronCard(j: CronJob, onAction: (CronJob, String) -> Unit) {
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
      if (paused) Pill(stringResource(R.string.cron_paused), Health.IDLE) else j.lastStatus?.let { Pill(it, if (failing) Health.BAD else Health.OK) }
    }
    j.nextRunAt?.takeIf { !paused }?.let { Text(stringResource(R.string.cron_next, it.take(16).replace('T', ' ')), style = MaterialTheme.typography.bodySmall) }
    j.lastRunAt?.let { Text(stringResource(R.string.cron_last, it.take(16).replace('T', ' ')), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    j.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 3, overflow = TextOverflow.Ellipsis) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      FilledTonalButton(onClick = { onAction(j, "trigger") }, modifier = Modifier.weight(1f)) {
        Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.size(4.dp)); Text(stringResource(R.string.cron_run_now))
      }
      OutlinedButton(onClick = { onAction(j, if (paused) "resume" else "pause") }, modifier = Modifier.weight(1f)) {
        Text(stringResource(if (paused) R.string.cron_resume else R.string.cron_pause))
      }
    }
  }
}

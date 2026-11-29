package com.jeiel85.caduceus.ui.notify

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.ui.components.GlassCard
import com.jeiel85.caduceus.ui.components.SwipeRow

/**
 * Notification center: the "agent finished" alerts this phone recorded ([AlertHistory]), newest
 * first, so one swiped away in the Android shade (or never shown because notifications were off)
 * can still be read. Opened from the bell on the main screen and from a tapped alert that has no
 * conversation of its own. Opening and leaving both count as having seen everything.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationCenterScreen(onBack: () -> Unit, canOpen: (OpenChat) -> Boolean, onOpen: (OpenChat) -> Unit) {
  val history = LocalContext.current.container.alertHistory
  val entries by history.entries.collectAsStateWithLifecycle()
  // What was unread when the screen opened stays marked while it is open.
  val seenBefore = rememberSaveable { history.lastSeenMs.value }
  var confirmClear by remember { mutableStateOf(false) }
  LaunchedEffect(Unit) { history.markAllRead() }
  DisposableEffect(Unit) { onDispose { history.markAllRead() } }

  Scaffold(
    topBar = {
      CenterAlignedTopAppBar(
        title = { Text(stringResource(R.string.center_title), style = MaterialTheme.typography.titleLarge) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
        actions = { if (entries.isNotEmpty()) TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.center_clear)) } },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
      )
    },
  ) { pad ->
    if (entries.isEmpty()) {
      Column(
        Modifier.padding(pad).fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Icon(Icons.Filled.Notifications, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(40.dp))
        Text(stringResource(R.string.center_empty_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.center_empty_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    } else {
      LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(entries, key = { it.id }) { e ->
          // A single alert goes without asking; "Clear all" asks.
          SwipeRow(onSwiped = { history.remove(e.id) }) {
            AlertRow(e, unread = e.atMs > seenBefore, open = e.openChat()?.takeIf(canOpen), onOpen = onOpen)
          }
        }
        item {
          Text(
            stringResource(R.string.center_retention), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
          )
        }
      }
    }
  }

  if (confirmClear) {
    AlertDialog(
      onDismissRequest = { confirmClear = false },
      text = { Text(stringResource(R.string.center_clear_confirm)) },
      confirmButton = { TextButton(onClick = { confirmClear = false; history.clear() }) { Text(stringResource(R.string.center_clear)) } },
      dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
  }
}

@Composable
private fun AlertRow(e: AlertEntry, unread: Boolean, open: OpenChat?, onOpen: (OpenChat) -> Unit) {
  val context = LocalContext.current
  var expanded by rememberSaveable(e.id) { mutableStateOf(false) }
  GlassCard(Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        val kind = stringResource(
          when (e.kind) { AlertEntry.KIND_REPLY -> R.string.center_kind_reply; AlertEntry.KIND_CRON -> R.string.center_kind_cron; else -> R.string.center_kind_push },
        )
        Text(
          listOf(kind, e.source).filter { it.isNotBlank() }.joinToString(" · "), Modifier.weight(1f),
          style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (unread) {
          Badge(containerColor = MaterialTheme.colorScheme.primary) { Text(stringResource(R.string.center_new)) }
          Spacer(Modifier.size(6.dp))
        }
        Text(eventTime(context, e.atMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
      }
      Text(
        e.title, style = MaterialTheme.typography.titleSmall, fontWeight = if (unread) FontWeight.Bold else FontWeight.SemiBold,
        color = if (e.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
      )
      if (e.body.isNotBlank()) {
        Text(
          e.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
        )
      }
      open?.let { o -> TextButton(onClick = { onOpen(o) }, modifier = Modifier.padding(top = 2.dp)) { Text(stringResource(R.string.center_open_chat)) } }
    }
  }
}

/** Today: the time only; otherwise the date too (the list spans up to 30 days). Follows the device's 12/24 h setting. */
private fun eventTime(context: Context, ms: Long): String {
  val flags = if (DateUtils.isToday(ms)) DateUtils.FORMAT_SHOW_TIME
  else DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
  return DateUtils.formatDateTime(context, ms, flags)
}

/** The main screen's bell, with the number of alerts recorded since the center was last opened. */
@Composable
fun NotificationCenterButton(onClick: () -> Unit) {
  val history = LocalContext.current.container.alertHistory
  val entries by history.entries.collectAsStateWithLifecycle()
  val lastSeen by history.lastSeenMs.collectAsStateWithLifecycle()
  val unread = AlertHistoryLog.unreadCount(entries, lastSeen)
  val label = if (unread > 0) stringResource(R.string.center_unread, unread) else stringResource(R.string.center_title)
  IconButton(onClick = onClick) {
    if (unread > 0) BadgedBox(badge = { Badge { Text(if (unread > 99) "99+" else "$unread") } }) { Icon(Icons.Filled.Notifications, label) }
    else Icon(Icons.Filled.Notifications, label)
  }
}

package com.jeiel85.caduceus.ui.notify

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.ui.components.SwipeRow
import com.jeiel85.caduceus.ui.kit.Ask
import com.jeiel85.caduceus.ui.kit.Note
import com.jeiel85.caduceus.ui.kit.OnRail
import com.jeiel85.caduceus.ui.kit.TextAction
import com.jeiel85.caduceus.ui.kit.TopLine
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.staff.AgentState
import com.jeiel85.caduceus.ui.staff.Mood
import com.jeiel85.caduceus.ui.staff.Rail
import com.jeiel85.caduceus.ui.staff.RailEdge
import com.jeiel85.caduceus.ui.staff.StaffMark
import com.jeiel85.caduceus.ui.theme.lume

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

  val c = lume
  Column(Modifier.fillMaxSize().background(c.ground)) {
    TopLine(stringResource(R.string.center_title), onBack = onBack) { if (entries.isNotEmpty()) TextAction(stringResource(R.string.center_clear), { confirmClear = true }) }
    Box(Modifier.weight(1f).fillMaxWidth()) {
      if (entries.isEmpty()) Note(stringResource(R.string.center_empty_title), stringResource(R.string.center_empty_body), Modifier.align(Alignment.Center), mark = { StaffMark(AgentState(Mood.REST), 72.dp) })
      else {
        Rail()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)) {
          items(entries, key = { it.id }) { e ->
            // A single alert goes without asking; "Clear all" asks.
            SwipeRow(onSwiped = { history.remove(e.id) }) { AlertRow(e, unread = e.atMs > seenBefore, open = e.openChat()?.takeIf(canOpen), onOpen = onOpen) }
          }
          item { Words(stringResource(R.string.center_retention), Modifier.padding(start = RailEdge, end = 20.dp, top = 14.dp, bottom = 8.dp), MaterialTheme.typography.labelSmall, c.faint) }
        }
      }
    }
  }
  if (confirmClear) Ask(stringResource(R.string.center_clear_confirm), stringResource(R.string.center_clear), { confirmClear = false }, bad = true) { confirmClear = false; history.clear() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlertRow(e: AlertEntry, unread: Boolean, open: OpenChat?, onOpen: (OpenChat) -> Unit) {
  val context = LocalContext.current
  var expanded by rememberSaveable(e.id) { mutableStateOf(false) }
  val c = lume; val ink = if (e.failed) c.bad else if (unread) c.agent else c.faint
  OnRail(ink, at = 24.dp, hollow = !unread, size = if (unread) 11.dp else 8.dp) {
    Column(
      Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp)).clickable { expanded = !expanded }.padding(top = 12.dp, bottom = if (open != null) 2.dp else 12.dp, end = 20.dp),
      verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val kind = stringResource(
          when (e.kind) { AlertEntry.KIND_REPLY -> R.string.center_kind_reply; AlertEntry.KIND_CRON -> R.string.center_kind_cron; else -> R.string.center_kind_push },
        )
        Text(
          listOf(kind, e.source).filter { it.isNotBlank() }.joinToString(" · "),
          style = MaterialTheme.typography.labelMedium, color = c.soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (unread) Text(stringResource(R.string.center_new), style = MaterialTheme.typography.labelMedium, color = c.agent)
        Text(eventTime(context, e.atMs), style = MaterialTheme.typography.labelSmall, color = c.soft)
      }
      Text(e.title, style = MaterialTheme.typography.titleMedium, color = if (e.failed) c.bad else c.ink)
      if (e.body.isNotBlank()) Words(e.body, style = MaterialTheme.typography.bodyMedium, color = c.soft, maxLines = if (expanded) Int.MAX_VALUE else 4)
      open?.let { o -> TextAction(stringResource(R.string.center_open_chat), { onOpen(o) }, Modifier.offset(x = (-14).dp)) }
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
  val c = lume
  IconButton(onClick = onClick) {
    Box {
      Icon(Icons.Filled.Notifications, label, tint = c.ink)
      if (unread > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 9.dp, y = (-7).dp).clip(CircleShape).background(c.agent).widthIn(min = 18.dp).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
        Text(if (unread > 99) "99+" else "$unread", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelSmall, color = c.ground)
      }
    }
  }
}

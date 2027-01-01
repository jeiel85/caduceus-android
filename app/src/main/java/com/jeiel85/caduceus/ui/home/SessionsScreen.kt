package com.jeiel85.caduceus.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.SessionSummary
import com.jeiel85.caduceus.ui.SessionsState
import com.jeiel85.caduceus.ui.chat.BotRow
import com.jeiel85.caduceus.ui.components.SkeletonList
import com.jeiel85.caduceus.ui.components.pressScale
import com.jeiel85.caduceus.ui.components.relativeTime
import com.jeiel85.caduceus.ui.components.rememberHaptics
import com.jeiel85.caduceus.ui.components.sourceLabel
import com.jeiel85.caduceus.ui.kit.Field
import com.jeiel85.caduceus.ui.kit.Note
import com.jeiel85.caduceus.ui.kit.OnRail
import com.jeiel85.caduceus.ui.kit.TextAction
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.staff.AgentState
import com.jeiel85.caduceus.ui.staff.Mood
import com.jeiel85.caduceus.ui.staff.Rail
import com.jeiel85.caduceus.ui.staff.StaffMark
import com.jeiel85.caduceus.ui.theme.lume

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
  val c = lume
  renaming?.let { s ->
    var title by remember(s.id) { mutableStateOf(s.title) }
    AlertDialog(
      onDismissRequest = { renaming = null }, containerColor = c.raised,
      title = { Text(stringResource(R.string.chats_rename)) },
      text = { Field(title, { title = it }, stringResource(R.string.chats_rename_label)) },
      confirmButton = { TextAction(stringResource(R.string.action_ok), { onRename(s, title.trim()); renaming = null }, enabled = title.isNotBlank()) },
      dismissButton = { TextAction(stringResource(R.string.action_cancel), { renaming = null }, color = c.soft) },
    )
  }
  deleting?.let { s ->
    com.jeiel85.caduceus.ui.admin.ConfirmDialog(
      stringResource(R.string.chats_delete_confirm, s.title.ifEmpty { s.preview.ifEmpty { s.id } }), stringResource(R.string.action_delete),
      { deleting = null },
    ) { onDelete(s); deleting = null }
  }
  PullToRefreshBox(isRefreshing = state.loading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
    val listed = if (byBot && state.query.isBlank()) bots.isNotEmpty() else state.items.isNotEmpty()
    if (listed) Rail(Modifier.padding(top = 70.dp))
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
      item { Search(state.query, onQuery) }
      state.error?.let { item { Text(it, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = c.bad, style = MaterialTheme.typography.bodyMedium) } }
      val labelOf = { p: String? -> profiles.firstOrNull { it.name == (p ?: "default") }?.label ?: p }
      if (byBot && state.query.isBlank()) {
        if (state.loading && bots.isEmpty()) item { Box(Modifier.padding(20.dp)) { SkeletonList(rows = 4) } }
        items(bots, key = { "bot-" + it.profile.name }) { b -> Box(Modifier.animateItem()) { BotListRow(b) { onOpenBot(b) } } }
        if (bots.isNotEmpty()) item(key = "by-session") {
          Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) { TextAction(stringResource(R.string.chats_by_session), { onByBot(false) }) }
        }
        return@LazyColumn
      }
      if (state.query.isBlank()) item(key = "by-bot") {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.Center) {
          // The archive is a view of the session list, so it leads back there, not to the bots.
          if (state.archived) TextAction(stringResource(R.string.chats_archive_leave), { onArchivedView(false) })
          else {
            TextAction(stringResource(R.string.chats_by_bot), { onByBot(true) })
            TextAction(stringResource(R.string.chats_archive_show), { onArchivedView(true) })
          }
        }
      }
      if (!state.loading && state.items.isEmpty()) item {
        Note(
          stringResource(if (state.query.isNotBlank()) R.string.chats_none_found else if (state.archived) R.string.chats_archive_empty else R.string.chats_empty), null,
          mark = { StaffMark(AgentState(Mood.REST), 72.dp) },
        )
      }
      if (state.loading && state.items.isEmpty()) item { Box(Modifier.padding(20.dp)) { SkeletonList(rows = 5) } }
      items(state.items, key = { it.key }) { s ->
        // No swipe-to-delete here: a sideways swipe changes the category (long press still deletes).
        Box(Modifier.animateItem()) { SessionRow(s, labelOf(s.profile), onOpen, onRename = { renaming = it }, onDelete = { deleting = it }, onPin = onPin, onArchive = onArchive) }
      }
      // Reaching this row asks for the next page (the server caps a page at 100).
      val total = state.total
      if (total != null && state.items.isNotEmpty() && state.nextOffset < total) item(key = "more") {
        LaunchedEffect(state.nextOffset) { onLoadMore() }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
          CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = c.you)
          Spacer(Modifier.size(10.dp))
          Text(stringResource(R.string.chats_loading_more), style = MaterialTheme.typography.labelMedium, color = c.soft)
        }
      }
    }
  }
}

@Composable
private fun Search(query: String, onQuery: (String) -> Unit) {
  val c = lume; val hint = stringResource(R.string.chats_search)
  Row(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(CircleShape).background(if (c.dark) c.raised else Color.White).heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(Icons.Filled.Search, null, tint = c.soft)
    BasicTextField(
      query, onQuery, Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 12.dp).semantics { if (query.isEmpty()) contentDescription = hint },
      singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink), cursorBrush = SolidColor(c.you),
      decorationBox = { f -> Box { if (query.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis); f() } },
    )
    if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.Filled.Close, stringResource(R.string.chats_search_clear), tint = c.soft) }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(
  s: SessionSummary, bot: String?, onOpen: (SessionSummary) -> Unit, onRename: (SessionSummary) -> Unit, onDelete: (SessionSummary) -> Unit,
  onPin: (SessionSummary, Boolean) -> Unit, onArchive: (SessionSummary, Boolean) -> Unit,
) {
  var menu by remember { mutableStateOf(false) }
  val src = remember { MutableInteractionSource() }; val haptics = rememberHaptics(); val c = lume
  OnRail(if (s.pinned) c.rod else if (s.source == "cron") c.faint else c.you, at = 28.dp, hollow = !s.pinned) {
    Row(
      Modifier.fillMaxWidth().pressScale(src, 0.985f).clip(RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp))
        .combinedClickable(src, LocalIndication.current, onLongClick = { haptics.confirm(); menu = true }) { haptics.tick(); onOpen(s) }.padding(top = 12.dp, bottom = 12.dp, end = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          if (s.pinned) { Icon(Icons.Filled.PushPin, stringResource(R.string.chats_pinned), tint = c.rod, modifier = Modifier.size(15.dp)); Spacer(Modifier.size(5.dp)) }
          Text(s.title.ifEmpty { s.preview.ifEmpty { s.id } }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
          Text(relativeTime(s.lastActiveEpochSec), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelSmall, color = c.soft, maxLines = 1)
        }
        if (s.preview.isNotEmpty() && s.title.isNotEmpty()) Text(s.preview, style = MaterialTheme.typography.bodyMedium, color = c.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text((bot?.let { "$it · " } ?: "") + "${sourceLabel(s.source)} · ${pluralStringResource(R.plurals.chats_messages, s.messageCount, s.messageCount)}", style = MaterialTheme.typography.labelSmall, color = c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
      Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.chats_more), tint = c.soft) }
        DropdownMenu(menu, { menu = false }, containerColor = c.high) {
          DropdownMenuItem(text = { Text(stringResource(R.string.chats_rename)) }, onClick = { menu = false; onRename(s) })
          if (!s.archived) DropdownMenuItem(
            text = { Text(stringResource(if (s.pinned) R.string.chats_unpin else R.string.chats_pin)) }, onClick = { menu = false; onPin(s, !s.pinned) },
          )
          DropdownMenuItem(
            text = { Text(stringResource(if (s.archived) R.string.chats_unarchive else R.string.chats_archive)) }, onClick = { menu = false; onArchive(s, !s.archived) },
          )
          DropdownMenuItem(text = { Text(stringResource(R.string.action_delete), color = c.bad) }, onClick = { menu = false; onDelete(s) })
        }
      }
    }
  }
}

/** A bot in the chat list: its picture, name, latest message and how many are new. Its bead is lit while something is new. */
@Composable
private fun BotListRow(b: BotRow, onOpen: () -> Unit) {
  val src = remember { MutableInteractionSource() }; val haptics = rememberHaptics(); val c = lume; val fresh = b.unread > 0
  OnRail(if (fresh) c.agent else c.faint, at = 38.dp, hollow = !fresh, size = if (fresh) 11.dp else 8.dp) {
    Row(
      Modifier.fillMaxWidth().pressScale(src, 0.985f).clip(RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
        .clickable(src, LocalIndication.current) { haptics.tick(); onOpen() }.heightIn(min = 82.dp).padding(top = 12.dp, bottom = 12.dp, end = 20.dp),
      verticalAlignment = Alignment.Top,
    ) {
      BotAvatar(b.profile, 52.dp)
      Spacer(Modifier.size(14.dp))
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(b.profile.label, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
          Text(relativeTime(b.atEpochSec), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelSmall, color = if (fresh) c.agent else c.soft, maxLines = 1)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          if (b.cron) { Icon(Icons.Filled.Schedule, null, Modifier.size(15.dp), tint = c.soft); Spacer(Modifier.size(5.dp)) }
          Words(b.preview, Modifier.weight(1f), MaterialTheme.typography.bodyMedium.copy(fontWeight = if (fresh) FontWeight.Medium else FontWeight.Normal), if (fresh) c.ink else c.soft, maxLines = 2)
          if (fresh) {
            Spacer(Modifier.size(10.dp))
            Box(Modifier.clip(CircleShape).background(c.agentWash).widthIn(min = 26.dp).heightIn(min = 26.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
              Text(if (b.unread > 99) "99+" else "${b.unread}", style = MaterialTheme.typography.labelMedium, color = c.agent)
            }
          }
        }
      }
    }
  }
}

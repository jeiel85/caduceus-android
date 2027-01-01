package com.jeiel85.caduceus.ui.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.LinkGap
import com.jeiel85.caduceus.data.model.ReplyQuote
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.model.ToolCall
import com.jeiel85.caduceus.ui.components.Haptics
import com.jeiel85.caduceus.ui.kit.OnRail
import com.jeiel85.caduceus.ui.kit.TextAction
import com.jeiel85.caduceus.ui.staff.RailEdge
import com.jeiel85.caduceus.ui.staff.RailX
import com.jeiel85.caduceus.ui.theme.Mono
import com.jeiel85.caduceus.ui.theme.lume

/** The space right of the messages; the rail's share is on the left. */
internal val ChatEnd = 18.dp

/** Above a block of the bot's timeline: where it came from and when. Null = the conversation being continued. */
@Composable
internal fun BlockLabel(b: ThreadBlock?) {
  val what = when (b?.kind) {
    null -> stringResource(R.string.thread_current)
    ThreadBlock.Kind.CRON -> stringResource(R.string.thread_cron, b.label)
    ThreadBlock.Kind.TELEGRAM -> stringResource(R.string.source_telegram)
    ThreadBlock.Kind.ALERT -> stringResource(R.string.thread_alert)
    ThreadBlock.Kind.CHAT -> b.label.ifEmpty { stringResource(R.string.thread_chat) }
    ThreadBlock.Kind.TASK -> b.label.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.thread_task, it) } ?: stringResource(R.string.nav_tasks)
  }
  // The time of the block's first message (the label sits above it); a block is placed by its latest activity.
  val time = (b?.messages?.firstOrNull()?.atEpochSec?.takeIf { it > 0 } ?: b?.atEpochSec)?.takeIf { it > 0 }?.let {
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date((it * 1000).toLong()))
  }
  val c = lume
  OnRail(c.rod, Modifier.padding(top = 10.dp), at = 12.dp, hollow = true, size = 10.dp) {
    Row(Modifier.fillMaxWidth().padding(end = ChatEnd).heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(what, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium, color = c.rod, maxLines = 1, overflow = TextOverflow.Ellipsis)
      time?.let { Text(it, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall, color = c.faint, maxLines = 1) }
    }
  }
}

/** The server link dropped and came back while this chat was open (D-029); the reply in progress may have been cut. */
@Composable
internal fun LinkGapLine(g: LinkGap) {
  val fmt = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
  OnRail(lume.faint, at = 10.dp, hollow = true) {
    Text(
      stringResource(if (g.interrupted) R.string.chat_link_gap_interrupted else R.string.chat_link_gap, fmt.format(java.util.Date(g.downMs)), fmt.format(java.util.Date(g.upMs))),
      Modifier.padding(end = ChatEnd), style = MaterialTheme.typography.bodySmall, color = lume.soft,
    )
  }
}

/** The user's words: in from the right, tied to the rail by their own thread. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Mine(m: ChatMessage, haptics: Haptics, agentName: String, onQuote: (ReplyQuote) -> Unit, onCancelQueued: () -> Unit, onReply: (ReplyQuote) -> Unit) {
  val clipboard = LocalClipboardManager.current; val context = LocalContext.current; val c = lume
  // Tap or hold your own message for Reply / Copy / Share, or drag it left to reply, as in Telegram.
  var menu by remember { mutableStateOf(false) }
  val quote = { ReplyQuote(m.text, fromAgent = false) }
  val shape = RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp)
  SwipeToReply(enabled = m.text.isNotBlank(), haptics = haptics, onReply = { onReply(quote()) }) {
    OnRail(c.you, at = 21.dp) {
      Row(Modifier.fillMaxWidth().padding(end = ChatEnd), horizontalArrangement = Arrangement.End) {
        // A height of its own: a brush has no colour in a box without one.
        Box(Modifier.weight(1f).height(1.dp).drawBehind {
          val y = 21.dp.toPx(); val from = -(RailEdge - RailX).toPx()
          drawLine(Brush.horizontalGradient(listOf(c.you.copy(alpha = .9f), c.you.copy(alpha = .35f)), from, size.width), Offset(from, y), Offset(size.width, y), 1.25.dp.toPx())
        })
        Box(Modifier.widthIn(max = 330.dp)) {
          Column(
            Modifier.clip(shape).background(c.youWash).combinedClickable(onClick = { haptics.tick(); menu = true }, onLongClick = { haptics.confirm(); menu = true }).padding(horizontal = 15.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            m.reply?.let { q -> QuoteBlock(q, agentName, c.ink, onClick = { onQuote(q) }) }
            m.images.forEach { jpeg ->
              val bmp = remember(jpeg) { android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.asImageBitmap() }
              bmp?.let { Image(it, null, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.FillWidth) }
            }
            m.files.forEach { FileChip(it) }
            Text(m.text, color = c.ink, style = MaterialTheme.typography.bodyLarge)
            if (m.queued) Row(verticalAlignment = Alignment.CenterVertically) {
              // Sent while the bot was working (D-024): it runs when that answer ends.
              Text(stringResource(R.string.chat_queued), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium, color = c.soft)
              if (m.held) TextAction(stringResource(R.string.action_cancel), { haptics.tick(); onCancelQueued() })
            }
          }
          DropdownMenu(menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.chat_reply)) }, { menu = false; onReply(quote()) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.Reply, null) })
            DropdownMenuItem({ Text(stringResource(R.string.chat_copy)) }, { menu = false; clipboard.setText(AnnotatedString(m.text)) }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) })
            DropdownMenuItem({ Text(stringResource(R.string.chat_share)) }, { menu = false; shareText(context, m.text) }, leadingIcon = { Icon(Icons.Filled.Share, null) })
          }
        }
      }
    }
  }
}

/** What the agent used on the way: knots on the rail. Many finished ones are counted until asked for. */
@Composable
private fun Tools(tools: List<ToolCall>, haptics: Haptics) {
  var all by rememberSaveable { mutableStateOf(false) }
  var open by remember { mutableStateOf<String?>(null) }
  val c = lume
  val shown = if (all || tools.size <= SHOWN_TOOLS + 1) tools else tools.filterIndexed { i, t -> !t.done || i >= tools.size - SHOWN_TOOLS }
  Column(Modifier.animateContentSize()) {
    if (shown.size < tools.size) OnRail(c.agent, at = 17.dp, hollow = true) {
      Text(
        pluralStringResource(R.plurals.chat_tools_before, tools.size - shown.size, tools.size - shown.size),
        Modifier.clip(RoundedCornerShape(8.dp)).clickable { haptics.tick(); all = true }.padding(vertical = 7.dp), style = MaterialTheme.typography.labelMedium, color = c.agent,
      )
    }
    shown.forEach { t ->
      OnRail(if (t.failed) c.bad else c.agent, at = 17.dp, hollow = !t.done, size = if (t.done) 7.dp else 11.dp) {
        Column(Modifier.fillMaxWidth().padding(end = ChatEnd).clip(RoundedCornerShape(10.dp)).clickable(enabled = t.summary.isNotEmpty()) { haptics.tick(); open = if (open == t.id) null else t.id }.padding(vertical = 6.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.name, style = Mono, color = if (t.failed) c.bad else if (t.done) c.soft else c.agent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(
              if (t.done) t.summary.lineSequence().firstOrNull().orEmpty() else stringResource(R.string.chat_tool_running),
              Modifier.weight(1.4f, fill = false).padding(start = 10.dp), style = MaterialTheme.typography.bodySmall, color = if (t.done) c.faint else c.agent, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
          }
          if (open == t.id) Text(t.summary, Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(c.sunk).padding(12.dp), style = Mono, color = c.ink)
        }
      }
    }
  }
}

private const val SHOWN_TOOLS = 3

@Composable
internal fun MessageRow(
  m: ChatMessage, haptics: Haptics, agentName: String, speaker: Speaker, cron: Boolean = false,
  /** The quote in this message was tapped: scroll to the message it quotes. */
  onQuote: (ReplyQuote) -> Unit = {},
  onCancelQueued: () -> Unit = {},
  onReply: (ReplyQuote) -> Unit,
) {
  if (m.role == Role.USER) { Mine(m, haptics, agentName, onQuote, onCancelQueued, onReply); return }
  val clipboard = LocalClipboardManager.current; val context = LocalContext.current; val c = lume
  // Paced so chunks flow in rather than land in jumps (StreamReveal.kt).
  // Pictures and files the answer points at are shown under its words, once it is complete (D-025).
  val (words, media) = remember(m.text, m.streaming) { if (m.streaming || m.commandOutput) m.text to emptyList() else MediaRefs.split(m.text) }
  val (shownText, revealing) = rememberRevealedText(words, m.streaming)
  val typing = m.streaming || revealing
  val quote = { ReplyQuote(m.text, fromAgent = true, cron = cron || m.cronReport) }
  // Only a finished answer can be answered: a growing one would be quoted half-written.
  SwipeToReply(enabled = !typing && m.text.isNotBlank(), haptics = haptics, onReply = { onReply(quote()) }) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      if (m.tools.isNotEmpty()) Tools(m.tools, haptics)
      if (shownText.isNotEmpty() || media.isNotEmpty()) OnRail(c.agent, at = 13.dp) {
        Column(Modifier.fillMaxWidth().padding(end = ChatEnd)) {
          if (m.commandOutput) Text(shownText, style = Mono, color = c.ink) else MarkdownText(shownText, writing = typing)
          if (media.isNotEmpty() && !typing) { Spacer(Modifier.size(10.dp)); BotMedia(media) }
          if (typing) Spacer(Modifier.size(14.dp))
          else Row(Modifier.offset(x = (-12).dp)) {
            Act(Icons.Filled.ContentCopy, stringResource(R.string.chat_copy)) { haptics.tick(); clipboard.setText(AnnotatedString(m.text)) }
            Act(Icons.AutoMirrored.Filled.Reply, stringResource(R.string.chat_reply)) { haptics.tick(); onReply(quote()) }
            Act(Icons.Filled.Share, stringResource(R.string.chat_share)) { haptics.tick(); shareText(context, m.text) }
            val reading = speaker.speaking == m.key
            Act(if (reading) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp, stringResource(if (reading) R.string.chat_read_stop else R.string.chat_read_aloud), if (reading) c.agent else c.faint) {
              haptics.tick(); speaker.toggle(m.key, MarkdownParser.plain(words))
            }
          }
        }
      }
    }
  }
}

@Composable
private fun Act(icon: ImageVector, label: String, tint: Color = lume.faint, onClick: () -> Unit) {
  IconButton(onClick, Modifier.size(42.dp)) { Icon(icon, label, Modifier.size(17.dp), tint = tint) }
}

/** The system share sheet for a message's words, to send them on to another app. */
internal fun shareText(context: android.content.Context, text: String) {
  val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, ChatShare.capped(text))
  context.startActivity(android.content.Intent.createChooser(send, null))
}

/** A message the list just scrolled to (a tapped quote's original): a light that fades away. */
@Composable
internal fun Flash(on: Boolean, content: @Composable () -> Unit) {
  val tint by animateColorAsState(if (on) lume.rod.copy(alpha = 0.2f) else Color.Transparent, tween(if (on) 150 else 900), label = "flash")
  // A background, not a clip: a clip would cut off the row while it is dragged aside to reply.
  Box(Modifier.drawBehind { if (tint.alpha > 0f) drawRect(Brush.horizontalGradient(listOf(tint, tint.copy(alpha = tint.alpha * .25f))), size = Size(size.width, size.height)) }) { content() }
}

/** A quoted message: who wrote it in their colour, and its first [lines] lines. */
@Composable
internal fun QuoteBlock(q: ReplyQuote, agentName: String, color: Color, modifier: Modifier = Modifier, lines: Int = 2, onClick: (() -> Unit)? = null) {
  val accent = if (q.fromAgent) lume.agent else lume.you
  Column(
    modifier.clip(RoundedCornerShape(8.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
      .background(accent.copy(alpha = 0.10f))
      .drawBehind { drawRect(accent, size = Size(2.5.dp.toPx(), size.height)) }
      .padding(start = 12.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
  ) {
    Text(if (q.fromAgent) agentName else stringResource(R.string.chat_quote_you), style = MaterialTheme.typography.labelMedium, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(remember(q.text) { MarkdownParser.plain(q.text) }, style = MaterialTheme.typography.bodySmall, color = color.copy(alpha = 0.85f), maxLines = lines, overflow = TextOverflow.Ellipsis)
  }
}

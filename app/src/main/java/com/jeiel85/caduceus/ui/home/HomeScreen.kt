package com.jeiel85.caduceus.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.ui.Overview
import com.jeiel85.caduceus.ui.components.pressScale
import com.jeiel85.caduceus.ui.components.rememberHaptics
import com.jeiel85.caduceus.ui.components.statusLabel
import com.jeiel85.caduceus.ui.kit.Fact
import com.jeiel85.caduceus.ui.kit.LightButton
import com.jeiel85.caduceus.ui.kit.OnRail
import com.jeiel85.caduceus.ui.kit.PartTitle
import com.jeiel85.caduceus.ui.kit.Tone
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.staff.AgentState
import com.jeiel85.caduceus.ui.staff.Mood
import com.jeiel85.caduceus.ui.staff.RailEdge
import com.jeiel85.caduceus.ui.staff.RailX
import com.jeiel85.caduceus.ui.staff.Staff
import com.jeiel85.caduceus.ui.theme.lume
import kotlin.math.PI
import kotlin.math.sin

/** Why the server could not be reached, in words, and what can be done about it. */
data class Trouble(val why: String, val needsSignIn: Boolean, val onRetry: () -> Unit, val onEdit: () -> Unit)

/**
 * The server at a glance: the staff acting out its state, the same said in words, and below it, hanging
 * on the staff's line, what waits for the user and the agents that live there.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
  agent: AgentState,
  serverName: String,
  version: String?,
  overview: Overview,
  onRefresh: () -> Unit,
  onNewChat: (Profile) -> Unit,
  onOpenBot: (Profile) -> Unit,
  onOpenCron: () -> Unit,
  trouble: Trouble? = null,
  tasksRunning: Int = 0,
  pendingPairings: Int = 0,
  onOpenPairing: () -> Unit = {},
  tasksWaiting: Int = 0,
  onOpenTasks: () -> Unit = {},
) {
  val c = lume; val haptics = rememberHaptics()
  val failing = overview.cron.count { it.lastStatus == "error" || it.lastStatus == "failed" || !it.lastError.isNullOrEmpty() }
  PullToRefreshBox(isRefreshing = overview.loading && overview.status != null, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
      // On a low screen (a phone on its side) the staff leaves room for the words under it.
      // With something waiting, or with large letters, it gives way too: the first thing that waits is on the first screen.
      val waits = pendingPairings + tasksWaiting + failing > 0
      val share = (if (waits) .48f else .56f) / (1f + (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f) * .5f)
      val stage = (maxWidth * .98f).coerceAtMost(440.dp).coerceAtMost(maxHeight * share).coerceAtLeast(180.dp)
      LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
        item("staff") { Staff(agent, Modifier.fillMaxWidth().height(stage)) }
        item("bend") { Bend(agent, 52.dp) }
        item("said") {
          OnLine {
            Column(Modifier.padding(end = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              if (serverName.isNotEmpty()) Text(serverName, style = MaterialTheme.typography.labelLarge, color = c.rod, maxLines = 1, overflow = TextOverflow.Ellipsis)
              Words(headline(agent, trouble, overview, tasksRunning), style = MaterialTheme.typography.headlineLarge, title = true)
              val facts = listOfNotNull(
                version?.takeIf { trouble == null }?.let { stringResource(R.string.hermes_version, it) },
                overview.status?.takeIf { trouble == null }?.let { st -> if (st.gatewayRunning) stringResource(R.string.home_gateway_running) else stringResource(R.string.home_gateway_stopped, statusLabel(st.gatewayState)) },
              ).joinToString(" · ")
              if (facts.isNotEmpty()) Words(facts, style = MaterialTheme.typography.bodyMedium, color = c.soft)
              trouble?.let { t ->
                Words(t.why, style = MaterialTheme.typography.bodyMedium, color = c.soft)
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  if (t.needsSignIn) LightButton(stringResource(R.string.action_sign_in), t.onEdit)
                  else {
                    LightButton(stringResource(R.string.action_retry), { haptics.tick(); t.onRetry() })
                    LightButton(stringResource(R.string.connect_edit_title), t.onEdit, tone = Tone.QUIET)
                  }
                }
              }
              overview.error?.takeIf { trouble == null }?.let { Words(stringResource(R.string.error_load, it), style = MaterialTheme.typography.bodySmall, color = c.bad) }
            }
          }
        }
        if (trouble != null || agent.mood == Mood.LINK) { item("end") { LineEnd() }; return@LazyColumn }

        if (waits) {
          item("waits") { OnLine { PartTitle(stringResource(R.string.home_waiting)) } }
          if (tasksWaiting > 0) item("tasks") { WaitRow(pluralStringResource(R.plurals.home_tasks, tasksWaiting, tasksWaiting), c.gate) { haptics.tick(); onOpenTasks() } }
          if (pendingPairings > 0) item("pairing") { WaitRow(pluralStringResource(R.plurals.home_pairing, pendingPairings, pendingPairings), c.gate) { haptics.tick(); onOpenPairing() } }
          if (failing > 0) item("failing") { WaitRow(pluralStringResource(R.plurals.home_cron_failed, failing, failing), c.bad) { haptics.tick(); onOpenCron() } }
        }
        if (overview.profiles.isNotEmpty()) item("agents") { OnLine { PartTitle(stringResource(R.string.home_profiles)) } }
        items(overview.profiles, key = { "p-" + it.name }) { p -> AgentRow(p, { haptics.tick(); onOpenBot(p) }) { haptics.confirm(); onNewChat(p) } }
        if (overview.cron.isNotEmpty()) item("cron") {
          val active = overview.cron.count { it.enabled && !it.paused }
          OnLine {
            Column(Modifier.fillMaxWidth().padding(end = 12.dp)) {
              PartTitle(stringResource(R.string.home_cron_summary))
              PlainRow(stringResource(R.string.home_cron_counts_short, active, overview.cron.size - active)) { haptics.tick(); onOpenCron() }
            }
          }
        }
        overview.status?.platforms?.takeIf { it.isNotEmpty() }?.let { platforms ->
          item("platforms") {
            OnLine {
              Column(Modifier.padding(end = 20.dp)) {
                PartTitle(stringResource(R.string.home_platforms))
                FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  platforms.forEach { Fact("${it.name} · ${statusLabel(it.state)}", when { it.needsAttention -> c.gate; it.state == "connected" -> c.agent; else -> c.faint }) }
                }
              }
            }
          }
        }
        item("end") { LineEnd() }
      }
    }
  }
}

/** The state in one sentence. It says no more than the server did. */
@Composable
private fun headline(agent: AgentState, trouble: Trouble?, overview: Overview, running: Int): String = when {
  trouble != null -> stringResource(R.string.home_said_down)
  agent.mood == Mood.LINK -> stringResource(R.string.home_said_linking)
  overview.status == null -> stringResource(R.string.home_said_unknown)
  !overview.status.gatewayRunning -> stringResource(R.string.home_said_stopped)
  running > 0 -> pluralStringResource(R.plurals.home_said_working, running, running)
  else -> stringResource(R.string.home_said_linked)
}

/** The line that runs from the foot of the staff down the left edge, behind everything on this page. */
@Composable
private fun OnLine(content: @Composable () -> Unit) {
  val c = lume
  Box(Modifier.fillMaxWidth().drawBehind { drawLine(c.rod.copy(alpha = .5f), Offset(RailX.toPx(), 0f), Offset(RailX.toPx(), size.height), 1.5.dp.toPx()) }.padding(start = RailEdge)) { content() }
}

@Composable
private fun LineEnd() {
  val c = lume
  Box(Modifier.fillMaxWidth().height(44.dp).drawBehind { drawLine(Brush.verticalGradient(listOf(c.rod.copy(alpha = .5f), Color.Transparent)), Offset(RailX.toPx(), 0f), Offset(RailX.toPx(), size.height), 1.5.dp.toPx()) })
}

/** Where the staff's foot bends over to the left edge and becomes that line. */
@Composable
private fun Bend(agent: AgentState, height: Dp) {
  val c = lume; val dim = agent.mood == Mood.LOST || agent.mood == Mood.UNKNOWN
  Canvas(Modifier.fillMaxWidth().height(height)) {
    val x = RailX.toPx(); val mid = size.width / 2; val h = size.height
    val path = Path().apply { moveTo(mid, 0f); cubicTo(mid, h * .62f, x, h * .30f, x, h) }
    val ink = Brush.horizontalGradient(listOf(c.rod.copy(alpha = .5f), c.rod.copy(alpha = if (c.dark) .28f else .4f), c.rod.copy(alpha = 0f)), x, mid)
    drawPath(path, ink, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
    if (dim) return@Canvas
    // The two streams follow it, closing in on the line as they go.
    val along = PathMeasure().apply { setPath(path, false) }; val len = along.length
    for (s in 0..1) {
      val p = Path(); var d = 0f; var first = true
      while (d <= len) {
        val at = along.getPosition(d); val tan = along.getTangent(d); val k = d / len
        val off = sin(k * 5.5f * PI.toFloat() + s * PI.toFloat()) * 7.dp.toPx() * (1f - k)
        val q = Offset(at.x - tan.y * off, at.y + tan.x * off); if (first) { p.moveTo(q.x, q.y); first = false } else p.lineTo(q.x, q.y)
        d += 4.dp.toPx()
      }
      val tone = if (s == 0) c.you else c.agent
      drawPath(p, Brush.horizontalGradient(listOf(tone.copy(alpha = .15f), tone.copy(alpha = .75f), tone.copy(alpha = 0f)), x, mid), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
    }
  }
}

/** Something that stands still until the user looks at it. */
@Composable
private fun WaitRow(text: String, ink: Color, onClick: () -> Unit) {
  val c = lume; val src = remember { MutableInteractionSource() }
  Box(Modifier.fillMaxWidth().drawBehind { drawLine(c.rod.copy(alpha = .5f), Offset(RailX.toPx(), 0f), Offset(RailX.toPx(), size.height), 1.5.dp.toPx()); drawLine(ink, Offset(RailX.toPx(), 32.dp.toPx()), Offset(RailEdge.toPx(), 32.dp.toPx()), 1.5.dp.toPx()) }) {
    OnRail(ink, at = 32.dp, size = 11.dp) {
      Row(
        Modifier.fillMaxWidth().padding(end = 16.dp, top = 4.dp, bottom = 4.dp).pressScale(src, .98f).clip(RoundedCornerShape(18.dp)).background(if (ink == c.bad) c.badWash else c.gateWash)
          .clickable(src, LocalIndication.current, role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Words(text, Modifier.weight(1f), MaterialTheme.typography.titleSmall)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = ink)
      }
    }
  }
}

@Composable
private fun PlainRow(text: String, onClick: () -> Unit) {
  Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Words(text, Modifier.weight(1f), MaterialTheme.typography.bodyLarge)
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = lume.faint)
  }
}

/** An agent of this server. Pressing it goes on with its conversation; the plus starts a new one. */
@Composable
private fun AgentRow(p: Profile, onOpen: () -> Unit, onNew: () -> Unit) {
  val c = lume; val src = remember { MutableInteractionSource() }
  OnLine {
    Row(Modifier.fillMaxWidth().padding(end = 12.dp).heightIn(min = 76.dp), verticalAlignment = Alignment.CenterVertically) {
      Row(Modifier.weight(1f).pressScale(src, .98f).clip(RoundedCornerShape(18.dp)).clickable(src, LocalIndication.current, role = Role.Button, onClick = onOpen).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        BotAvatar(p, 46.dp)
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.label, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            // The id beside the bot's name, except "default", which says so in words.
            if (p.isDefault) Text(stringResource(R.string.home_default), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall, color = c.rod, maxLines = 1)
            else if (p.label != p.name) Text(p.name, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall, color = c.faint, maxLines = 1)
          }
          Text(listOfNotNull(p.model.ifEmpty { null }, pluralStringResource(R.plurals.home_skills, p.skillCount, p.skillCount)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
          if (p.description.isNotEmpty()) Words(p.description, style = MaterialTheme.typography.bodySmall, color = c.faint, maxLines = 2)
        }
      }
      Spacer(Modifier.size(8.dp))
      Box(Modifier.size(48.dp).clip(CircleShape).background(c.youWash).clickable(role = Role.Button, onClick = onNew), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, stringResource(R.string.home_new_chat) + ", " + p.label, tint = c.you) }
    }
  }
}

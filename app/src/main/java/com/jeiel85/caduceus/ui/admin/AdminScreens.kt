package com.jeiel85.caduceus.ui.admin

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.McpServer
import com.jeiel85.caduceus.data.model.PairedUser
import com.jeiel85.caduceus.data.model.Pairing
import com.jeiel85.caduceus.data.model.PairingRequest
import com.jeiel85.caduceus.data.model.Platform
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.Skill
import com.jeiel85.caduceus.data.model.SystemStats
import com.jeiel85.caduceus.data.model.UpdateInfo
import com.jeiel85.caduceus.data.model.Usage
import com.jeiel85.caduceus.ui.components.CountUpText
import com.jeiel85.caduceus.ui.components.pressScale
import com.jeiel85.caduceus.ui.components.rememberHaptics
import com.jeiel85.caduceus.ui.components.statusLabel
import com.jeiel85.caduceus.ui.kit.Field
import com.jeiel85.caduceus.ui.kit.LightButton
import com.jeiel85.caduceus.ui.kit.LightSwitch
import com.jeiel85.caduceus.ui.kit.Note
import com.jeiel85.caduceus.ui.kit.OnRail
import com.jeiel85.caduceus.ui.kit.PartTitle
import com.jeiel85.caduceus.ui.kit.Pick
import com.jeiel85.caduceus.ui.kit.Plate
import com.jeiel85.caduceus.ui.kit.TextAction
import com.jeiel85.caduceus.ui.kit.Thread
import com.jeiel85.caduceus.ui.kit.Tone
import com.jeiel85.caduceus.ui.kit.TopLine
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.staff.AgentState
import com.jeiel85.caduceus.ui.staff.Mood
import com.jeiel85.caduceus.ui.staff.Rail
import com.jeiel85.caduceus.ui.staff.RailEdge
import com.jeiel85.caduceus.ui.staff.StaffMark
import com.jeiel85.caduceus.ui.theme.Mono
import com.jeiel85.caduceus.ui.theme.lume
import java.text.NumberFormat
import java.util.Locale

enum class AdminPage { USAGE, SYSTEM, MESSAGING, SKILLS, MCP, LOGS, SETTINGS }

/** The Manage tab: what can be looked after on the server, and the app's own settings. */
@Composable
fun ManageScreen(pendingPairings: Int, onOpen: (AdminPage) -> Unit) {
  Box(Modifier.fillMaxSize()) {
    Rail()
    LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
      item { Entry(Icons.Filled.Forum, R.string.manage_messaging, R.string.manage_messaging_desc, pendingPairings) { onOpen(AdminPage.MESSAGING) } }
      item { Entry(Icons.Filled.Insights, R.string.manage_usage, R.string.manage_usage_desc) { onOpen(AdminPage.USAGE) } }
      item { Entry(Icons.Filled.Memory, R.string.manage_system, R.string.manage_system_desc) { onOpen(AdminPage.SYSTEM) } }
      item { Entry(Icons.Filled.Psychology, R.string.manage_skills, R.string.manage_skills_desc) { onOpen(AdminPage.SKILLS) } }
      item { Entry(Icons.Filled.Extension, R.string.manage_mcp, R.string.manage_mcp_desc) { onOpen(AdminPage.MCP) } }
      item { Entry(Icons.AutoMirrored.Filled.ReceiptLong, R.string.manage_logs, R.string.manage_logs_desc) { onOpen(AdminPage.LOGS) } }
      item { Words(stringResource(R.string.manage_desktop_only), Modifier.padding(start = RailEdge, end = 20.dp, top = 6.dp, bottom = 14.dp), MaterialTheme.typography.bodySmall, lume.faint) }
      item { Entry(Icons.Filled.Settings, R.string.manage_settings, R.string.manage_settings_desc, own = true) { onOpen(AdminPage.SETTINGS) } }
    }
  }
}

@Composable
private fun Entry(icon: ImageVector, title: Int, desc: Int, waiting: Int = 0, own: Boolean = false, onClick: () -> Unit) {
  val src = remember { MutableInteractionSource() }; val haptics = rememberHaptics(); val c = lume
  OnRail(if (waiting > 0) c.gate else if (own) c.you else c.rod, at = 38.dp, hollow = waiting == 0, size = if (waiting > 0) 11.dp else 9.dp) {
    Row(
      Modifier.fillMaxWidth().pressScale(src, .985f).clip(RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp)).clickable(src, LocalIndication.current, role = Role.Button) { haptics.tick(); onClick() }.heightIn(min = 76.dp).padding(end = 14.dp, top = 10.dp, bottom = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(icon, null, Modifier.size(24.dp), tint = c.soft)
      Spacer(Modifier.size(16.dp))
      Column(Modifier.weight(1f)) {
        Words(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Words(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = c.soft)
        if (waiting > 0) Words(pluralStringResource(R.plurals.home_pairing, waiting, waiting), Modifier.padding(top = 2.dp), MaterialTheme.typography.labelMedium, c.gate)
      }
      Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.faint)
    }
  }
}

/** Shared frame for a management page: back, title, refresh, pull-to-refresh, error/loading states. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminFrame(title: String, loading: Boolean, error: String?, onBack: () -> Unit, onRefresh: (() -> Unit)?, content: @Composable () -> Unit) {
  Column(Modifier.fillMaxSize().background(lume.ground)) {
    TopLine(title, onBack = onBack) { if (onRefresh != null) IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, stringResource(R.string.action_refresh), tint = lume.ink) } }
    // Above the page, so it covers nothing of it.
    error?.let {
      Text(
        if (it == "offline") stringResource(R.string.error_offline) else stringResource(R.string.error_load, it),
        Modifier.fillMaxWidth().padding(bottom = 10.dp).background(lume.badWash).padding(horizontal = 20.dp, vertical = 12.dp), color = lume.ink, style = MaterialTheme.typography.bodyMedium,
      )
    }
    Box(Modifier.weight(1f).fillMaxWidth()) {
      if (onRefresh != null) PullToRefreshBox(isRefreshing = loading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) { content() }
      else content()
    }
  }
}

private val nf: NumberFormat get() = NumberFormat.getInstance()
private fun compact(n: Long): String = when {
  n >= 1_000_000 -> String.format(Locale.getDefault(), "%.1fM", n / 1_000_000.0)
  n >= 10_000 -> String.format(Locale.getDefault(), "%.1fK", n / 1_000.0)
  else -> nf.format(n)
}
private fun money(v: Double) = String.format(Locale.US, "$%.2f", v)
private fun gib(b: Long) = String.format(Locale.getDefault(), "%.1f GB", b / 1_073_741_824.0)
private val SIDE = 20.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UsageContent(usage: Usage?, days: Int, onDays: (Int) -> Unit) {
  val c = lume
  LazyColumn(contentPadding = PaddingValues(start = SIDE, end = SIDE, top = 6.dp, bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
    item { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { listOf(1, 7, 30).forEach { d -> Pick(pluralStringResource(R.plurals.usage_days, d, d), days == d, { onDays(d) }) } } }
    val u = usage ?: return@LazyColumn
    item {
      Column(Modifier.padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Words(stringResource(R.string.usage_cost), style = MaterialTheme.typography.titleSmall, color = c.soft)
        CountUpText(u.totals.estimatedCost, ::money, MaterialTheme.typography.displayMedium, c.ink)
        FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Stat(stringResource(R.string.usage_tokens), compact(u.totals.inputTokens + u.totals.outputTokens + u.totals.cacheReadTokens))
          Stat(stringResource(R.string.usage_sessions), nf.format(u.totals.sessions))
          Stat(stringResource(R.string.usage_calls), nf.format(u.totals.apiCalls))
        }
      }
    }
    if (u.daily.isEmpty() && u.models.isEmpty()) {
      item { Note(stringResource(R.string.usage_empty), null, mark = { StaffMark(AgentState(Mood.REST), 64.dp) }) }
      return@LazyColumn
    }
    if (u.daily.size > 1) item {
      val max = (u.daily.maxOfOrNull { it.tokens } ?: 1L).coerceAtLeast(1L)
      val shown = u.daily.takeLast(30)
      var selected by remember(u) { mutableStateOf<Int?>(null) }
      val grow = remember(u) { Animatable(0f) }
      LaunchedEffect(u) { grow.animateTo(1f, tween(700)) }
      val haptics = rememberHaptics()
      PartTitle(stringResource(R.string.usage_daily), Modifier.padding(top = 8.dp))
      Text(
        selected?.let { i -> shown[i].let { "${it.day} · ${compact(it.tokens)} · ${money(it.cost)}" } } ?: stringResource(R.string.usage_tap_hint),
        style = MaterialTheme.typography.bodyMedium, color = if (selected != null) c.ink else c.faint,
      )
      // Each day is a thread of light as long as its tokens, with its bead on top.
      Row(Modifier.fillMaxWidth().height(150.dp).padding(top = 14.dp).drawBehind { drawLine(c.hair, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }, verticalAlignment = Alignment.Bottom) {
        shown.forEachIndexed { i, d ->
          val part = (d.tokens.toFloat() / max).coerceIn(.02f, 1f) * grow.value; val on = selected == i
          val said = "${d.day}, ${compact(d.tokens)}, ${money(d.cost)}"
          Box(
            Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = said) { haptics.tick(); selected = if (selected == i) null else i }.semantics { contentDescription = said }.drawBehind {
              val x = size.width / 2; val top = size.height - (size.height - 12.dp.toPx()) * part; val w = (size.width * .34f).coerceIn(2.dp.toPx(), 7.dp.toPx()); val ink = if (on) c.agent else c.you
              drawLine(Brush.verticalGradient(listOf(ink, ink.copy(alpha = .12f)), top, size.height), Offset(x, top), Offset(x, size.height), w)
              if (c.dark) drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .5f), Color.Transparent), Offset(x, top), w * 2.4f), w * 2.4f, Offset(x, top))
              drawCircle(ink, w * .9f, Offset(x, top)); drawCircle(Color.White.copy(alpha = .6f), w * .32f, Offset(x, top))
            },
          )
        }
      }
      Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(u.daily.first().day.takeLast(5), style = MaterialTheme.typography.labelSmall, color = c.soft)
        Text(u.daily.last().day.takeLast(5), style = MaterialTheme.typography.labelSmall, color = c.soft)
      }
    }
    if (u.models.isNotEmpty()) item { PartTitle(stringResource(R.string.usage_by_model), Modifier.padding(top = 8.dp)) }
    items(u.models, key = { "m-" + it.model }) { m ->
      val share = if (u.totals.estimatedCost > 0) (m.cost / u.totals.estimatedCost).toFloat() else 0f
      Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(m.model, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${compact(m.tokens)} · ${stringResource(R.string.usage_sessions)} ${m.sessions}", style = MaterialTheme.typography.bodySmall, color = c.soft)
          }
          Text(money(m.cost), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium, color = c.ink)
        }
        Thread(share, c.you)
      }
    }
  }
}

@Composable
private fun Stat(label: String, value: String) {
  Column {
    Text(value, style = MaterialTheme.typography.titleLarge, color = lume.ink)
    Words(label, style = MaterialTheme.typography.labelMedium, color = lume.soft)
  }
}

@Composable
fun SystemContent(data: Pair<SystemStats, UpdateInfo?>?, onRestart: () -> Unit) {
  var confirm by remember { mutableStateOf(false) }
  LazyColumn(contentPadding = PaddingValues(start = SIDE, end = SIDE, top = 6.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxSize()) {
    val (s, upd) = data ?: return@LazyColumn
    item { Meter(stringResource(R.string.sys_cpu), s.cpuPercent / 100.0, "${s.cpuPercent.toInt()}% · ${stringResource(R.string.sys_cores, s.cpuCount)}") }
    item { Meter(stringResource(R.string.sys_memory), ratio(s.memUsed, s.memTotal), "${gib(s.memUsed)} / ${gib(s.memTotal)}") }
    item { Meter(stringResource(R.string.sys_disk), ratio(s.diskUsed, s.diskTotal), "${gib(s.diskUsed)} / ${gib(s.diskTotal)}") }
    item {
      Plate(Modifier.padding(top = 8.dp)) {
        KV(stringResource(R.string.sys_uptime), stringResource(R.string.sys_uptime_value, (s.uptimeSeconds / 86_400).toInt(), ((s.uptimeSeconds % 86_400) / 3600).toInt()))
        KV(stringResource(R.string.sys_host), "${s.os} · ${s.arch}")
        KV("Hermes", "v${s.hermesVersion}")
        upd?.let {
          KV(stringResource(R.string.sys_update), stringResource(if (it.updateAvailable) R.string.sys_update_avail else R.string.sys_update_none))
          if (it.message.isNotBlank()) Text(it.message, style = MaterialTheme.typography.bodySmall, color = lume.soft)
        }
      }
    }
    item { LightButton(stringResource(R.string.sys_restart), { confirm = true }, Modifier.fillMaxWidth().padding(top = 4.dp), Tone.QUIET, Icons.Filled.Refresh) }
  }
  if (confirm) ConfirmDialog(stringResource(R.string.sys_restart_confirm), stringResource(R.string.sys_restart), { confirm = false }) { confirm = false; onRestart() }
}

private fun ratio(a: Long, b: Long) = if (b > 0) a.toDouble() / b else 0.0

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Meter(label: String, value: Double, detail: String) {
  val c = lume
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      Words(label, Modifier.padding(end = 12.dp), MaterialTheme.typography.titleMedium)
      Text(detail, style = MaterialTheme.typography.bodyMedium, color = if (value > .9) c.bad else c.soft)
    }
    Thread(value.toFloat(), if (value > 0.9) c.bad else c.agent)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KV(k: String, v: String) {
  FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Words(k, Modifier.padding(end = 16.dp), MaterialTheme.typography.bodyMedium, lume.soft)
    Text(v, style = MaterialTheme.typography.bodyMedium, color = lume.ink)
  }
}

/** A list with nothing in it, said in place. */
@Composable
private fun Nothing(text: String) { Words(text, Modifier.padding(start = RailEdge, end = 20.dp, top = 4.dp, bottom = 8.dp), MaterialTheme.typography.bodyMedium, lume.soft) }

private val onRail = Modifier.padding(start = RailEdge, end = 20.dp)

@Composable
fun MessagingContent(platforms: List<Platform>?, pairing: Pairing?, onApprove: (PairingRequest) -> Unit, onRevoke: (PairedUser) -> Unit) {
  var revoke by remember { mutableStateOf<PairedUser?>(null) }; val c = lume; val haptics = rememberHaptics()
  Box(Modifier.fillMaxSize()) {
    Rail()
    LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
      item { PartTitle(stringResource(R.string.msg_pending), onRail) }
      val pending = pairing?.pending.orEmpty()
      if (pairing != null && pending.isEmpty()) item { Nothing(stringResource(R.string.msg_pending_empty)) }
      items(pending, key = { "p-" + it.platform + it.requestId }) { r ->
        OnRail(c.gate, at = 30.dp, size = 11.dp) {
          Column(Modifier.fillMaxWidth().padding(end = 16.dp, top = 4.dp, bottom = 4.dp).clip(RoundedCornerShape(18.dp)).background(c.gateWash).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
              Text(r.userName.ifEmpty { r.userId }, style = MaterialTheme.typography.titleMedium, color = c.ink)
              Text("${r.platform} · ${r.userId} · ${stringResource(R.string.msg_age, r.ageMinutes)}", style = MaterialTheme.typography.bodySmall, color = c.soft)
            }
            LightButton(stringResource(R.string.msg_approve), { haptics.confirm(); onApprove(r) }, Modifier.fillMaxWidth(), Tone.GATE, height = 48.dp)
          }
        }
      }
      item { PartTitle(stringResource(R.string.msg_platforms), onRail) }
      items(platforms.orEmpty(), key = { "pl-" + it.id }) { p ->
        val off = !p.configured || !p.enabled
        val ink = if (off) c.faint else if (p.errorMessage != null) c.bad else if (p.state == "connected") c.agent else c.gate
        OnRail(ink, at = 26.dp, hollow = off) {
          Column(Modifier.fillMaxWidth().padding(end = 20.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = if (off) c.soft else c.ink)
              Text(if (!p.configured) stringResource(R.string.msg_not_configured) else if (!p.enabled) stringResource(R.string.msg_disabled) else statusLabel(p.state), style = MaterialTheme.typography.labelMedium, color = if (off) c.soft else ink)
            }
            p.errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.bad) }
          }
        }
      }
      item { PartTitle(stringResource(R.string.msg_approved), onRail) }
      val approved = pairing?.approved.orEmpty()
      if (pairing != null && approved.isEmpty()) item { Nothing(stringResource(R.string.msg_approved_empty)) }
      items(approved, key = { "a-" + it.platform + it.userId }) { u ->
        OnRail(c.you, at = 30.dp) {
          Row(Modifier.fillMaxWidth().padding(end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
              Text(u.userName.ifEmpty { u.userId }, style = MaterialTheme.typography.titleMedium, color = c.ink)
              Text("${u.platform} · ${u.userId}", style = MaterialTheme.typography.bodySmall, color = c.soft)
            }
            TextAction(stringResource(R.string.msg_revoke), { revoke = u }, color = c.bad)
          }
        }
      }
    }
  }
  revoke?.let { u ->
    ConfirmDialog(stringResource(R.string.msg_revoke_confirm, u.userName.ifEmpty { u.userId }, u.platform), stringResource(R.string.msg_revoke), { revoke = null }) { revoke = null; onRevoke(u) }
  }
}

/** Something on the server that is on or off. The whole row turns it. */
@Composable
private fun Toggle(title: String, lines: @Composable () -> Unit, on: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
  val haptics = rememberHaptics(); val c = lume
  OnRail(if (on) c.agent else c.faint, at = 26.dp, hollow = !on) {
    Row(Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Switch) { haptics.tick(); onChange(it) }.padding(end = 20.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { Text(title, style = MaterialTheme.typography.titleMedium, color = if (on) c.ink else c.soft); lines() }
      Spacer(Modifier.size(14.dp)); LightSwitch(on, enabled = enabled)
    }
  }
}

@Composable
fun SkillsContent(skills: List<Skill>?, profiles: List<Profile>, profile: String?, onProfile: (String?) -> Unit, onToggle: (Skill, Boolean) -> Unit) {
  var query by remember { mutableStateOf("") }; val c = lume
  Box(Modifier.fillMaxSize()) {
    LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
      if (profiles.size > 1) item {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(profiles, key = { it.name }) { p -> Pick(p.label, (profile ?: profiles.firstOrNull { it.isDefault }?.name) == p.name, { onProfile(p.name) }) }
        }
      }
      item { Field(query, { query = it }, stringResource(R.string.skills_search), Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
      item { Words(stringResource(R.string.skills_note), Modifier.padding(horizontal = 20.dp, vertical = 6.dp), MaterialTheme.typography.bodySmall, c.soft) }
      val list = skills.orEmpty().filter { query.isBlank() || it.name.contains(query, true) || it.description.contains(query, true) }
        .sortedWith(compareByDescending<Skill> { it.enabled }.thenByDescending { it.usage }.thenBy { it.name })
      if (skills != null && list.isEmpty()) item { Words(stringResource(R.string.skills_empty), Modifier.padding(20.dp), MaterialTheme.typography.bodyMedium, c.soft) }
      items(list, key = { it.name }) { s ->
        Toggle(s.name, {
          if (s.description.isNotEmpty()) Text(s.description, style = MaterialTheme.typography.bodySmall, color = c.soft, maxLines = 2, overflow = TextOverflow.Ellipsis)
          val meta = listOfNotNull(s.category.ifEmpty { null }, if (s.usage > 0) stringResource(R.string.skills_uses, s.usage) else null, if (s.locked) stringResource(R.string.skills_locked) else null)
          if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = c.faint)
        }, s.enabled, !s.locked) { onToggle(s, it) }
      }
    }
  }
}

@Composable
fun McpContent(servers: List<McpServer>?, onToggle: (McpServer, Boolean) -> Unit) {
  LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
    if (servers != null && servers.isEmpty()) item { Note(stringResource(R.string.mcp_empty), null, mark = { StaffMark(AgentState(Mood.REST), 64.dp) }) }
    items(servers.orEmpty(), key = { it.name }) { s ->
      Toggle(s.name, { Text("${s.transport} · ${s.detail}", style = Mono.copy(color = lume.soft), maxLines = 2, overflow = TextOverflow.Ellipsis) }, s.enabled, true) { onToggle(s, it) }
    }
  }
}

@Composable
fun LogsContent(lines: List<String>?, file: String, level: String?, onFile: (String) -> Unit, onLevel: (String?) -> Unit) {
  val c = lume
  Column(Modifier.fillMaxSize()) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      listOf("agent" to R.string.logs_agent, "errors" to R.string.logs_errors, "gateway" to R.string.logs_gateway).forEach { (f, label) -> Pick(stringResource(label), file == f, { onFile(f) }) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      listOf(null, "WARNING", "ERROR").forEach { l -> Pick(l ?: stringResource(R.string.logs_all), level == l, { onLevel(l) }) }
    }
    val shown = lines.orEmpty().asReversed()
    if (lines != null && shown.isEmpty()) Words(stringResource(R.string.logs_empty), Modifier.padding(24.dp), MaterialTheme.typography.bodyMedium, c.soft)
    else SelectionContainer(Modifier.weight(1f).fillMaxWidth()) {
      LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 16.dp, top = 6.dp, bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
        items(shown.size) { i ->
          val line = shown[i]
          val color = when {
            " ERROR " in line || " CRITICAL " in line -> c.bad
            " WARNING " in line -> c.gate
            else -> c.soft
          }
          Text(line, style = Mono.copy(color = color, fontSize = Mono.fontSize * 0.9f), modifier = Modifier.padding(vertical = 4.dp))
        }
      }
    }
  }
}

@Composable
fun ConfirmDialog(text: String, confirmLabel: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = com.jeiel85.caduceus.ui.kit.Ask(text, confirmLabel, onDismiss, bad = true, onYes = onConfirm)

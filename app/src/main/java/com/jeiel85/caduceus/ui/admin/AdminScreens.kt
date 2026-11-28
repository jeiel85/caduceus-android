package com.jeiel85.caduceus.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.McpServer
import com.jeiel85.caduceus.data.model.PairedUser
import com.jeiel85.caduceus.data.model.Pairing
import com.jeiel85.caduceus.data.model.Platform
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.Skill
import com.jeiel85.caduceus.data.model.SystemStats
import com.jeiel85.caduceus.data.model.UpdateInfo
import com.jeiel85.caduceus.data.model.Usage
import com.jeiel85.caduceus.ui.components.GlassCard
import com.jeiel85.caduceus.ui.components.CountUpText
import com.jeiel85.caduceus.ui.components.pressScale
import com.jeiel85.caduceus.ui.components.rememberHaptics
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Brush
import com.jeiel85.caduceus.ui.components.Health
import com.jeiel85.caduceus.ui.components.Pill
import com.jeiel85.caduceus.ui.components.SectionTitle
import com.jeiel85.caduceus.ui.components.statusLabel
import com.jeiel85.caduceus.ui.theme.Brand
import com.jeiel85.caduceus.ui.theme.Mono
import java.text.NumberFormat
import java.util.Locale

enum class AdminPage { USAGE, SYSTEM, MESSAGING, SKILLS, MCP, LOGS, SETTINGS }

/** The Manage tab: entry list into each management page. */
@Composable
fun ManageScreen(pendingPairings: Int, onOpen: (AdminPage) -> Unit) {
  LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
    item { Entry(Icons.Filled.Insights, R.string.manage_usage, R.string.manage_usage_desc) { onOpen(AdminPage.USAGE) } }
    item { Entry(Icons.Filled.Memory, R.string.manage_system, R.string.manage_system_desc) { onOpen(AdminPage.SYSTEM) } }
    item { Entry(Icons.Filled.Forum, R.string.manage_messaging, R.string.manage_messaging_desc, badge = pendingPairings) { onOpen(AdminPage.MESSAGING) } }
    item { Entry(Icons.Filled.Psychology, R.string.manage_skills, R.string.manage_skills_desc) { onOpen(AdminPage.SKILLS) } }
    item { Entry(Icons.Filled.Extension, R.string.manage_mcp, R.string.manage_mcp_desc) { onOpen(AdminPage.MCP) } }
    item { Entry(Icons.AutoMirrored.Filled.ReceiptLong, R.string.manage_logs, R.string.manage_logs_desc) { onOpen(AdminPage.LOGS) } }
    item { Entry(Icons.Filled.Settings, R.string.manage_settings, R.string.manage_settings_desc) { onOpen(AdminPage.SETTINGS) } }
    item {
      Text(stringResource(R.string.manage_desktop_only), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
    }
  }
}

@Composable
private fun Entry(icon: ImageVector, title: Int, desc: Int, badge: Int = 0, onClick: () -> Unit) {
  val src = remember { MutableInteractionSource() }
  val haptics = rememberHaptics()
  Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(20.dp),
    modifier = Modifier.fillMaxWidth().pressScale(src).clip(RoundedCornerShape(20.dp)).clickable(src, LocalIndication.current) { haptics.tick(); onClick() }) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
      }
      Spacer(Modifier.size(14.dp))
      Column(Modifier.weight(1f)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      if (badge > 0) { Badge(containerColor = MaterialTheme.colorScheme.error) { Text("$badge") }; Spacer(Modifier.size(8.dp)) }
      Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
    }
  }
}

/** Shared frame for a management page: back, title, refresh, pull-to-refresh, error/loading states. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminFrame(title: String, loading: Boolean, error: String?, onBack: () -> Unit, onRefresh: (() -> Unit)?, content: @Composable () -> Unit) {
  Scaffold(
    topBar = {
      CenterAlignedTopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
        actions = { if (onRefresh != null) IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, stringResource(R.string.action_refresh)) } },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
      )
    },
  ) { pad ->
    Box(Modifier.padding(pad).fillMaxSize()) {
      if (onRefresh != null) PullToRefreshBox(isRefreshing = loading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) { content() }
      else content()
      error?.let {
        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(14.dp),
          modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth()) {
          Text(if (it == "offline") stringResource(R.string.error_offline) else stringResource(R.string.error_load, it),
            Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
        }
      }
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

@Composable
fun UsageContent(usage: Usage?, days: Int, onDays: (Int) -> Unit) {
  LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
    item {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1, 7, 30).forEach { d -> FilterChip(days == d, { onDays(d) }, label = { Text(stringResource(R.string.usage_days, d)) }) }
      }
    }
    val u = usage ?: return@LazyColumn
    item {
      Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brand.heroGradient).padding(20.dp)) {
        Column {
          Text(stringResource(R.string.usage_cost), style = MaterialTheme.typography.labelLarge, color = Brand.Sky)
          CountUpText(u.totals.estimatedCost, ::money, MaterialTheme.typography.displaySmall, Brand.GoldSoft)
          Spacer(Modifier.height(12.dp))
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat(stringResource(R.string.usage_tokens), compact(u.totals.inputTokens + u.totals.outputTokens + u.totals.cacheReadTokens))
            Stat(stringResource(R.string.usage_sessions), nf.format(u.totals.sessions))
            Stat(stringResource(R.string.usage_calls), nf.format(u.totals.apiCalls))
          }
        }
      }
    }
    if (u.daily.isEmpty() && u.models.isEmpty()) {
      item { Text(stringResource(R.string.usage_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
      return@LazyColumn
    }
    if (u.daily.size > 1) item {
      GlassCard {
        Text(stringResource(R.string.usage_daily), style = MaterialTheme.typography.titleSmall)
        val max = (u.daily.maxOfOrNull { it.tokens } ?: 1L).coerceAtLeast(1L)
        val shown = u.daily.takeLast(30)
        var selected by remember(u) { mutableStateOf<Int?>(null) }
        val grow = remember(u) { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(u) { grow.animateTo(1f, androidx.compose.animation.core.tween(700)) }
        val haptics = rememberHaptics()
        Text(selected?.let { i -> shown[i].let { "${it.day} · ${compact(it.tokens)} · ${money(it.cost)}" } } ?: stringResource(R.string.usage_tap_hint),
          style = MaterialTheme.typography.bodySmall, color = if (selected != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
        Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
          shown.forEachIndexed { i, d ->
            val frac = (d.tokens.toFloat() / max).coerceIn(0.03f, 1f) * grow.value
            Box(Modifier.weight(1f).fillMaxHeight(frac.coerceAtLeast(0.02f))
              .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
              .background(if (selected == i) Brush.verticalGradient(listOf(Brand.Serpent, Brand.Sky)) else Brand.goldGradient)
              .clickable { haptics.tick(); selected = if (selected == i) null else i })
          }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(u.daily.first().day.takeLast(5), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
          Text(u.daily.last().day.takeLast(5), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
      }
    }
    if (u.models.isNotEmpty()) item { SectionTitle(stringResource(R.string.usage_by_model)) }
    items(u.models, key = { "m-" + it.model }) { m ->
      val share = if (u.totals.estimatedCost > 0) (m.cost / u.totals.estimatedCost).toFloat() else 0f
      GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(m.model, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${compact(m.tokens)} · ${stringResource(R.string.usage_sessions)} ${m.sessions}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Text(money(m.cost), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        LinearProgressIndicator(progress = { share.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)))
      }
    }
  }
}

@Composable
private fun Stat(label: String, value: String) {
  Column {
    Text(value, style = MaterialTheme.typography.titleLarge, color = Brand.GoldSoft)
    Text(label, style = MaterialTheme.typography.labelMedium, color = Brand.Sky)
  }
}

@Composable
fun SystemContent(data: Pair<SystemStats, UpdateInfo?>?, onRestart: () -> Unit) {
  var confirm by remember { mutableStateOf(false) }
  LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
    val (s, upd) = data ?: return@LazyColumn
    item {
      GlassCard {
        Meter(stringResource(R.string.sys_cpu), s.cpuPercent / 100.0, "${s.cpuPercent.toInt()}% · ${stringResource(R.string.sys_cores, s.cpuCount)}")
        Meter(stringResource(R.string.sys_memory), ratio(s.memUsed, s.memTotal), "${gib(s.memUsed)} / ${gib(s.memTotal)}")
        Meter(stringResource(R.string.sys_disk), ratio(s.diskUsed, s.diskTotal), "${gib(s.diskUsed)} / ${gib(s.diskTotal)}")
      }
    }
    item {
      GlassCard {
        KV(stringResource(R.string.sys_uptime), stringResource(R.string.sys_uptime_value, (s.uptimeSeconds / 86_400).toInt(), ((s.uptimeSeconds % 86_400) / 3600).toInt()))
        KV(stringResource(R.string.sys_host), "${s.os} · ${s.arch}")
        KV("Hermes", "v${s.hermesVersion}")
        upd?.let {
          KV(stringResource(R.string.sys_update), stringResource(if (it.updateAvailable) R.string.sys_update_avail else R.string.sys_update_none))
          if (it.message.isNotBlank()) Text(it.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }
    item {
      OutlinedButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.Refresh, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.sys_restart))
      }
    }
  }
  if (confirm) ConfirmDialog(stringResource(R.string.sys_restart_confirm), stringResource(R.string.sys_restart), { confirm = false }) { confirm = false; onRestart() }
}

private fun ratio(a: Long, b: Long) = if (b > 0) a.toDouble() / b else 0.0

@Composable
private fun Meter(label: String, value: Double, detail: String) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row { Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f)); Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    val anim by androidx.compose.animation.core.animateFloatAsState(value.toFloat().coerceIn(0f, 1f), androidx.compose.animation.core.tween(900), label = "meter")
    LinearProgressIndicator(
      progress = { anim },
      color = if (value > 0.9) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
      modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
    )
  }
}

@Composable
private fun KV(k: String, v: String) {
  Row(Modifier.fillMaxWidth()) {
    Text(k, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(120.dp))
    Text(v, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
  }
}

@Composable
fun MessagingContent(platforms: List<Platform>?, pairing: Pairing?, onApprove: (com.jeiel85.caduceus.data.model.PairingRequest) -> Unit, onRevoke: (PairedUser) -> Unit) {
  var revoke by remember { mutableStateOf<PairedUser?>(null) }
  LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
    item { SectionTitle(stringResource(R.string.msg_pending)) }
    val pending = pairing?.pending.orEmpty()
    if (pairing != null && pending.isEmpty()) item { Text(stringResource(R.string.msg_pending_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp)) }
    items(pending, key = { "p-" + it.platform + it.requestId }) { r ->
      GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(r.userName.ifEmpty { r.userId }, style = MaterialTheme.typography.titleMedium)
            Text("${r.platform} · ${r.userId} · ${stringResource(R.string.msg_age, r.ageMinutes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          val haptics = rememberHaptics()
          Button(onClick = { haptics.confirm(); onApprove(r) }) { Text(stringResource(R.string.msg_approve)) }
        }
      }
    }
    item { SectionTitle(stringResource(R.string.msg_platforms)) }
    items(platforms.orEmpty(), key = { "pl-" + it.id }) { p ->
      GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(p.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
          when {
            !p.configured -> Pill(stringResource(R.string.msg_not_configured), Health.IDLE)
            !p.enabled -> Pill(stringResource(R.string.msg_disabled), Health.IDLE)
            else -> Pill(statusLabel(p.state), if (p.errorMessage != null) Health.BAD else if (p.state == "connected") Health.OK else Health.WARN)
          }
        }
        p.errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
      }
    }
    item { SectionTitle(stringResource(R.string.msg_approved)) }
    val approved = pairing?.approved.orEmpty()
    if (pairing != null && approved.isEmpty()) item { Text(stringResource(R.string.msg_approved_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp)) }
    items(approved, key = { "a-" + it.platform + it.userId }) { u ->
      Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(u.userName.ifEmpty { u.userId }, style = MaterialTheme.typography.titleSmall)
            Text("${u.platform} · ${u.userId}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          TextButton(onClick = { revoke = u }) { Text(stringResource(R.string.msg_revoke), color = MaterialTheme.colorScheme.error) }
        }
      }
    }
  }
  revoke?.let { u ->
    ConfirmDialog(stringResource(R.string.msg_revoke_confirm, u.userName.ifEmpty { u.userId }, u.platform), stringResource(R.string.msg_revoke), { revoke = null }) { revoke = null; onRevoke(u) }
  }
}

@Composable
fun SkillsContent(skills: List<Skill>?, profiles: List<Profile>, profile: String?, onProfile: (String?) -> Unit, onToggle: (Skill, Boolean) -> Unit) {
  var query by remember { mutableStateOf("") }
  LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
    if (profiles.size > 1) item {
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(profiles, key = { it.name }) { p ->
          val selected = (profile ?: profiles.firstOrNull { it.isDefault }?.name) == p.name
          FilterChip(selected, { onProfile(p.name) }, label = { Text(p.name) })
        }
      }
    }
    item {
      OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50),
        leadingIcon = { Icon(Icons.Filled.Search, null) }, placeholder = { Text(stringResource(R.string.skills_search)) })
    }
    item { Text(stringResource(R.string.skills_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp)) }
    val list = skills.orEmpty().filter { query.isBlank() || it.name.contains(query, true) || it.description.contains(query, true) }
      .sortedWith(compareByDescending<Skill> { it.enabled }.thenByDescending { it.usage }.thenBy { it.name })
    if (skills != null && list.isEmpty()) item { Text(stringResource(R.string.skills_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
    items(list, key = { it.name }) { s ->
      Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(s.name, style = MaterialTheme.typography.titleSmall)
            Text(s.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(s.category.ifEmpty { null }, if (s.usage > 0) stringResource(R.string.skills_uses, s.usage) else null, if (s.locked) stringResource(R.string.skills_locked) else null)
            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
          }
          val haptics = rememberHaptics()
          Switch(s.enabled, { haptics.tick(); onToggle(s, it) }, enabled = !s.locked)
        }
      }
    }
  }
}

@Composable
fun McpContent(servers: List<McpServer>?, onToggle: (McpServer, Boolean) -> Unit) {
  LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
    if (servers != null && servers.isEmpty()) item { Text(stringResource(R.string.mcp_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
    items(servers.orEmpty(), key = { it.name }) { s ->
      GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(s.name, style = MaterialTheme.typography.titleMedium)
            Text("${s.transport} · ${s.detail}", style = Mono.copy(color = MaterialTheme.colorScheme.onSurfaceVariant), maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
          val haptics = rememberHaptics()
          Switch(s.enabled, { haptics.tick(); onToggle(s, it) })
        }
      }
    }
  }
}

@Composable
fun LogsContent(lines: List<String>?, file: String, level: String?, onFile: (String) -> Unit, onLevel: (String?) -> Unit) {
  Column(Modifier.fillMaxSize()) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      listOf("agent" to R.string.logs_agent, "errors" to R.string.logs_errors, "gateway" to R.string.logs_gateway).forEach { (f, label) ->
        FilterChip(file == f, { onFile(f) }, label = { Text(stringResource(label)) })
      }
      Spacer(Modifier.width(8.dp))
      listOf(null, "WARNING", "ERROR").forEach { l ->
        FilterChip(level == l, { onLevel(l) }, label = { Text(l ?: stringResource(R.string.logs_all)) })
      }
    }
    val shown = lines.orEmpty().asReversed()
    if (lines != null && shown.isEmpty()) Text(stringResource(R.string.logs_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
    SelectionContainer {
      LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), modifier = Modifier.fillMaxSize()) {
        items(shown.size) { i ->
          val line = shown[i]
          val color = when {
            " ERROR " in line || " CRITICAL " in line -> MaterialTheme.colorScheme.error
            " WARNING " in line -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
          }
          Text(line, style = Mono.copy(color = color, fontSize = Mono.fontSize * 0.85f), modifier = Modifier.padding(vertical = 3.dp))
        }
      }
    }
  }
}

@Composable
fun ConfirmDialog(text: String, confirmLabel: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    text = { Text(text) },
    confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
  )
}


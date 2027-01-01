package com.jeiel85.caduceus.ui.settings

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jeiel85.caduceus.AppLocale
import com.jeiel85.caduceus.BuildConfig
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.push.PushState
import com.jeiel85.caduceus.push.UnifiedPush
import com.jeiel85.caduceus.ui.kit.Ask
import com.jeiel85.caduceus.ui.kit.Bead
import com.jeiel85.caduceus.ui.kit.Field
import com.jeiel85.caduceus.ui.kit.LightButton
import com.jeiel85.caduceus.ui.kit.PartTitle
import com.jeiel85.caduceus.ui.kit.Pick
import com.jeiel85.caduceus.ui.kit.SwitchRow
import com.jeiel85.caduceus.ui.kit.TextAction
import com.jeiel85.caduceus.ui.kit.Tone
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.notify.notificationsAllowed
import com.jeiel85.caduceus.ui.notify.openNotificationSettings
import com.jeiel85.caduceus.ui.notify.rememberNotificationAsk
import com.jeiel85.caduceus.ui.theme.ThemeMode
import com.jeiel85.caduceus.ui.theme.lume
import com.jeiel85.caduceus.update.UpdateSection
import com.jeiel85.caduceus.watch.WatchPrefs

const val SOURCE_URL = "https://github.com/jeiel85/caduceus-android"
const val PRIVACY_URL = "https://jeiel85.github.io/caduceus-android/privacy.html"
/** The licences of the two typefaces the app carries (SIL Open Font License). */
const val FONTS_URL = "https://github.com/jeiel85/caduceus-android/tree/main/design/fonts"

@Composable
fun SettingsScreen(
  servers: List<ServerConfig>,
  activeId: String?,
  theme: ThemeMode,
  onTheme: (ThemeMode) -> Unit,
  language: String,
  onLanguage: (String) -> Unit,
  onSelect: (ServerConfig) -> Unit,
  onEdit: (ServerConfig) -> Unit,
  onDelete: (ServerConfig) -> Unit,
  onAdd: () -> Unit,
  /** The connection check in progress or just done (its dialog). */
  check: com.jeiel85.caduceus.data.CheckResult? = null,
  onCheck: (ServerConfig) -> Unit = {},
  onCheckDismiss: () -> Unit = {},
) {
  val uri = LocalUriHandler.current; val c = lume
  var confirm by remember { mutableStateOf<ServerConfig?>(null) }
  LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), modifier = Modifier.fillMaxSize()) {
    item { PartTitle(stringResource(R.string.settings_servers)) }
    items(servers, key = { it.id }) { s -> ServerRow(s, s.id == activeId, { onSelect(s) }, { onCheck(s) }, { onEdit(s) }) { confirm = s } }
    item { LightButton(stringResource(R.string.settings_add_server), onAdd, Modifier.fillMaxWidth().padding(top = 8.dp), Tone.QUIET, Icons.Filled.Add) }
    item { PartTitle(stringResource(R.string.settings_appearance)) }
    item {
      Picks { ThemeMode.entries.forEach { m -> Pick(stringResource(when (m) { ThemeMode.SYSTEM -> R.string.theme_system; ThemeMode.DARK -> R.string.theme_dark; ThemeMode.LIGHT -> R.string.theme_light }), theme == m, { onTheme(m) }) } }
    }
    item { PartTitle(stringResource(R.string.settings_language)) }
    item {
      Picks { AppLocale.supported.forEach { tag -> Pick(stringResource(when (tag) { "ko" -> R.string.lang_ko; "en" -> R.string.lang_en; else -> R.string.lang_system }), language == tag, { if (language != tag) onLanguage(tag) }) } }
    }
    item { PartTitle(stringResource(R.string.settings_security)) }
    item { com.jeiel85.caduceus.ui.lock.AppLockSetting() }
    item { PartTitle(stringResource(R.string.settings_notifications)) }
    item { Column { NotificationSettings() } }
    item { Column(Modifier.padding(top = 14.dp)) { NtfySettings(servers) } }
    item { Column(Modifier.padding(top = 14.dp)) { AlertLogSettings() } }
    item { PartTitle(stringResource(R.string.settings_about)) }
    item {
      Column {
        Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.CHANNEL), style = MaterialTheme.typography.bodyLarge, color = c.ink)
        UpdateSection()
        TextAction(stringResource(R.string.settings_source), { uri.openUri(SOURCE_URL) }, flush)
        TextAction(stringResource(R.string.settings_privacy), { uri.openUri(PRIVACY_URL) }, flush)
        TextAction(stringResource(R.string.settings_fonts), { uri.openUri(FONTS_URL) }, flush)
        Words(stringResource(R.string.unofficial), Modifier.padding(top = 6.dp), MaterialTheme.typography.labelSmall, c.faint)
      }
    }
  }
  check?.let { ConnectionCheckDialog(it, onCheckDismiss) }
  confirm?.let { s -> Ask(stringResource(R.string.delete_server_confirm, s.name), stringResource(R.string.action_delete), { confirm = null }, bad = true) { onDelete(s); confirm = null } }
}

/** A text button whose words start where the lines above it start. */
private val flush = Modifier.offset(x = (-14).dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Picks(content: @Composable () -> Unit) { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() } }

/** A saved server. Pressing it makes it the one in use. */
@Composable
private fun ServerRow(s: ServerConfig, active: Boolean, onSelect: () -> Unit, onCheck: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
  val c = lume; var menu by remember { mutableStateOf(false) }
  Row(
    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(18.dp)).background(if (active) c.rodWash else Color.Transparent)
      .selectable(active, role = Role.RadioButton, onClick = onSelect).heightIn(min = 68.dp).padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Bead(if (active) c.rod else c.faint, hollow = !active, size = 11.dp); Spacer(Modifier.size(16.dp))
    Column(Modifier.weight(1f)) {
      Text(s.name, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text(s.ssh?.let { "ssh ${it.user}@${it.host}:${it.port} → ${it.remoteHost}:${it.remotePort}" } ?: s.baseUrl, style = MaterialTheme.typography.bodySmall, color = c.soft, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Box {
      IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.chats_more) + ", " + s.name, tint = c.soft) }
      DropdownMenu(menu, { menu = false }, containerColor = c.high) {
        DropdownMenuItem(text = { Text(stringResource(R.string.check_title)) }, onClick = { menu = false; onCheck() })
        DropdownMenuItem(text = { Text(stringResource(R.string.connect_edit_title)) }, onClick = { menu = false; onEdit() })
        DropdownMenuItem(text = { Text(stringResource(R.string.action_delete), color = c.bad) }, onClick = { menu = false; onDelete() })
      }
    }
  }
}

/** A saved server checked step by step: where it stops is where the problem is. */
@Composable
private fun ConnectionCheckDialog(c: com.jeiel85.caduceus.data.CheckResult, onDismiss: () -> Unit) {
  val k = lume
  AlertDialog(
    onDismissRequest = onDismiss, containerColor = k.raised,
    title = { Text(stringResource(R.string.check_title_for, c.serverName)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (c.running) Row(verticalAlignment = Alignment.CenterVertically) {
          CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = k.you)
          Spacer(Modifier.size(12.dp))
          Text(stringResource(R.string.check_running), color = k.ink)
        }
        c.steps.forEach { step ->
          val label = stringResource(when (step.stage) {
            com.jeiel85.caduceus.data.CheckStep.Stage.REACH -> R.string.check_reach
            com.jeiel85.caduceus.data.CheckStep.Stage.SIGN_IN -> R.string.check_sign_in
            com.jeiel85.caduceus.data.CheckStep.Stage.API -> R.string.check_api
            com.jeiel85.caduceus.data.CheckStep.Stage.GATEWAY -> R.string.check_gateway
          })
          Row(verticalAlignment = Alignment.CenterVertically) {
            when (step.ok) {
              true -> Icon(Icons.Filled.CheckCircle, stringResource(R.string.check_ok), tint = k.agent, modifier = Modifier.size(20.dp))
              false -> Icon(Icons.Filled.Cancel, stringResource(R.string.check_failed), tint = k.bad, modifier = Modifier.size(20.dp))
              null -> Icon(Icons.Filled.RadioButtonUnchecked, stringResource(R.string.check_skipped), tint = k.faint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
              Text(label, style = MaterialTheme.typography.bodyLarge, color = k.ink)
              if (step.detail.isNotEmpty()) Text(step.detail, style = MaterialTheme.typography.bodySmall, color = if (step.ok == false) k.bad else k.soft)
            }
          }
        }
        c.failure?.let { Text(com.jeiel85.caduceus.ui.failureText(it), color = k.bad, style = MaterialTheme.typography.bodyMedium) }
      }
    },
    confirmButton = { TextAction(stringResource(R.string.action_ok), onDismiss) },
  )
}

/** The host alert log the 15-minute check also reads (docs/DECISIONS.md D-015). */
@Composable
private fun AlertLogSettings() {
  val context = LocalContext.current
  var dir by remember { mutableStateOf(WatchPrefs.alertLogDir(context).orEmpty()) }
  var saved by remember { mutableStateOf(dir) }
  Field(
    dir, { dir = it }, stringResource(R.string.settings_alert_log), hint = stringResource(R.string.settings_alert_log_hint), note = stringResource(R.string.settings_alert_log_caption),
    keyboard = KeyboardOptions(autoCorrectEnabled = false),
    trailing = {
      if (dir.trim() != saved) TextAction(stringResource(R.string.settings_alert_log_save), { WatchPrefs.setAlertLogDir(context, dir); saved = dir.trim() })
      else if (saved.isNotEmpty()) Text(stringResource(R.string.settings_alert_log_saved), Modifier.padding(end = 14.dp), style = MaterialTheme.typography.labelSmall, color = lume.soft)
    },
  )
}

/** Background cron-result alerts (docs/DECISIONS.md D-013) and whether Android lets them show at all. */
@Composable
private fun NotificationSettings() {
  val context = LocalContext.current
  var cron by remember { mutableStateOf(WatchPrefs.cronAlerts(context)) }
  var allowed by remember { mutableStateOf(notificationsAllowed(context)) }
  // Coming back from the system settings screen: show the state the user left there.
  LifecycleResumeEffect(Unit) { allowed = notificationsAllowed(context); onPauseOrDispose { } }
  val ask = rememberNotificationAsk(always = true) { allowed = notificationsAllowed(context) }
  val c = lume
  SwitchRow(stringResource(R.string.settings_notif_cron), cron, { on ->
    cron = on
    WatchPrefs.setCronAlerts(context, on)
    if (on) ask()
  }, body = stringResource(if (cron) R.string.settings_notif_cron_caption else R.string.settings_notif_cron_off))
  var tasks by remember { mutableStateOf(WatchPrefs.kanbanAlerts(context)) }
  SwitchRow(stringResource(R.string.settings_notif_tasks), tasks, { on ->
    tasks = on
    WatchPrefs.setKanbanAlerts(context, on)
    if (on) ask()
  }, Modifier.padding(top = 8.dp), stringResource(if (tasks) R.string.settings_notif_tasks_caption else R.string.settings_notif_tasks_off))
  // Android decides when the check really runs; without this the user cannot tell a late check from a quiet server.
  val checked = remember { WatchPrefs.lastCheckedMs(context) }
  if ((cron || tasks) && checked > 0) {
    Text(
      stringResource(R.string.settings_notif_last_check, android.text.format.DateUtils.getRelativeTimeSpanString(checked, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()),
      style = MaterialTheme.typography.labelSmall, color = c.soft, modifier = Modifier.padding(top = 4.dp),
    )
  }
  if (!allowed) {
    Text(
      stringResource(R.string.settings_notif_blocked), style = MaterialTheme.typography.bodySmall,
      color = c.bad, modifier = Modifier.padding(top = 6.dp),
    )
    TextAction(stringResource(R.string.settings_notif_open), { openNotificationSettings(context) }, flush)
  }
}

/**
 * "Every alert through ntfy" (docs/DECISIONS.md D-017): one switch. On, the app registers with the
 * installed distributor and sets up Hermes on each saved server itself; off, it takes that back.
 */
@Composable
private fun NtfySettings(servers: List<ServerConfig>) {
  val context = LocalContext.current
  val sync = context.container.ntfySync
  val version by PushState.version.collectAsStateWithLifecycle()
  val syncVersion by sync.version.collectAsStateWithLifecycle()
  val busy by sync.busy.collectAsStateWithLifecycle()
  var distributors by remember { mutableStateOf(UnifiedPush.distributors(context)) }
  LifecycleResumeEffect(Unit) { distributors = UnifiedPush.distributors(context); onPauseOrDispose { } }
  val state = remember(version) { PushState(context) }
  val on = remember(syncVersion) { sync.enabled == true }
  val uri = LocalUriHandler.current
  val ask = rememberNotificationAsk(always = true) { }
  val muted = lume.soft

  SwitchRow(
    stringResource(R.string.ntfy_title), on, { want -> if (want) { sync.turnOn(context); ask() } else sync.turnOff(context) },
    body = stringResource(R.string.ntfy_switch), enabled = on || distributors.isNotEmpty(),
  )
  val small = MaterialTheme.typography.bodySmall
  when {
    !on && distributors.isEmpty() -> {
      Text(stringResource(R.string.ntfy_missing), style = small, color = muted)
      TextAction(stringResource(R.string.ntfy_install), { uri.openUri(NTFY_GUIDE_URL) }, flush)
    }
    !on -> Unit
    state.endpoint != null -> Text(
      stringResource(R.string.ntfy_receiving, state.distributor?.let { UnifiedPush.label(context, it) }.orEmpty()), style = small, color = muted,
    )
    state.token != null -> Text(stringResource(R.string.ntfy_waiting), style = small, color = muted)
    else -> {
      Text(stringResource(if (state.failed) R.string.ntfy_failed else R.string.ntfy_lost), style = small, color = lume.bad)
      if (distributors.isNotEmpty()) TextAction(stringResource(R.string.ntfy_retry), { sync.turnOn(context) }, flush)
    }
  }
  if (busy) Text(stringResource(R.string.ntfy_applying), style = small, color = muted)
  // Battery optimization holds pushes back until the app is opened (D-032); re-read on coming back from system settings.
  var limited by remember(version, syncVersion) { mutableStateOf(com.jeiel85.caduceus.push.PushBattery.limitedApps(context)) }
  LifecycleResumeEffect(version, syncVersion) { limited = com.jeiel85.caduceus.push.PushBattery.limitedApps(context); onPauseOrDispose { } }
  if (limited.isNotEmpty()) {
    Text(stringResource(R.string.push_battery_settings), style = small, color = lume.bad, modifier = Modifier.padding(top = 4.dp))
    limited.forEach { pkg ->
      TextAction(stringResource(R.string.push_battery_open, UnifiedPush.label(context, pkg)), { com.jeiel85.caduceus.push.PushBattery.openSettings(context, pkg) }, flush)
    }
  }
  remember(syncVersion, servers) { servers.map { it to (sync.record(it.id) to sync.error(it.id)) } }.forEach { (server, info) ->
    val (rec, err) = info
    if (rec == null && err == null) return@forEach
    // Each line with whether it is a problem the user should see (shown in the error color).
    val lines = buildList {
      if (on && rec != null) {
        add(stringResource(R.string.ntfy_server_applied, server.name, rec.ready.size, rec.jobs) to false)
        if (rec.skipped.isNotEmpty()) add(stringResource(R.string.ntfy_server_skipped, server.name, rec.skipped.sorted().joinToString()) to false)
        if (rec.failedJobs > 0) add(stringResource(R.string.ntfy_server_jobs_failed, server.name, rec.failedJobs) to true)
      }
      if (!on && rec != null) add(stringResource(R.string.ntfy_server_removing, server.name) to false)
      rec?.refused?.forEach { (p, why) -> add(stringResource(R.string.ntfy_server_refused, server.name, p, why) to true) }
      if (err != null) add(stringResource(R.string.ntfy_server_error, server.name, ntfyErrorText(err)) to true)
    }
    lines.forEach { (text, problem) -> Text(text, style = small, color = if (problem) lume.bad else muted) }
  }
  Text(stringResource(if (on) R.string.ntfy_on_caption else R.string.ntfy_off_caption), style = small, color = muted, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun ntfyErrorText(code: String): String = when {
  code == "auth" || code.startsWith("auth_") -> stringResource(R.string.ntfy_err_auth)
  code == "unreachable" -> stringResource(R.string.ntfy_err_unreachable)
  code == "host_key" -> stringResource(R.string.ntfy_err_host_key)
  else -> code
}

private const val NTFY_GUIDE_URL = "https://docs.ntfy.sh/subscribe/phone/"

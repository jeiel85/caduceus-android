package com.jeiel85.caduceus.ui.settings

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.AppLocale
import com.jeiel85.caduceus.BuildConfig
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.ui.components.GlassCard
import com.jeiel85.caduceus.ui.components.SectionTitle
import com.jeiel85.caduceus.ui.theme.ThemeMode
import com.jeiel85.caduceus.ui.notify.notificationsAllowed
import com.jeiel85.caduceus.ui.notify.openNotificationSettings
import com.jeiel85.caduceus.ui.notify.rememberNotificationAsk
import com.jeiel85.caduceus.push.NtfyTarget
import com.jeiel85.caduceus.push.PushState
import com.jeiel85.caduceus.push.UnifiedPush
import com.jeiel85.caduceus.update.UpdateSection
import com.jeiel85.caduceus.watch.WatchPrefs

const val SOURCE_URL = "https://github.com/jeiel85/caduceus-android"
const val PRIVACY_URL = "https://jeiel85.github.io/caduceus-android/privacy.html"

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
) {
  val uri = LocalUriHandler.current
  var confirm by remember { mutableStateOf<ServerConfig?>(null) }
  LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
    item { SectionTitle(stringResource(R.string.settings_servers)) }
    items(servers, key = { it.id }) { s ->
      GlassCard(Modifier.clickable { onSelect(s) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(if (s.id == activeId) Icons.Filled.RadioButtonChecked else Icons.Filled.RadioButtonUnchecked, null, tint = MaterialTheme.colorScheme.primary)
          Spacer(Modifier.size(10.dp))
          Icon(Icons.Filled.Dns, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
          Spacer(Modifier.size(8.dp))
          Column(Modifier.weight(1f)) {
            Text(s.name, style = MaterialTheme.typography.titleMedium)
            Text(s.ssh?.let { "ssh ${it.user}@${it.host}:${it.port} → ${it.remoteHost}:${it.remotePort}" } ?: s.baseUrl,
              style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
          }
          IconButton(onClick = { onEdit(s) }) { Icon(Icons.Filled.Edit, null) }
          IconButton(onClick = { confirm = s }) { Icon(Icons.Filled.Delete, stringResource(R.string.action_delete)) }
        }
      }
    }
    item {
      OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.Add, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.settings_add_server))
      }
    }
    item { SectionTitle(stringResource(R.string.settings_appearance)) }
    item {
      SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        ThemeMode.entries.forEachIndexed { i, m ->
          SegmentedButton(theme == m, { onTheme(m) }, SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size)) {
            Text(stringResource(when (m) { ThemeMode.SYSTEM -> R.string.theme_system; ThemeMode.DARK -> R.string.theme_dark; ThemeMode.LIGHT -> R.string.theme_light }))
          }
        }
      }
    }
    item { SectionTitle(stringResource(R.string.settings_language)) }
    item {
      SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        AppLocale.supported.forEachIndexed { i, tag ->
          SegmentedButton(language == tag, { if (language != tag) onLanguage(tag) }, SegmentedButtonDefaults.itemShape(i, AppLocale.supported.size)) {
            Text(stringResource(when (tag) { "ko" -> R.string.lang_ko; "en" -> R.string.lang_en; else -> R.string.lang_system }))
          }
        }
      }
    }
    item { SectionTitle(stringResource(R.string.settings_notifications)) }
    item { GlassCard { NotificationSettings() } }
    item { GlassCard { AlertLogSettings() } }
    item { GlassCard { NtfySettings() } }
    item { SectionTitle(stringResource(R.string.settings_about)) }
    item {
      GlassCard {
        Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.CHANNEL), style = MaterialTheme.typography.bodyMedium)
        UpdateSection()
        TextButton(onClick = { uri.openUri(SOURCE_URL) }) { Text(stringResource(R.string.settings_source)) }
        TextButton(onClick = { uri.openUri(PRIVACY_URL) }) { Text(stringResource(R.string.settings_privacy)) }
        Text(stringResource(R.string.unofficial), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 4.dp))
      }
    }
  }
  confirm?.let { s ->
    AlertDialog(
      onDismissRequest = { confirm = null },
      text = { Text(stringResource(R.string.delete_server_confirm, s.name)) },
      confirmButton = { TextButton(onClick = { onDelete(s); confirm = null }) { Text(stringResource(R.string.action_delete)) } },
      dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.action_cancel)) } },
    )
  }
}

/** The host alert log the 15-minute check also reads (docs/DECISIONS.md D-015). */
@Composable
private fun AlertLogSettings() {
  val context = LocalContext.current
  var dir by remember { mutableStateOf(WatchPrefs.alertLogDir(context).orEmpty()) }
  var saved by remember { mutableStateOf(dir) }
  Text(stringResource(R.string.settings_alert_log), style = MaterialTheme.typography.bodyMedium)
  androidx.compose.material3.OutlinedTextField(
    dir, { dir = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    placeholder = { Text(stringResource(R.string.settings_alert_log_hint)) },
    trailingIcon = {
      if (dir.trim() != saved) TextButton(onClick = { WatchPrefs.setAlertLogDir(context, dir); saved = dir.trim() }) { Text(stringResource(R.string.settings_alert_log_save)) }
      else if (saved.isNotEmpty()) Text(stringResource(R.string.settings_alert_log_saved), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(end = 12.dp))
    },
  )
  Text(stringResource(R.string.settings_alert_log_caption), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(stringResource(R.string.settings_notif_cron), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    Switch(cron, { on ->
      cron = on
      WatchPrefs.setCronAlerts(context, on)
      if (on) ask()
    })
  }
  Text(
    stringResource(if (cron) R.string.settings_notif_cron_caption else R.string.settings_notif_cron_off),
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
  if (!allowed) {
    Text(
      stringResource(R.string.settings_notif_blocked), style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp),
    )
    TextButton(onClick = { openNotificationSettings(context) }) { Text(stringResource(R.string.settings_notif_open)) }
  }
}

/**
 * Instant cron results through ntfy (UnifiedPush, docs/DECISIONS.md D-013): register with the
 * installed distributor, then hand Hermes the topic it should deliver to.
 */
@Composable
private fun NtfySettings() {
  val context = LocalContext.current
  val version by PushState.version.collectAsStateWithLifecycle()
  var distributors by remember { mutableStateOf(UnifiedPush.distributors(context)) }
  LifecycleResumeEffect(Unit) { distributors = UnifiedPush.distributors(context); onPauseOrDispose { } }
  val state = remember(version) { PushState(context) }
  val endpoint = state.endpoint
  val target = endpoint?.let(NtfyTarget::from)
  val uri = LocalUriHandler.current
  val description = stringResource(R.string.ntfy_register_description)

  Text(stringResource(R.string.ntfy_title), style = MaterialTheme.typography.bodyMedium)
  when {
    target != null -> {
      Text(stringResource(R.string.ntfy_on, state.distributor?.let { UnifiedPush.label(context, it) }.orEmpty(), target.topic),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      val snippet = stringResource(R.string.ntfy_snippet, target.server, state.inboxTopic, target.topic)
      Text(snippet, style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
        modifier = Modifier.padding(vertical = 6.dp))
      Row {
        TextButton(onClick = {
          val cm = context.getSystemService(android.content.ClipboardManager::class.java)
          cm.setPrimaryClip(android.content.ClipData.newPlainText("Hermes ntfy", snippet))
        }) { Text(stringResource(R.string.ntfy_copy)) }
        TextButton(onClick = { UnifiedPush.unregister(context) }) { Text(stringResource(R.string.ntfy_off)) }
      }
      Text(stringResource(R.string.ntfy_on_caption), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    state.token != null -> {
      Text(stringResource(R.string.ntfy_waiting), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      TextButton(onClick = { UnifiedPush.unregister(context) }) { Text(stringResource(R.string.action_cancel)) }
    }
    distributors.isEmpty() -> {
      Text(stringResource(R.string.ntfy_missing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      TextButton(onClick = { uri.openUri(NTFY_GUIDE_URL) }) { Text(stringResource(R.string.ntfy_install)) }
    }
    else -> {
      if (state.failed) Text(stringResource(R.string.ntfy_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
      Text(stringResource(R.string.ntfy_off_caption), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      val first = distributors.first()
      TextButton(onClick = { UnifiedPush.register(context, first, description) }) {
        Text(stringResource(R.string.ntfy_register, UnifiedPush.label(context, first)))
      }
    }
  }
}

private const val NTFY_GUIDE_URL = "https://docs.ntfy.sh/subscribe/phone/"


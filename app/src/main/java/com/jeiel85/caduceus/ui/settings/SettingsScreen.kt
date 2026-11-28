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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.AppLocale
import com.jeiel85.caduceus.BuildConfig
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.ui.components.GlassCard
import com.jeiel85.caduceus.ui.components.SectionTitle
import com.jeiel85.caduceus.ui.theme.ThemeMode
import com.jeiel85.caduceus.update.UpdateSection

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

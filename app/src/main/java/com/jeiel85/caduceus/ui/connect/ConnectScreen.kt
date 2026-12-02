package com.jeiel85.caduceus.ui.connect

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.AuthKind
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.net.ProxyHeaders
import com.jeiel85.caduceus.data.model.SshAuth
import com.jeiel85.caduceus.data.model.SshConfig
import com.jeiel85.caduceus.ui.ServerDraft
import com.jeiel85.caduceus.ui.components.BrandMark
import com.jeiel85.caduceus.ui.components.GlassCard
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.LocalActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material3.LinearProgressIndicator
import com.jeiel85.caduceus.data.ConnectLink
import com.jeiel85.caduceus.ui.components.rememberHaptics

@Composable
fun ConnectScreen(
  existing: ServerConfig?,
  hasSavedPassword: Boolean,
  savedHeaderNames: List<String> = emptyList(),
  link: LinkState,
  onSubmit: (ServerDraft) -> Unit,
  onBack: (() -> Unit)?,
  prefill: ConnectLink? = null,
) {
  // Survive rotation (rememberSaveable); passwords, keys and proxy headers stay in memory only so
  // they never land in the saved-state Bundle.
  // A new server keeps one id however often the form is sent: a second try after a failed one replaces
  // the first instead of leaving it in the list.
  val newId = rememberSaveable { java.util.UUID.randomUUID().toString() }
  var name by rememberSaveable { mutableStateOf(existing?.name ?: "Hermes") }
  var address by rememberSaveable { mutableStateOf(existing?.baseUrl ?: "") }
  var user by rememberSaveable { mutableStateOf(existing?.username ?: "") }
  var password by remember { mutableStateOf("") }
  var authKind by rememberSaveable { mutableStateOf(existing?.auth ?: AuthKind.PASSWORD) }
  var useProxy by rememberSaveable { mutableStateOf(savedHeaderNames.isNotEmpty()) }
  var headersText by remember { mutableStateOf("") }
  var useSsh by rememberSaveable { mutableStateOf(existing?.ssh != null) }
  var sshHost by rememberSaveable { mutableStateOf(existing?.ssh?.host ?: "") }
  var sshPort by rememberSaveable { mutableStateOf((existing?.ssh?.port ?: 22).toString()) }
  var sshUser by rememberSaveable { mutableStateOf(existing?.ssh?.user ?: "") }
  var sshAuth by rememberSaveable { mutableStateOf(existing?.ssh?.auth ?: SshAuth.PASSWORD) }
  var sshPassword by remember { mutableStateOf("") }
  var sshKey by remember { mutableStateOf("") }
  var sshPassphrase by remember { mutableStateOf("") }
  var remoteHost by rememberSaveable { mutableStateOf(existing?.ssh?.remoteHost ?: "127.0.0.1") }
  var remotePort by rememberSaveable { mutableStateOf((existing?.ssh?.remotePort ?: 9119).toString()) }
  var hostKey by rememberSaveable { mutableStateOf(existing?.ssh?.hostKeyFingerprint) }
  var notice by rememberSaveable { mutableStateOf<String?>(null) }
  var pasting by remember { mutableStateOf(false) }
  val haptics = rememberHaptics()
  val loadedMsg = stringResource(R.string.link_loaded)
  val invalidMsg = stringResource(R.string.link_invalid)
  val scanFailedMsg = stringResource(R.string.scan_failed)
  val scanNeedsPlayMsg = stringResource(R.string.scan_needs_play)
  val scanNotReadMsg = stringResource(R.string.scan_not_read)

  fun apply(l: ConnectLink) {
    name = l.name; address = l.url; user = l.username
    l.password?.let { password = it }
    useSsh = l.ssh != null
    l.ssh?.let { s -> sshHost = s.host; sshPort = s.port.toString(); sshUser = s.user; remoteHost = s.remoteHost; remotePort = s.remotePort.toString(); hostKey = null }
    notice = loadedMsg
    haptics.confirm()
  }
  // Applied once: after a rotation the saved fields already hold it (and any edits made since).
  var prefillApplied by rememberSaveable(prefill) { mutableStateOf(false) }
  LaunchedEffect(prefill) { if (!prefillApplied) { prefill?.let(::apply); prefillApplied = true } }

  // The scan runs in an activity-scoped view model so rotation keeps it; really leaving this screen
  // (or cancelling, or choosing paste) stops a scanner that is still downloading from popping up later.
  val scanVm: ConnectScanViewModel = viewModel()
  val waitingForScanner by scanVm.waiting.collectAsStateWithLifecycle()
  val scanResult by scanVm.result.collectAsStateWithLifecycle()
  val activity = LocalActivity.current
  DisposableEffect(Unit) { onDispose { if (activity?.isChangingConfigurations != true) scanVm.cancel() } }
  LaunchedEffect(scanResult) {
    when (val r = scanResult ?: return@LaunchedEffect) {
      is QrScanner.Result.Code -> ConnectLink.parse(r.raw)?.let(::apply) ?: run { notice = invalidMsg }
      QrScanner.Result.Cancelled -> Unit
      is QrScanner.Result.NotRead -> notice = scanNotReadMsg.format(r.reason)
      is QrScanner.Result.Unavailable -> notice = (if (r.permanent) scanNeedsPlayMsg else scanFailedMsg).format(r.reason)
    }
    scanVm.consume()
  }
  fun stopScan() = scanVm.cancel()
  fun scan() { notice = null; scanVm.scan() }

  if (pasting) PasteDialog(onDismiss = { pasting = false }) { text ->
    pasting = false
    ConnectLink.parse(text)?.let(::apply) ?: run { notice = invalidMsg }
  }

  val busy = link is LinkState.Connecting
  val failure = (link as? LinkState.Failed)?.takeIf { it.server.id == existing?.id || existing == null }
  val origin = Connection.normalizeOrigin(address)
  val cleartextWarning = !useSsh && address.trim().startsWith("http://") &&
    (address.trim().toHttpUrlOrNull()?.host?.let { !Connection.isPrivateHost(it) } ?: false)
  val parsedHeaders = if (useProxy && headersText.isNotBlank()) ProxyHeaders.parse(headersText) else null
  val headerError = (parsedHeaders as? ProxyHeaders.Parsed.Bad)?.let {
    stringResource(if (it.reserved) R.string.proxy_reserved_line else R.string.proxy_bad_line, it.line)
  }
  val tokenMode = authKind == AuthKind.TOKEN
  val valid = headerError == null && (tokenMode || user.isNotBlank()) && (if (useSsh) sshHost.isNotBlank() && sshUser.isNotBlank() && remotePort.toIntOrNull() != null else origin != null) &&
    (password.isNotEmpty() || (hasSavedPassword && existing?.auth == authKind))

  Box(Modifier.fillMaxSize()) {
    Column(
      Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Spacer(Modifier.height(8.dp))
      if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
      Row(verticalAlignment = Alignment.CenterVertically) {
        BrandMark(size = 64.dp)
        Spacer(Modifier.size(12.dp))
        Column {
          Text(stringResource(if (existing == null) R.string.connect_title else R.string.connect_edit_title), style = MaterialTheme.typography.headlineSmall)
          Text(stringResource(R.string.tagline), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      Text(stringResource(R.string.connect_subtitle), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

      if (existing == null) {
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large) {
          Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.quick_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(stringResource(R.string.quick_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(onClick = { haptics.tick(); scan() }, enabled = !waitingForScanner, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.QrCodeScanner, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.connect_scan))
              }
              OutlinedButton(onClick = { haptics.tick(); stopScan(); pasting = true }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.ContentPaste, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.connect_paste))
              }
            }
            AnimatedVisibility(waitingForScanner) {
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.scan_preparing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Row(verticalAlignment = Alignment.CenterVertically) {
                  LinearProgressIndicator(Modifier.weight(1f))
                  TextButton(onClick = { haptics.tick(); stopScan() }) { Text(stringResource(R.string.scan_cancel)) }
                }
              }
            }
          }
        }
      }
      notice?.let { Hint(Icons.Filled.Info, it, MaterialTheme.colorScheme.secondary) }

      GlassCard {
        Field(name, { name = it }, stringResource(R.string.field_name))
        AnimatedVisibility(!useSsh) {
          Field(address, { address = it }, stringResource(R.string.field_address), placeholder = stringResource(R.string.field_address_hint), keyboard = KeyboardType.Uri)
        }
        Text(stringResource(R.string.auth_method), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
          AuthKind.entries.forEachIndexed { i, k ->
            SegmentedButton(authKind == k, { authKind = k; password = "" }, SegmentedButtonDefaults.itemShape(i, AuthKind.entries.size)) {
              Text(stringResource(if (k == AuthKind.PASSWORD) R.string.auth_method_password else R.string.auth_method_token))
            }
          }
        }
        AnimatedVisibility(!tokenMode) { Field(user, { user = it }, stringResource(R.string.field_username)) }
        val savedSecret = hasSavedPassword && existing?.auth == authKind
        SecretField(
          password, { password = it }, stringResource(if (tokenMode) R.string.field_token else R.string.field_password),
          support = when {
            savedSecret -> stringResource(if (tokenMode) R.string.field_token_saved else R.string.field_password_saved)
            tokenMode -> stringResource(R.string.field_token_help)
            else -> null
          },
        )
        if (cleartextWarning) Hint(Icons.Filled.Warning, stringResource(R.string.warn_cleartext), MaterialTheme.colorScheme.error)
      }

      GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.ssh_toggle), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.ssh_toggle_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(useSsh, { useSsh = it })
        }
        AnimatedVisibility(useSsh) {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Field(sshHost, { sshHost = it }, stringResource(R.string.field_ssh_host), Modifier.weight(1f), keyboard = KeyboardType.Uri)
              Field(sshPort, { sshPort = it.filter(Char::isDigit) }, stringResource(R.string.field_ssh_port), Modifier.size(width = 96.dp, height = 64.dp), keyboard = KeyboardType.Number)
            }
            Field(sshUser, { sshUser = it }, stringResource(R.string.field_ssh_user))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
              SshAuth.entries.forEachIndexed { i, a ->
                SegmentedButton(sshAuth == a, { sshAuth = a }, SegmentedButtonDefaults.itemShape(i, SshAuth.entries.size)) {
                  Text(stringResource(if (a == SshAuth.PASSWORD) R.string.ssh_auth_password else R.string.ssh_auth_key))
                }
              }
            }
            if (sshAuth == SshAuth.PASSWORD) {
              SecretField(sshPassword, { sshPassword = it }, stringResource(R.string.field_ssh_password),
                support = if (existing?.ssh != null) stringResource(R.string.field_password_saved) else null)
            } else {
              OutlinedTextField(sshKey, { sshKey = it }, label = { Text(stringResource(R.string.field_ssh_key)) },
                modifier = Modifier.fillMaxWidth().height(140.dp), textStyle = com.jeiel85.caduceus.ui.theme.Mono)
              SecretField(sshPassphrase, { sshPassphrase = it }, stringResource(R.string.field_ssh_passphrase))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Field(remoteHost, { remoteHost = it }, stringResource(R.string.field_remote_host), Modifier.weight(1f))
              Field(remotePort, { remotePort = it.filter(Char::isDigit) }, stringResource(R.string.field_remote_port), Modifier.size(width = 120.dp, height = 64.dp), keyboard = KeyboardType.Number)
            }
            hostKey?.let { fp ->
              Text(stringResource(R.string.ssh_host_key, fp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              TextButton(onClick = { hostKey = null }) { Text(stringResource(R.string.ssh_host_key_reset)) }
            }
          }
        }
      }

      GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.proxy_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.proxy_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(useProxy, { useProxy = it })
        }
        AnimatedVisibility(useProxy) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              headersText, { headersText = it }, modifier = Modifier.fillMaxWidth().height(120.dp), textStyle = com.jeiel85.caduceus.ui.theme.Mono,
              placeholder = { Text("CF-Access-Client-Id: …\nCF-Access-Client-Secret: …", style = com.jeiel85.caduceus.ui.theme.Mono) },
              isError = headerError != null,
              supportingText = (headerError ?: savedHeaderNames.takeIf { it.isNotEmpty() && headersText.isBlank() }?.let {
                stringResource(R.string.proxy_saved, it.joinToString())
              })?.let { t -> { Text(t) } },
            )
          }
        }
      }

      failure?.let { Hint(Icons.Filled.Warning, com.jeiel85.caduceus.ui.failureText(it), MaterialTheme.colorScheme.error) }

      Button(
        onClick = {
          val ssh = if (useSsh) SshConfig(
            host = sshHost.trim(), port = sshPort.toIntOrNull() ?: 22, user = sshUser.trim(), auth = sshAuth,
            remoteHost = remoteHost.trim().ifEmpty { "127.0.0.1" }, remotePort = remotePort.toIntOrNull() ?: 9119,
            hostKeyFingerprint = hostKey,
          ) else null
          val base = existing ?: ServerConfig(id = newId, name = "", baseUrl = "", username = "")
          onSubmit(
            ServerDraft(
              config = base.copy(
                name = name.trim().ifEmpty { "Hermes" }, baseUrl = origin?.toString() ?: address.trim(),
                username = if (tokenMode) "" else user.trim(), ssh = ssh, auth = authKind,
              ),
              password = password.trim().takeIf { tokenMode } ?: password, sshPassword = sshPassword, sshKey = sshKey, sshPassphrase = sshPassphrase,
              headers = when {
                !useProxy -> emptyMap()
                parsedHeaders is ProxyHeaders.Parsed.Ok -> parsedHeaders.headers
                else -> null
              },
            ),
          )
        },
        enabled = valid && !busy,
        modifier = Modifier.fillMaxWidth().height(54.dp),
      ) {
        if (busy) {
          CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
          Spacer(Modifier.size(10.dp))
          Text(stepLabel((link as LinkState.Connecting).step))
        } else Text(stringResource(R.string.action_connect))
      }

      Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Info, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text(stringResource(R.string.tip_title), style = MaterialTheme.typography.titleSmall)
          }
          Text(stringResource(R.string.tip_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      Text(stringResource(R.string.unofficial), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline,
        modifier = Modifier.navigationBarsPadding().padding(bottom = 16.dp))
    }
  }
}

@Composable
private fun PasteDialog(onDismiss: () -> Unit, onDone: (String) -> Unit) {
  val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
  var text by remember { mutableStateOf(clipboard.getText()?.text?.takeIf { ConnectLink.parse(it) != null }.orEmpty()) }
  androidx.compose.material3.AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.paste_title)) },
    text = {
      OutlinedTextField(text, { text = it }, placeholder = { Text(stringResource(R.string.paste_hint)) },
        modifier = Modifier.fillMaxWidth().height(140.dp), textStyle = com.jeiel85.caduceus.ui.theme.Mono)
    },
    confirmButton = { TextButton(onClick = { onDone(text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.action_ok)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
  )
}

@Composable
private fun stepLabel(step: String) = stringResource(
  when (step) { "ssh" -> R.string.step_ssh; "auth" -> R.string.step_auth; "status" -> R.string.step_status; else -> R.string.step_http },
)

@Composable
private fun Field(
  value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier.fillMaxWidth(),
  placeholder: String? = null, keyboard: KeyboardType = KeyboardType.Text,
) = OutlinedTextField(
  value, onChange, label = { Text(label) }, singleLine = true, modifier = modifier,
  placeholder = placeholder?.let { { Text(it) } },
  keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false),
)

@Composable
private fun SecretField(value: String, onChange: (String) -> Unit, label: String, support: String? = null) {
  var shown by remember { mutableStateOf(false) }
  OutlinedTextField(
    value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
    supportingText = support?.let { { Text(it) } },
    trailingIcon = { IconButton(onClick = { shown = !shown }) { Icon(if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, null) } },
  )
}

@Composable
private fun Hint(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, tint: androidx.compose.ui.graphics.Color) {
  Row(verticalAlignment = Alignment.Top) {
    Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
    Spacer(Modifier.size(8.dp))
    Text(text, style = MaterialTheme.typography.bodySmall, color = tint)
  }
}

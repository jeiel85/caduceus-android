package com.jeiel85.caduceus.ui.connect

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.ConnectLink
import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.AuthKind
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.model.SshAuth
import com.jeiel85.caduceus.data.model.SshConfig
import com.jeiel85.caduceus.data.net.ProxyHeaders
import com.jeiel85.caduceus.ui.ServerDraft
import com.jeiel85.caduceus.ui.components.rememberHaptics
import com.jeiel85.caduceus.ui.kit.Bead
import com.jeiel85.caduceus.ui.kit.Field
import com.jeiel85.caduceus.ui.kit.LightButton
import com.jeiel85.caduceus.ui.kit.PartTitle
import com.jeiel85.caduceus.ui.kit.Pick
import com.jeiel85.caduceus.ui.kit.SwitchRow
import com.jeiel85.caduceus.ui.kit.TextAction
import com.jeiel85.caduceus.ui.kit.Tone
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.staff.Moods
import com.jeiel85.caduceus.ui.staff.Staff
import com.jeiel85.caduceus.ui.theme.Mono
import com.jeiel85.caduceus.ui.theme.lume
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@OptIn(ExperimentalLayoutApi::class)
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

  val c = lume
  val lines = Arrangement.spacedBy(12.dp)
  Column(Modifier.fillMaxSize().background(c.ground).imePadding().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
    // The staff stands unlit until there is a link; while connecting, its light climbs a step at a time.
    Box(Modifier.fillMaxWidth()) {
      Staff(Moods.of(link, null, 0), Modifier.fillMaxWidth().height(if (onBack == null) 330.dp else 230.dp))
      if (onBack != null) IconButton(onClick = onBack, Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(4.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = c.ink) }
    }
    Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 22.dp), verticalArrangement = lines) {
      Words(stringResource(if (existing == null) R.string.connect_title else R.string.connect_edit_title), style = MaterialTheme.typography.headlineLarge, title = true)
      Words(stringResource(R.string.connect_subtitle), style = MaterialTheme.typography.bodyLarge, color = c.soft)

      if (existing == null) {
        LightButton(stringResource(R.string.connect_scan), { haptics.tick(); scan() }, Modifier.fillMaxWidth().padding(top = 8.dp), icon = Icons.Filled.QrCodeScanner, enabled = !waitingForScanner, height = 58.dp)
        LightButton(stringResource(R.string.connect_paste), { haptics.tick(); stopScan(); pasting = true }, Modifier.fillMaxWidth(), Tone.QUIET, Icons.Filled.ContentPaste)
        AnimatedVisibility(waitingForScanner) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = c.you)
            Words(stringResource(R.string.scan_preparing), Modifier.weight(1f).padding(horizontal = 12.dp), MaterialTheme.typography.bodySmall, c.soft)
            TextAction(stringResource(R.string.scan_cancel), { haptics.tick(); stopScan() })
          }
        }
        Words(stringResource(R.string.quick_desc), style = MaterialTheme.typography.bodySmall, color = c.soft)
      }
      notice?.let { Hint(c.you, it) }

      PartTitle(stringResource(R.string.connect_by_hand))
      Field(name, { name = it }, stringResource(R.string.field_name))
      AnimatedVisibility(!useSsh) { Field(address, { address = it }, stringResource(R.string.field_address), hint = stringResource(R.string.field_address_hint), keyboard = plain(KeyboardType.Uri)) }
      if (cleartextWarning) Hint(c.gate, stringResource(R.string.warn_cleartext))
      Words(stringResource(R.string.auth_method), Modifier.padding(top = 4.dp), MaterialTheme.typography.titleSmall, c.soft)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AuthKind.entries.forEach { k -> Pick(stringResource(if (k == AuthKind.PASSWORD) R.string.auth_method_password else R.string.auth_method_token), authKind == k, { if (authKind != k) { authKind = k; password = "" } }) }
      }
      AnimatedVisibility(!tokenMode) { Field(user, { user = it }, stringResource(R.string.field_username), keyboard = plain()) }
      val savedSecret = hasSavedPassword && existing?.auth == authKind
      SecretField(
        password, { password = it }, stringResource(if (tokenMode) R.string.field_token else R.string.field_password),
        support = when {
          savedSecret -> stringResource(if (tokenMode) R.string.field_token_saved else R.string.field_password_saved)
          tokenMode -> stringResource(R.string.field_token_help)
          else -> null
        },
      )

      SwitchRow(stringResource(R.string.ssh_toggle), useSsh, { useSsh = it }, Modifier.padding(top = 10.dp), stringResource(R.string.ssh_toggle_desc))
      AnimatedVisibility(useSsh) {
        Column(verticalArrangement = lines) {
          Field(sshHost, { sshHost = it }, stringResource(R.string.field_ssh_host), keyboard = plain(KeyboardType.Uri))
          Field(sshPort, { sshPort = it.filter(Char::isDigit) }, stringResource(R.string.field_ssh_port), keyboard = plain(KeyboardType.Number))
          Field(sshUser, { sshUser = it }, stringResource(R.string.field_ssh_user), keyboard = plain())
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SshAuth.entries.forEach { a -> Pick(stringResource(if (a == SshAuth.PASSWORD) R.string.ssh_auth_password else R.string.ssh_auth_key), sshAuth == a, { sshAuth = a }) }
          }
          if (sshAuth == SshAuth.PASSWORD) {
            SecretField(sshPassword, { sshPassword = it }, stringResource(R.string.field_ssh_password), support = if (existing?.ssh != null) stringResource(R.string.field_password_saved) else null)
          } else {
            Field(sshKey, { sshKey = it }, stringResource(R.string.field_ssh_key), maxLines = 8, minLines = 4, style = Mono, keyboard = plain())
            SecretField(sshPassphrase, { sshPassphrase = it }, stringResource(R.string.field_ssh_passphrase))
          }
          Field(remoteHost, { remoteHost = it }, stringResource(R.string.field_remote_host), keyboard = plain(KeyboardType.Uri))
          Field(remotePort, { remotePort = it.filter(Char::isDigit) }, stringResource(R.string.field_remote_port), keyboard = plain(KeyboardType.Number))
          hostKey?.let { fp ->
            Text(stringResource(R.string.ssh_host_key, fp), style = MaterialTheme.typography.bodySmall, color = c.soft)
            TextAction(stringResource(R.string.ssh_host_key_reset), { hostKey = null })
          }
        }
      }

      SwitchRow(stringResource(R.string.proxy_title), useProxy, { useProxy = it }, body = stringResource(R.string.proxy_desc))
      AnimatedVisibility(useProxy) {
        Field(
          headersText, { headersText = it }, stringResource(R.string.proxy_field), maxLines = 8, minLines = 3, style = Mono, keyboard = plain(),
          hint = "CF-Access-Client-Id: …\nCF-Access-Client-Secret: …", bad = headerError != null,
          note = headerError ?: savedHeaderNames.takeIf { it.isNotEmpty() && headersText.isBlank() }?.let { stringResource(R.string.proxy_saved, it.joinToString()) },
        )
      }

      failure?.let { Hint(c.bad, com.jeiel85.caduceus.ui.failureText(it)) }
      LightButton(
        if (busy) stepLabel((link as LinkState.Connecting).step) else stringResource(R.string.action_connect),
        {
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
        Modifier.fillMaxWidth().padding(top = 8.dp), enabled = valid && !busy, height = 58.dp,
      )

      PartTitle(stringResource(R.string.tip_title))
      Words(stringResource(R.string.tip_body), style = MaterialTheme.typography.bodyMedium, color = c.soft)
      Words(stringResource(R.string.unofficial), Modifier.navigationBarsPadding().padding(top = 10.dp, bottom = 24.dp), MaterialTheme.typography.labelSmall, c.faint)
    }
  }
}

@Composable
private fun PasteDialog(onDismiss: () -> Unit, onDone: (String) -> Unit) {
  val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
  var text by remember { mutableStateOf(clipboard.getText()?.text?.takeIf { ConnectLink.parse(it) != null }.orEmpty()) }
  androidx.compose.material3.AlertDialog(
    onDismissRequest = onDismiss, containerColor = lume.raised,
    title = { Text(stringResource(R.string.paste_title)) },
    text = { Field(text, { text = it }, stringResource(R.string.paste_hint), maxLines = 6, minLines = 3, style = Mono, keyboard = plain()) },
    confirmButton = { TextAction(stringResource(R.string.action_ok), { onDone(text) }, enabled = text.isNotBlank()) },
    dismissButton = { TextAction(stringResource(R.string.action_cancel), onDismiss, color = lume.soft) },
  )
}

@Composable
private fun stepLabel(step: String) = stringResource(
  when (step) { "ssh" -> R.string.step_ssh; "auth" -> R.string.step_auth; "status" -> R.string.step_status; else -> R.string.step_http },
)

/** No autocorrection: none of these boxes holds words. */
private fun plain(type: KeyboardType = KeyboardType.Text) = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false)

@Composable
private fun SecretField(value: String, onChange: (String) -> Unit, label: String, support: String? = null) {
  var shown by remember { mutableStateOf(false) }
  Field(
    value, onChange, label, secret = !shown, keyboard = plain(KeyboardType.Password), note = support,
    trailing = { IconButton(onClick = { shown = !shown }) { Icon(if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, stringResource(if (shown) R.string.secret_hide else R.string.secret_show), tint = lume.soft) } },
  )
}

@Composable
private fun Hint(ink: Color, text: String) {
  Row(Modifier.fillMaxWidth()) {
    Bead(ink, Modifier.padding(start = 3.dp, top = 6.dp)); Spacer(Modifier.size(12.dp))
    Words(text, style = MaterialTheme.typography.bodyMedium)
  }
}

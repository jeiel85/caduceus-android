package com.jeiel85.caduceus.update

import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.ui.kit.LightButton
import com.jeiel85.caduceus.ui.kit.News
import com.jeiel85.caduceus.ui.kit.SwitchRow
import com.jeiel85.caduceus.ui.kit.Thread
import com.jeiel85.caduceus.ui.kit.Tone
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.theme.lume
import kotlinx.coroutines.launch

/** GitHub build only: keeps the 12-hour background check scheduled (MainActivity.onCreate). */
object UpdateHooks {
  @Suppress("UNUSED_PARAMETER") // the Play build reads a debug-only extra from it
  fun onAppStart(context: Context, intent: android.content.Intent?) = UpdateScheduler.sync(context.applicationContext)
}

/** The action that moves [status] forward, or null when there is nothing to do. */
@Composable
private fun actionLabel(status: UpdateStatus): String? = when (status) {
  is UpdateStatus.Available -> stringResource(R.string.upd_action_update)
  is UpdateStatus.ReadyToInstall, is UpdateStatus.Installing -> stringResource(R.string.upd_action_install)
  is UpdateStatus.Failed -> stringResource(R.string.upd_action_retry)
  else -> null
}

@Composable
private fun statusLine(status: UpdateStatus): String? = when (status) {
  UpdateStatus.Unknown -> null
  UpdateStatus.Checking -> stringResource(R.string.upd_checking)
  UpdateStatus.UpToDate -> stringResource(R.string.update_latest)
  is UpdateStatus.CheckFailed -> stringResource(status.reason)
  is UpdateStatus.Available -> stringResource(R.string.update_available, status.versionName)
  is UpdateStatus.Downloading -> stringResource(R.string.upd_downloading, status.versionName, (status.progress * 100).toInt())
  is UpdateStatus.ReadyToInstall -> stringResource(R.string.upd_ready, status.versionName)
  is UpdateStatus.Installing -> stringResource(R.string.upd_installing, status.versionName)
  is UpdateStatus.Failed -> stringResource(status.reason)
}

/**
 * Settings > About (GitHub build): check, download, verify and install from GitHub Releases, plus
 * the background check and silent-install switches (docs/DECISIONS.md D-012).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateSection() {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val status by GithubUpdates.status.collectAsStateWithLifecycle()
  val prefs = remember(context) { UpdatePrefs(context) }
  var background by remember { mutableStateOf(prefs.backgroundCheck) }
  var autoInstall by remember { mutableStateOf(prefs.autoInstall) }
  val silentPossible = Build.VERSION.SDK_INT >= UpdatePolicy.SILENT_INSTALL_MIN_SDK
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    statusLine(status)?.let { Words(it, color = lume.soft) }
    (status as? UpdateStatus.Downloading)?.let { Thread(it.progress) }
    FlowRow(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      actionLabel(status)?.let { label -> LightButton(label, { GithubUpdates.startUpdate(context) }, height = 48.dp) }
      LightButton(
        stringResource(R.string.settings_update), { scope.launch { GithubUpdates.checkNow(context) } }, tone = Tone.QUIET,
        enabled = status != UpdateStatus.Checking && status !is UpdateStatus.Downloading, height = 48.dp,
      )
    }
    SwitchRow(
      stringResource(R.string.upd_background), background,
      {
        prefs.backgroundCheck = it; background = it
        UpdateScheduler.sync(context)
      },
      body = stringResource(
        when {
          !background -> R.string.upd_caption_manual
          silentPossible && autoInstall -> R.string.upd_caption_auto
          else -> R.string.upd_caption_notify
        },
      ) + if (background && !UpdateNotifier.canShow(context)) " " + stringResource(R.string.upd_caption_no_notif) else "",
    )
    if (background && silentPossible) SwitchRow(stringResource(R.string.upd_auto_install), autoInstall, { prefs.autoInstall = it; autoInstall = it })
  }
}

/** Main screen (GitHub build): a new version, until installed or closed for that version. Checks when the app comes to the front. */
@Composable
fun UpdateBanner() {
  val context = LocalContext.current
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { GithubUpdates.checkIfStale(context) } }
  val status by GithubUpdates.status.collectAsStateWithLifecycle()
  val dismissed by GithubUpdates.dismissed.collectAsStateWithLifecycle()
  val code = GithubUpdates.offeredVersionCode
  if (!status.offersUpdate || code == null || code == dismissed) return
  News(statusLine(status).orEmpty(), actionLabel(status), { GithubUpdates.startUpdate(context) }, { GithubUpdates.dismiss(context, code) }, stringResource(R.string.upd_dismiss))
}

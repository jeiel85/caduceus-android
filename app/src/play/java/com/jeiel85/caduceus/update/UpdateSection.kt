package com.jeiel85.caduceus.update

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.jeiel85.caduceus.BuildConfig
import com.jeiel85.caduceus.R
import kotlinx.coroutines.launch

/** Play build: keeps the 12-hour store check scheduled (MainActivity.onCreate, docs/DECISIONS.md D-014). */
object UpdateHooks {
  fun onAppStart(context: Context, intent: Intent?) {
    if (BuildConfig.DEBUG) intent?.getIntExtra(StoreUpdates.EXTRA_FAKE_UPDATE, 0)?.takeIf { it > 0 }?.let { StoreUpdates.useFakeUpdate(it) }
    UpdateScheduler.sync(context.applicationContext)
  }
}

/** A definite "nothing newer" also clears a notice left from before (updated through Play since); a failed check does not. */
private suspend fun refresh(context: Context) {
  val result = StoreUpdates.checkIfStale(context)
  if (StoreUpdatePolicy.clearsNotice(result, StoreUpdates.available.value)) UpdateNotifier.cancel(context)
}

/** Settings > About (Play build): ask Google Play now, open the Play listing, and the background notice switch. */
@Composable
fun UpdateSection() {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val prefs = remember(context) { StoreUpdatePrefs(context) }
  var notify by remember { mutableStateOf(prefs.notify) }
  var checking by remember { mutableStateOf(false) }
  var result by remember { mutableStateOf<StoreResult?>(null) }
  val available by StoreUpdates.available.collectAsStateWithLifecycle()
  LaunchedEffect(Unit) { refresh(context) }
  Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val line = when {
      checking -> stringResource(R.string.upd_checking)
      available != null -> stringResource(R.string.upd_store_available)
      result == StoreResult.UpToDate -> stringResource(R.string.update_latest)
      result == StoreResult.NotFromPlay -> stringResource(R.string.upd_not_from_play)
      result == StoreResult.Failed -> stringResource(R.string.upd_check_failed)
      else -> null
    }
    line?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
      TextButton(
        enabled = !checking,
        onClick = { checking = true; scope.launch { result = StoreUpdates.check(context); checking = false } },
      ) { Text(stringResource(R.string.settings_update)) }
      if (available != null) TextButton(onClick = { StoreUpdates.openStore(context) }) { Text(stringResource(R.string.upd_action_update)) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text(stringResource(R.string.upd_background), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
      Switch(notify, { prefs.notify = it; notify = it; UpdateScheduler.sync(context) })
    }
    Text(
      stringResource(if (notify) R.string.upd_caption_notify else R.string.upd_caption_manual) +
        if (notify && !UpdateNotifier.canShow(context)) " " + stringResource(R.string.upd_caption_no_notif) else "",
      style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

/** Main screen (Play build): a newer version on Google Play, until updated or closed for that version. */
@Composable
fun UpdateBanner() {
  val context = LocalContext.current
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { refresh(context) } }
  val prefs = remember(context) { StoreUpdatePrefs(context) }
  var dismissed by remember { mutableIntStateOf(prefs.dismissedVersionCode) }
  val code = StoreUpdates.available.collectAsStateWithLifecycle().value
  if (code == null || code == dismissed) return
  Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
    Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      Icon(Icons.Filled.SystemUpdate, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
      Spacer(Modifier.size(10.dp))
      Text(stringResource(R.string.upd_store_available), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
      TextButton(onClick = { StoreUpdates.openStore(context) }) { Text(stringResource(R.string.upd_action_update)) }
      IconButton(onClick = { prefs.dismissedVersionCode = code; dismissed = code }) { Icon(Icons.Filled.Close, stringResource(R.string.upd_dismiss)) }
    }
  }
}

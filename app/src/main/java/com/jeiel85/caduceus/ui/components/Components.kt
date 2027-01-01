package com.jeiel85.caduceus.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.jeiel85.caduceus.R

@Composable
fun relativeTime(epochSec: Double, nowMs: Long = System.currentTimeMillis()): String {
  if (epochSec <= 0) return ""
  val d = (nowMs / 1000.0 - epochSec).toLong()
  return when {
    d < 60 -> stringResource(R.string.time_now)
    d < 3600 -> stringResource(R.string.time_min, (d / 60).toInt())
    d < 86_400 -> stringResource(R.string.time_hour, (d / 3600).toInt())
    d < 7 * 86_400 -> stringResource(R.string.time_day, (d / 86_400).toInt())
    else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date((epochSec * 1000).toLong()))
  }
}

/** Where a session came from, in the user's language. Unknown sources show as-is. */
@Composable
fun sourceLabel(source: String): String = when (source) {
  "cron" -> stringResource(R.string.source_cron)
  "tui", "cli" -> stringResource(R.string.source_terminal)
  "telegram" -> stringResource(R.string.source_telegram)
  "kanban" -> stringResource(R.string.source_kanban)
  else -> source
}

@Composable
fun statusLabel(status: String): String = when (status) {
  "ok", "success", "completed" -> stringResource(R.string.status_ok)
  "error", "failed" -> stringResource(R.string.status_error)
  "stopped" -> stringResource(R.string.gateway_state_stopped)
  "connected" -> stringResource(R.string.state_connected)
  "disconnected" -> stringResource(R.string.state_disconnected)
  "running" -> stringResource(R.string.state_running)
  "starting" -> stringResource(R.string.gateway_state_starting)
  else -> status
}

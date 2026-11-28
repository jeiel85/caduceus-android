package com.jeiel85.caduceus.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.ui.theme.Brand

/** The winged staff, drawn in code so it scales crisply and needs no image assets. */
@Composable
fun BrandMark(size: Dp = 48.dp, modifier: Modifier = Modifier) {
  Canvas(modifier.size(size)) {
    val w = this.size.width
    val u = w / 108f
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    val wingL = Path().apply {
      moveTo(54 * u, 33 * u); cubicTo(46 * u, 27 * u, 36 * u, 26 * u, 27 * u, 29 * u)
      cubicTo(33 * u, 31 * u, 37 * u, 33 * u, 40 * u, 36 * u); cubicTo(35 * u, 36 * u, 31 * u, 37 * u, 28 * u, 39 * u)
      cubicTo(35 * u, 40 * u, 40 * u, 41 * u, 45 * u, 40 * u); cubicTo(47 * u, 39 * u, 51 * u, 37 * u, 54 * u, 36 * u); close()
    }
    val wingR = Path().apply {
      moveTo(54 * u, 33 * u); cubicTo(62 * u, 27 * u, 72 * u, 26 * u, 81 * u, 29 * u)
      cubicTo(75 * u, 31 * u, 71 * u, 33 * u, 68 * u, 36 * u); cubicTo(73 * u, 36 * u, 77 * u, 37 * u, 80 * u, 39 * u)
      cubicTo(73 * u, 40 * u, 68 * u, 41 * u, 63 * u, 40 * u); cubicTo(61 * u, 39 * u, 57 * u, 37 * u, 54 * u, 36 * u); close()
    }
    drawPath(wingL, Brand.Gold); drawPath(wingR, Brand.Gold)
    drawRect(Brand.GoldSoft, topLeft = p(52.4f, 30f), size = androidx.compose.ui.geometry.Size(3.2f * u, 52f * u))
    drawCircle(Brand.GoldSoft, radius = 4f * u, center = p(54f, 24f))
    val s1 = Path().apply { moveTo(48 * u, 42 * u); cubicTo(62 * u, 46 * u, 62 * u, 54 * u, 54 * u, 57 * u); cubicTo(46 * u, 60 * u, 46 * u, 67 * u, 54 * u, 70 * u); cubicTo(60 * u, 72 * u, 60 * u, 77 * u, 55 * u, 80 * u) }
    val s2 = Path().apply { moveTo(60 * u, 42 * u); cubicTo(46 * u, 46 * u, 46 * u, 54 * u, 54 * u, 57 * u); cubicTo(62 * u, 60 * u, 62 * u, 67 * u, 54 * u, 70 * u); cubicTo(48 * u, 72 * u, 48 * u, 77 * u, 53 * u, 80 * u) }
    drawPath(s1, Brand.Serpent, style = Stroke(3.2f * u, cap = StrokeCap.Round))
    drawPath(s2, Brand.Sky, style = Stroke(3.2f * u, cap = StrokeCap.Round))
  }
}

enum class Health { OK, WARN, BAD, IDLE }

@Composable
fun StatusDot(health: Health, modifier: Modifier = Modifier) {
  val c = when (health) {
    Health.OK -> MaterialTheme.colorScheme.secondary
    Health.WARN -> MaterialTheme.colorScheme.primary
    Health.BAD -> MaterialTheme.colorScheme.error
    Health.IDLE -> MaterialTheme.colorScheme.outline
  }
  Box(modifier.size(8.dp).clip(CircleShape).background(c))
}

@Composable
fun Pill(text: String, health: Health, modifier: Modifier = Modifier) {
  Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(50), modifier = modifier) {
    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      StatusDot(health)
      Spacer(Modifier.size(6.dp))
      Text(text, style = MaterialTheme.typography.labelMedium)
    }
  }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
  Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
    trailing?.invoke()
  }
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = RoundedCornerShape(24.dp),
    modifier = modifier.fillMaxWidth(),
  ) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() } }
}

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

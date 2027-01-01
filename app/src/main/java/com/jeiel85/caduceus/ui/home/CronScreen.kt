package com.jeiel85.caduceus.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.model.CronRun
import com.jeiel85.caduceus.ui.components.SkeletonList
import com.jeiel85.caduceus.ui.components.relativeTime
import com.jeiel85.caduceus.ui.components.rememberHaptics
import com.jeiel85.caduceus.ui.components.statusLabel
import com.jeiel85.caduceus.ui.kit.Bead
import com.jeiel85.caduceus.ui.kit.Fact
import com.jeiel85.caduceus.ui.kit.LightButton
import com.jeiel85.caduceus.ui.kit.Note
import com.jeiel85.caduceus.ui.kit.OnRail
import com.jeiel85.caduceus.ui.kit.PartTitle
import com.jeiel85.caduceus.ui.kit.Tone
import com.jeiel85.caduceus.ui.staff.AgentState
import com.jeiel85.caduceus.ui.staff.Mood
import com.jeiel85.caduceus.ui.staff.Rail
import com.jeiel85.caduceus.ui.staff.StaffMark
import com.jeiel85.caduceus.ui.theme.lume
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CronScreen(
  jobs: List<CronJob>, loading: Boolean, onRefresh: () -> Unit, onAction: (CronJob, String) -> Unit,
  loadRuns: suspend (CronJob) -> List<CronRun>, onOpenRun: (CronRun, CronJob) -> Unit,
) {
  var detail by remember { mutableStateOf<CronJob?>(null) }
  detail?.let { j -> ModalBottomSheet(onDismissRequest = { detail = null }, containerColor = lume.raised) { CronDetail(j, loadRuns) { detail = null; onOpenRun(it, j) } } }
  PullToRefreshBox(isRefreshing = loading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
    if (jobs.isNotEmpty()) Rail()
    LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
      if (jobs.isEmpty() && !loading) item { Note(stringResource(R.string.cron_empty), stringResource(R.string.cron_empty_hint), mark = { StaffMark(AgentState(Mood.REST), 72.dp) }) }
      if (loading && jobs.isEmpty()) item { Box(Modifier.padding(20.dp)) { SkeletonList(rows = 3, height = 150.dp) } }
      items(jobs, key = { it.id }) { j -> Box(Modifier.animateItem()) { CronRow(j, onAction) { detail = j } } }
    }
  }
}

@Composable
internal fun CronDetail(j: CronJob, loadRuns: suspend (CronJob) -> List<CronRun>, onOpenRun: (CronRun) -> Unit) {
  val c = lume
  var runs by remember(j.id) { mutableStateOf<List<CronRun>?>(null) }
  LaunchedEffect(j.id) { runs = runCatching { loadRuns(j) }.getOrDefault(emptyList()) }
  LazyColumn(contentPadding = PaddingValues(start = 22.dp, end = 22.dp, bottom = 36.dp)) {
    item { Text(j.name.ifEmpty { j.id }, style = MaterialTheme.typography.headlineSmall, color = c.ink) }
    item { Text("${j.scheduleDisplay} · ${j.profile}", Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = c.soft) }
    item { PartTitle(stringResource(R.string.cron_prompt)) }
    item { Text(j.prompt, Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.sunk).padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = c.ink) }
    item { PartTitle(stringResource(R.string.cron_runs)) }
    val r = runs
    if (r == null) item { CircularProgressIndicator(Modifier.padding(8.dp).size(24.dp), strokeWidth = 2.dp, color = c.you) }
    else if (r.isEmpty()) item { Text(stringResource(R.string.cron_runs_empty), color = c.soft, style = MaterialTheme.typography.bodyMedium) }
    else items(r, key = { "run-" + it.sessionId }) { run ->
      // A run that never woke the agent (unchanged monitor tick, script-only job) is an output
      // doc, not a conversation: it shows what the doc says and opens nothing.
      val quiet = run.suppressed || (!run.isSession && com.jeiel85.caduceus.watch.CronWatch.isSilentDoc(run.preview))
      val output = if (run.isSession || quiet) null
        else com.jeiel85.caduceus.watch.CronWatch.docText(run.preview)?.let(com.jeiel85.caduceus.ui.notify.ActivityNotifier::plainText)
      Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).then(if (run.isSession) Modifier.clickable { onOpenRun(run) } else Modifier).padding(vertical = 11.dp), verticalAlignment = Alignment.Top) {
        Bead(if (run.isSession) c.agent else c.faint, Modifier.padding(start = 2.dp, top = 7.dp), hollow = quiet)
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(relativeTime(run.startedAt), style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.weight(1f))
            Text(
              when {
                run.isSession -> pluralStringResource(R.plurals.chats_messages, run.messageCount, run.messageCount)
                quiet -> stringResource(R.string.cron_run_quiet)
                else -> stringResource(R.string.cron_run_output)
              },
              style = MaterialTheme.typography.bodySmall, color = if (run.isSession) c.you else c.soft,
            )
          }
          output?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.soft, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)) }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CronRow(j: CronJob, onAction: (CronJob, String) -> Unit, onDetails: () -> Unit) {
  val haptics = rememberHaptics(); val c = lume
  var fired by remember(j.id) { mutableStateOf(false) }
  LaunchedEffect(fired) { if (fired) { delay(1800); fired = false } }
  val failing = j.lastStatus == "error" || j.lastStatus == "failed" || !j.lastError.isNullOrEmpty()
  val paused = j.paused || !j.enabled
  OnRail(if (failing) c.bad else if (paused) c.faint else c.agent, at = 30.dp, hollow = paused, size = 11.dp) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp, end = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(j.name.ifEmpty { j.id }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = if (paused) c.soft else c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        IconButton(onClick = onDetails) { Icon(Icons.Filled.Info, stringResource(R.string.cron_details), tint = c.soft) }
      }
      Text("${j.scheduleDisplay} · ${j.profile}", style = MaterialTheme.typography.bodyMedium, color = c.soft)
      FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (paused) Fact(stringResource(R.string.cron_paused), c.faint) else j.lastStatus?.let { Fact(statusLabel(it), if (failing) c.bad else c.agent) }
        j.nextRunAt?.takeIf { !paused }?.let { Fact(stringResource(R.string.cron_next, it.take(16).replace('T', ' ')), c.you) }
      }
      j.lastRunAt?.let { Text(stringResource(R.string.cron_last, it.take(16).replace('T', ' ')), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = c.soft) }
      j.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.bad, maxLines = 3, overflow = TextOverflow.Ellipsis) }
      FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LightButton(
          stringResource(R.string.cron_run_now), { haptics.confirm(); fired = true; onAction(j, "trigger") }, icon = if (fired) Icons.Filled.Check else Icons.Filled.PlayArrow, enabled = !fired, height = 48.dp,
        )
        LightButton(stringResource(if (paused) R.string.cron_resume else R.string.cron_pause), { haptics.tick(); onAction(j, if (paused) "resume" else "pause") }, tone = Tone.QUIET, height = 48.dp)
      }
    }
  }
}

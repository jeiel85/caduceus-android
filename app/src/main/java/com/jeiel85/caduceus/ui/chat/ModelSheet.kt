package com.jeiel85.caduceus.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.ModelOptions
import com.jeiel85.caduceus.data.model.Role

/** A model switch Hermes wants confirmed first (an expensive model): its own words in [message]. */
data class ModelConfirm(val provider: String, val model: String, val message: String)

/** What the chat's model sheet shows (docs/DECISIONS.md D-028). */
data class ModelPickerState(
  val loading: Boolean = false,
  val options: ModelOptions? = null,
  /** The server has no model list (an older Hermes): the effort can still be set, a model through `/model`. */
  val unavailable: Boolean = false,
  val error: String? = null,
  /** This chat's thinking effort, as Hermes names it; null until read. */
  val effort: String? = null,
  val confirm: ModelConfirm? = null,
  /** A switch is on its way. */
  val busy: Boolean = false,
)

/** The chat screen's hooks into the model sheet. */
class ModelControls(
  val onOpen: () -> Unit, val onModel: (provider: String, model: String) -> Unit, val onEffort: (String) -> Unit,
  val onConfirm: (ModelConfirm) -> Unit, val onDismissConfirm: () -> Unit,
)

/** Pure rules of the model sheet, unit-tested on the JVM. */
object ModelPick {
  /** Thinking efforts offered, weakest first, as `config.set reasoning` takes them (hermes_constants.py). */
  val EFFORTS = listOf("none", "minimal", "low", "medium", "high", "xhigh")

  /** The `config.set model` value for a picked row: the provider is named, so a model two providers list goes where it was picked. */
  fun value(model: String, provider: String): String = if (provider.isBlank()) model else "$model --provider $provider"

  /** The chips to show: [EFFORTS], plus the chat's own effort when it is one this list does not name (`max`). */
  fun efforts(current: String?): List<String> = if (current.isNullOrBlank() || current in EFFORTS) EFFORTS else EFFORTS + current

  /** What `config.set model` answered. */
  sealed interface Answer {
    /** Hermes wants a yes first (an expensive model), in its own words. */
    data class Confirm(val ask: ModelConfirm) : Answer
    /** The chat now runs on [model]; [note] is Hermes' remark on the switch, empty when it has none. */
    data class Switched(val model: String, val note: String) : Answer
  }

  /** Reads the answer to a pick of [model] from [provider]. A server that names no model back is taken at the pick. */
  fun answer(res: org.json.JSONObject, provider: String, model: String): Answer =
    if (res.optBoolean("confirm_required")) Answer.Confirm(ModelConfirm(provider, model, res.optString("confirm_message")))
    else Answer.Switched(res.optString("value").ifEmpty { model }, res.optString("warning").trim())

  /** The effort a `config.set reasoning` answer names, or [asked] when it names none. */
  fun effortSet(res: org.json.JSONObject?, asked: String): String = res?.optString("value")?.ifEmpty { null } ?: asked

  /** Whether [model] is the one the chat runs on ([current] may carry its provider in front: `anthropic/claude-…`). */
  fun isCurrent(current: String, model: String): Boolean = current.isNotBlank() && (current == model || current.endsWith("/$model") || model.endsWith("/$current"))
}

/** A conversation as plain text for the share sheet: its older parts first, each line saying who wrote it. */
object ChatExport {
  fun text(title: String, you: String, bot: String, history: List<ThreadBlock>, messages: List<ChatMessage>): String = buildString {
    if (title.isNotBlank()) append("# ").append(title.trim()).append("\n\n")
    history.forEach { b ->
      if (b.messages.isEmpty()) return@forEach
      append("## ").append(b.label).append("\n\n")
      b.messages.forEach { m -> line(if (m.role == Role.USER) you else bot, m.text) }
    }
    messages.forEach { m ->
      // What a slash command printed is not part of the conversation.
      if (!m.commandOutput) line(if (m.role == Role.USER) you else bot, listOfNotNull(m.reply?.let { "> " + it.text.lineSequence().first() }, m.text).joinToString("\n"))
    }
  }.trimEnd()

  private fun StringBuilder.line(who: String, text: String) {
    if (text.isBlank()) return
    append(who).append(":\n").append(text.trim()).append("\n\n")
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelSheet(state: ModelPickerState, current: String, controls: ModelControls, onDismiss: () -> Unit) {
  LaunchedEffect(Unit) { controls.onOpen() }
  ModalBottomSheet(onDismissRequest = onDismiss) {
    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      item {
        Text(stringResource(R.string.model_effort), style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          ModelPick.efforts(state.effort).forEach { e ->
            FilterChip(state.effort == e, { if (state.effort != e) controls.onEffort(e) }, enabled = !state.busy, label = { Text(effortLabel(e)) })
          }
        }
        Text(stringResource(R.string.model_scope), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(stringResource(R.string.model_title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
          if (state.loading || state.busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        }
        if (current.isNotBlank()) Text(stringResource(R.string.model_current, current), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (state.unavailable) Text(stringResource(R.string.model_unavailable), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (!state.loading && state.error == null && state.options?.providers.isNullOrEmpty()) {
          Text(stringResource(R.string.model_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      state.options?.providers?.forEach { p ->
        item(key = "p-" + p.slug) {
          Text(p.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
        }
        items(p.models.size, key = { p.slug + "/" + p.models[it] }) { i ->
          val m = p.models[i]
          // The same name under two providers is current only where the chat's provider is.
          val here = ModelPick.isCurrent(current, m) && (state.options.provider.isBlank() || state.options.model != current || state.options.provider == p.slug)
          Row(
            Modifier.fillMaxWidth().clickable(enabled = !state.busy) { controls.onModel(p.slug, m) }.padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(m, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (here) Icon(Icons.Filled.Check, stringResource(R.string.model_in_use), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
          }
        }
      }
    }
  }
  state.confirm?.let { c ->
    AlertDialog(
      onDismissRequest = controls.onDismissConfirm,
      title = { Text(c.model) },
      text = { Text(c.message.ifBlank { stringResource(R.string.model_confirm) }) },
      confirmButton = { TextButton(onClick = { controls.onConfirm(c) }) { Text(stringResource(R.string.model_switch)) } },
      dismissButton = { TextButton(onClick = controls.onDismissConfirm) { Text(stringResource(R.string.action_cancel)) } },
    )
  }
}

@Composable
private fun effortLabel(effort: String): String = when (effort) {
  "none" -> stringResource(R.string.effort_none)
  "minimal" -> stringResource(R.string.effort_minimal)
  "low" -> stringResource(R.string.effort_low)
  "medium" -> stringResource(R.string.effort_medium)
  "high" -> stringResource(R.string.effort_high)
  "xhigh" -> stringResource(R.string.effort_xhigh)
  else -> effort
}

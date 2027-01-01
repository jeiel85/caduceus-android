package com.jeiel85.caduceus.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.ApprovalRequest
import com.jeiel85.caduceus.ui.kit.LightButton
import com.jeiel85.caduceus.ui.kit.Tone
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.staff.GateLine
import com.jeiel85.caduceus.ui.theme.Mono
import com.jeiel85.caduceus.ui.theme.lume
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How far one permission reaches. The order is the weight: what is allowed for longer comes later and looks heavier. */
internal enum class Reach { ONCE, SESSION, ALWAYS, OTHER }

internal object GateRules {
  const val DENY = "deny"

  /** A choice that has just appeared does not take a tap: the finger may have been on its way to something else. */
  const val GUARD_MS = 450L

  fun reach(choice: String): Reach = when (choice) { "once" -> Reach.ONCE; "session" -> Reach.SESSION; "always" -> Reach.ALWAYS; else -> Reach.OTHER }

  /** What the server offers and nothing else, lightest first; words this app does not know come last, as the server wrote them. */
  fun permissions(choices: List<String>): List<String> = choices.filter { it != DENY }.distinct().sortedBy { reach(it).ordinal }
}

/**
 * The agent has stopped and asks before it runs a command. This panel takes the place of the message
 * box, so it is on screen wherever the conversation is scrolled to. The command is always shown whole.
 *
 * [ready] is false while the link is down: an answer given then would be lost.
 * [more] requests wait behind this one.
 */
@Composable
internal fun ApprovalGate(req: ApprovalRequest, ready: Boolean, more: Int, modifier: Modifier = Modifier, onStop: (() -> Unit)? = null, onChoice: (String) -> Unit) {
  var folded by rememberSaveable(req.requestId) { mutableStateOf(false) }
  var guard by remember(req.requestId) { mutableStateOf(true) }
  LaunchedEffect(req.requestId) { delay(GateRules.GUARD_MS); guard = false }
  // Kept here and not with the buttons: those are laid out anew when the room for them changes.
  // The choice pressed once that needs a second press; only the second one answers.
  val armed = rememberSaveable(req.requestId) { mutableStateOf<String?>(null) }
  // How tall that choice was where it was pressed: with more to say the panel may close ranks, and nothing may slide under the finger.
  val pressed = rememberSaveable(req.requestId) { mutableStateOf(0) }
  // One request, one answer: a second press cannot reach the next request.
  var answered by remember(req.requestId) { mutableStateOf(false) }
  // Still asked a while after the answer: it did not arrive (the link dropped just then), so it can be given again.
  LaunchedEffect(answered) { if (answered) { delay(3000); answered = false } }
  val open = ready && !guard && !answered
  // Read again at the press: two fingers can press two buttons before anything is drawn again.
  val answer: (String) -> Unit = { if (ready && !guard && !answered) { answered = true; onChoice(it) } }
  GateFrame(
    title = stringResource(R.string.approval_title), ink = lume.gate, folded = folded, onFold = { folded = it }, modifier = modifier,
    sub = if (more > 0) pluralStringResource(R.plurals.gate_more, more, more) else null, foldedLine = req.command.ifEmpty { req.description }, onStop = onStop,
  ) {
    GateBody(
      head = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          if (req.description.isNotEmpty()) Words(req.description, style = MaterialTheme.typography.bodyLarge, color = lume.ink)
          if (!ready) Words(stringResource(R.string.gate_offline), style = MaterialTheme.typography.bodyMedium, color = lume.gate)
        }
      },
      command = req.command, end = armed.value != null,
      choices = { tight, reveal -> Choices(req.choices, open, armed, pressed, tight, reveal, answer) },
    )
  }
}

/** The thread of light with its knot, a title, and what is asked. Folded, it is one line that stays in view. */
@Composable
internal fun GateFrame(
  title: String, ink: Color, folded: Boolean, onFold: (Boolean) -> Unit, modifier: Modifier = Modifier, sub: String? = null, foldedLine: String = "", onStop: (() -> Unit)? = null, body: @Composable () -> Unit,
) {
  val c = lume
  Column(
    modifier.fillMaxWidth().drawBehind {
      val line = 20.dp.toPx()
      drawRect(c.raised, Offset(0f, line), Size(size.width, size.height - line))
      drawRect(Brush.verticalGradient(listOf(ink.copy(alpha = if (c.dark) .16f else .10f), Color.Transparent), line, line + 150.dp.toPx()), Offset(0f, line), Size(size.width, (150.dp.toPx()).coerceAtMost((size.height - line).coerceAtLeast(0f))))
    }.semantics { liveRegion = LiveRegionMode.Assertive },
  ) {
    GateLine(Modifier.fillMaxWidth().height(40.dp), ink)
    Row(
      Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(if (folded) R.string.gate_unfold else R.string.gate_fold)) { onFold(!folded) }.padding(start = 20.dp, end = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(Modifier.weight(1f).padding(vertical = 2.dp)) {
        Words(title, style = MaterialTheme.typography.titleLarge, title = true)
        if (folded && foldedLine.isNotEmpty()) Text(foldedLine, style = Mono, color = c.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        sub?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = ink) }
      }
      // The message box with its Stop is not there while this is.
      onStop?.let { IconButton(it, Modifier.testTag("gate-stop")) { Icon(Icons.Filled.Stop, stringResource(R.string.chat_stop), tint = c.soft) } }
      IconButton({ onFold(!folded) }) { Icon(if (folded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, stringResource(if (folded) R.string.gate_unfold else R.string.gate_fold), tint = c.soft) }
    }
    if (folded) Spacer(Modifier.navigationBarsPadding().height(10.dp))
    else Box(Modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 14.dp)) { body() }
  }
}

/** How the panel uses the height it has. */
private enum class Fit { OPEN, TIGHT, SCROLLED, ALL }

/**
 * Everything at its full size when it fits. When it does not, the choices close up first, then only the
 * command scrolls and the choices stay in reach; with letters so large that little of the command would
 * be left, all of it scrolls.
 */
@Composable
private fun GateBody(head: @Composable () -> Unit, command: String, end: Boolean, choices: @Composable (tight: Boolean, reveal: () -> Boolean) -> Unit) {
  SubcomposeLayout { limits ->
    val free = Constraints(maxWidth = limits.maxWidth); val gap = 14.dp.roundToPx()
    // Copies that are measured and never shown, so they say nothing to a screen reader.
    fun height(of: String, content: @Composable () -> Unit) = subcompose(of) { Box(Modifier.clearAndSetSemantics {}) { content() } }.sumOf { it.measure(free).height }
    fun spaced(h: Int) = if (h > 0) h + gap else 0
    val max = if (limits.hasBoundedHeight) limits.maxHeight else Int.MAX_VALUE
    val headH = spaced(height("head?", head)); val commandH = if (command.isEmpty()) 0 else spaced(height("command?") { Command(command, null) })
    val tightH = height("tight?") { choices(true) { false } }; val left = max - headH - tightH - gap
    val fit = when {
      headH + commandH + height("choices?") { choices(false) { false } } <= max -> Fit.OPEN
      headH + commandH + tightH <= max -> Fit.TIGHT
      left >= 148.dp.roundToPx() -> Fit.SCROLLED
      else -> Fit.ALL
    }
    val shown = subcompose("shown") {
      Whole(fit == Fit.ALL, end) { reveal ->
        if (headH > 0) head()
        if (command.isNotEmpty()) Command(command, if (fit == Fit.SCROLLED) left.toDp() else null)
        choices(fit == Fit.TIGHT || fit == Fit.SCROLLED, reveal)
      }
    }.map { it.measure(free.copy(maxHeight = if (limits.hasBoundedHeight) max else Constraints.Infinity)) }
    layout(limits.maxWidth, shown.maxOf { it.height }) { shown.forEach { it.place(0, 0) } }
  }
}

/**
 * The parts under each other. When they [scroll], a line under them says so until the end is reached, since the
 * choices are down there. [end]: a choice was pressed and asks something back, so the end is shown. The parts get
 * a way to show the end themselves; it says whether there was anything left to show.
 */
@Composable
private fun Whole(scroll: Boolean, end: Boolean, parts: @Composable (reveal: () -> Boolean) -> Unit) {
  if (!scroll) return Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { parts { false } }
  val at = rememberScrollState(); val scope = rememberCoroutineScope()
  LaunchedEffect(end) { if (end) { withFrameNanos {}; at.scrollTo(at.maxValue) } }
  Column {
    Column(Modifier.weight(1f, fill = false).verticalScroll(at), verticalArrangement = Arrangement.spacedBy(14.dp)) { parts { at.canScrollForward.also { if (it) scope.launch { at.animateScrollTo(at.maxValue) } } } }
    if (at.canScrollForward) MoreBelow(stringResource(R.string.gate_below), Modifier.testTag("below").clickable { scope.launch { at.animateScrollTo(at.value + at.viewportSize * 4 / 5) } })
  }
}

@Composable
private fun MoreBelow(text: String, modifier: Modifier) = Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
  Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(18.dp), tint = lume.gate); Spacer(Modifier.width(4.dp))
  Words(text, style = MaterialTheme.typography.labelMedium, color = lume.gate)
}

/** The command, every character of it. In a [room] too low for it, it scrolls and says that there is more. */
@Composable
private fun Command(command: String, room: androidx.compose.ui.unit.Dp?) {
  val c = lume; val scroll = rememberScrollState(); val scope = rememberCoroutineScope()
  val more = room != null && scroll.canScrollForward
  Column(Modifier.fillMaxWidth().then(if (room != null) Modifier.heightIn(max = room) else Modifier)) {
    Row(
      // A weight in a column of unlimited height is given no height at all: only where the room is limited.
      (if (room != null) Modifier.weight(1f, fill = false) else Modifier).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.sunk)
        .drawBehind { drawRect(c.gate, size = Size(3.dp.toPx(), size.height)) },
    ) {
      SelectionContainer(Modifier.weight(1f).then(if (room != null) Modifier.verticalScroll(scroll) else Modifier)) {
        Text(command, Modifier.padding(start = 17.dp, end = 14.dp, top = 13.dp, bottom = 13.dp).testTag("command"), style = Mono.copy(fontSize = MaterialTheme.typography.bodyMedium.fontSize * .96f, lineHeight = MaterialTheme.typography.bodyMedium.lineHeight), color = c.ink)
      }
    }
    if (room != null) Row(
      Modifier.fillMaxWidth().heightIn(min = 34.dp).alpha(if (more) 1f else .55f).clickable(enabled = more) { scope.launch { scroll.animateScrollTo(scroll.value + scroll.viewportSize * 4 / 5) } }.padding(top = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(18.dp), tint = c.gate); Spacer(Modifier.width(4.dp))
      Text(stringResource(if (more) R.string.gate_command_more else R.string.gate_command_end), style = MaterialTheme.typography.labelMedium, color = c.gate)
    }
  }
}

/** What can be answered. [tight]: closer together, to leave the room to a long command. */
@Composable
private fun Choices(offered: List<String>, open: Boolean, armed: MutableState<String?>, pressed: MutableState<Int>, tight: Boolean, reveal: () -> Boolean, answer: (String) -> Unit) {
  val permissions = GateRules.permissions(offered)
  // While one of them asks "sure?", it has the place of them all: the panel keeps its size and the command its room.
  val asking = armed.value?.takeIf { it in permissions }
  Column(verticalArrangement = Arrangement.spacedBy(if (tight) 6.dp else 8.dp)) {
    if (permissions.isNotEmpty() && asking == null) Words(stringResource(R.string.gate_how_far), Modifier.padding(top = 2.dp), MaterialTheme.typography.titleSmall, lume.soft)
    permissions.forEach { p -> if (asking == null || asking == p) key(p) {
      // The new size at once: nothing moves under the finger while it fades in.
      AnimatedContent(asking == p, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) using SizeTransform(clip = false) { _, _ -> snap() } }, label = "arm") { sure ->
        if (sure) AlwaysSure(open, pressed.value, onBack = { armed.value = null }, onSure = { answer(p) })
        else {
          var height by remember { mutableStateOf(0) }
          ReachRow(p, open, tight, Modifier.onSizeChanged { height = it.height }) {
            // Asked back only from its last place, right above Deny: from there the second step can keep clear of the finger.
            if (GateRules.reach(p) != Reach.ALWAYS) answer(p) else if (!reveal()) { pressed.value = height; armed.value = p }
          }
        }
      }
    } }
    if (GateRules.DENY in offered) LightButton(
      stringResource(R.string.approval_deny), { answer(GateRules.DENY) }, Modifier.fillMaxWidth().padding(top = if (tight) 2.dp else 6.dp).testTag("deny"), Tone.QUIET, Icons.Filled.Close, open, if (tight) 48.dp else 54.dp,
    )
  }
}

@Composable
private fun reachInk(r: Reach): Color = when (r) { Reach.ONCE -> lume.you; Reach.SESSION -> lume.rod; else -> lume.gate }

/** One permission. The light under its name is as long as the permission lasts: a point, a stretch with an end, a line that leaves the panel. */
@Composable
private fun ReachRow(choice: String, open: Boolean, tight: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
  val c = lume; val r = GateRules.reach(choice); val src = remember { MutableInteractionSource() }
  val name = when (r) { Reach.ONCE -> stringResource(R.string.approval_once); Reach.SESSION -> stringResource(R.string.approval_session); Reach.ALWAYS -> stringResource(R.string.approval_always); Reach.OTHER -> choice }
  val hint = when (r) { Reach.ONCE -> R.string.gate_once_hint; Reach.SESSION -> R.string.gate_session_hint; Reach.ALWAYS -> R.string.gate_always_hint; Reach.OTHER -> null }
  Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (r == Reach.ONCE) c.youWash else c.high.copy(alpha = if (c.dark) .8f else .6f))
      .clickable(src, LocalIndication.current, enabled = open, role = Role.Button, onClick = onClick).testTag("allow-$choice").padding(vertical = if (tight) 9.dp else 12.dp).alpha(if (open) 1f else .6f),
  ) {
    if (tight) Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) { Words(name, style = MaterialTheme.typography.titleMedium); ReachLight(r, open, 14.dp, Modifier.weight(1f)) }
    else Words(name, Modifier.padding(horizontal = 16.dp), MaterialTheme.typography.titleMedium)
    hint?.let { Words(stringResource(it), Modifier.padding(start = 16.dp, end = 16.dp, top = if (tight) 0.dp else 2.dp), MaterialTheme.typography.bodySmall, c.soft) }
    if (!tight) ReachLight(r, open, 21.dp, Modifier.fillMaxWidth().padding(top = 9.dp))
  }
}

@Composable
private fun ReachLight(r: Reach, open: Boolean, start: androidx.compose.ui.unit.Dp, modifier: Modifier) {
  val c = lume; val ink = reachInk(r)
  val grow by animateFloatAsState(if (open) 1f else .25f, tween(420, easing = FastOutSlowInEasing), label = "reach")
  Box(modifier.height(10.dp).drawBehind {
    val y = size.height / 2; val from = start.toPx(); val w = 2.5.dp.toPx()
    val to = when (r) { Reach.ONCE, Reach.OTHER -> from; Reach.SESSION -> from + (size.width * .52f - from) * grow; Reach.ALWAYS -> from + (size.width - from) * grow }
    if (to > from) {
      if (c.dark) drawLine(ink.copy(alpha = .2f), Offset(from, y), Offset(to, y), w * 3.2f, StrokeCap.Round)
      drawLine(ink, Offset(from, y), Offset(to, y), w, if (r == Reach.ALWAYS) StrokeCap.Butt else StrokeCap.Round)
      if (r == Reach.SESSION) drawLine(ink, Offset(to, y - 5.dp.toPx()), Offset(to, y + 5.dp.toPx()), w, StrokeCap.Round)
    }
    if (c.dark) drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .6f), Color.Transparent), Offset(from, y), 12.dp.toPx()), 12.dp.toPx(), Offset(from, y))
    drawCircle(ink, 4.5.dp.toPx(), Offset(from, y))
  })
}

/**
 * The second step of "always": what it means, in place. The panel stands on its foot and grows upwards, so the place
 * of the first press, [row] pixels tall, is at the bottom of this one. All of it goes back: a second tap there allows nothing.
 */
@Composable
private fun AlwaysSure(open: Boolean, row: Int, onBack: () -> Unit, onSure: () -> Unit) {
  val c = lume
  // The same guard as for the whole panel: the press that opened this must not also answer it.
  var guard by remember { mutableStateOf(true) }
  LaunchedEffect(Unit) { delay(GateRules.GUARD_MS); guard = false }
  Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.gateWash).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Words(stringResource(R.string.gate_always_title), style = MaterialTheme.typography.titleMedium)
    Words(stringResource(R.string.gate_always_warn), style = MaterialTheme.typography.bodySmall, color = c.soft)
    LightButton(stringResource(R.string.approval_always), onSure, Modifier.fillMaxWidth().padding(top = 4.dp).testTag("always-sure"), Tone.GATE, enabled = open && !guard)
    val place = with(LocalDensity.current) { row.toDp() }
    Box(Modifier.fillMaxWidth().heightIn(min = place).pointerInput(Unit) { detectTapGestures { onBack() } }, contentAlignment = Alignment.Center) {
      LightButton(stringResource(R.string.gate_back), onBack, Modifier.fillMaxWidth().testTag("always-back"), Tone.QUIET, height = place.coerceIn(52.dp, 72.dp))
    }
  }
}

/** At most [part] of the height there is, so that some of the conversation stays in view above the panel. */
internal fun Modifier.upTo(part: Float) = layout { m, limits ->
  val p = m.measure(if (limits.hasBoundedHeight) limits.copy(minHeight = 0, maxHeight = (limits.maxHeight * part).toInt()) else limits)
  layout(p.width, p.height) { p.place(0, 0) }
}

/** Shows [content] rising from the bottom edge, and keeps the last one while it sinks. */
@Composable
internal fun <T : Any> Rising(value: T?, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
  var last by remember { mutableStateOf(value) }
  if (value != null) last = value
  AnimatedVisibility(value != null, modifier, enter = expandVertically(tween(320, easing = FastOutSlowInEasing), Alignment.Top) + fadeIn(tween(120)), exit = shrinkVertically(tween(240), Alignment.Top) + fadeOut(tween(200))) {
    last?.let { content(it) }
  }
}

/** What was picked and typed for a question so far. Kept by the screen: an approval can step in front, and the phone can be turned. */
internal class ClarifyDraft(val picked: SnapshotStateMap<String, Set<String>> = mutableStateMapOf(), val typed: SnapshotStateMap<String, String> = mutableStateMapOf()) {
  companion object {
    val Saver = androidx.compose.runtime.saveable.Saver<ClarifyDraft, ArrayList<ArrayList<String>>>(
      save = { d -> ArrayList(d.picked.map { (q, v) -> arrayListOf("p", q).apply { addAll(v) } } + d.typed.map { (q, v) -> arrayListOf("t", q, v) }) },
      restore = { rows -> ClarifyDraft().apply { rows.forEach { if (it[0] == "p") picked[it[1]] = it.drop(2).toSet() else typed[it[1]] = it[2] } } },
    )
  }
}

/** The agent's `clarify` questions, in the same place as an approval: pick a choice (or several), or type an answer. */
@Composable
internal fun ClarifyGate(req: com.jeiel85.caduceus.data.model.ClarifyRequest, draft: ClarifyDraft, ready: Boolean, modifier: Modifier = Modifier, onStop: (() -> Unit)? = null, onSubmit: (Map<String, Any>) -> Unit, onSkip: () -> Unit) {
  var folded by rememberSaveable(req.requestId) { mutableStateOf(false) }
  val picked = draft.picked; val typed = draft.typed
  // As on an approval: it can rise right where Deny was just pressed.
  var guard by remember(req.requestId) { mutableStateOf(true) }
  LaunchedEffect(req.requestId) { delay(GateRules.GUARD_MS); guard = false }
  val c = lume
  fun answerOf(q: com.jeiel85.caduceus.data.model.ClarifyQuestion): Any? {
    val own = typed[q.qid].orEmpty().trim(); val sel = picked[q.qid].orEmpty()
    return when {
      q.multiSelect -> (sel.toList() + listOfNotNull(own.ifEmpty { null })).ifEmpty { null }
      own.isNotEmpty() -> own
      else -> sel.firstOrNull()
    }
  }
  GateFrame(stringResource(R.string.clarify_title), c.agent, folded, { folded = it }, modifier, foldedLine = req.questions.firstOrNull()?.question.orEmpty(), onStop = onStop) {
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
      if (!ready) Words(stringResource(R.string.gate_offline), style = MaterialTheme.typography.bodyMedium, color = c.gate)
      req.questions.forEach { q ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(q.question, style = MaterialTheme.typography.titleMedium, color = c.ink)
          q.choices.forEach { raw ->
            val recommended = raw.endsWith(com.jeiel85.caduceus.data.model.ClarifyQuestion.RECOMMENDED)
            val choice = raw.removeSuffix(com.jeiel85.caduceus.data.model.ClarifyQuestion.RECOMMENDED).trim()
            val on = choice in picked[q.qid].orEmpty()
            Row(
              Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (on) c.youWash else c.high.copy(alpha = .6f))
                .clickable(role = if (q.multiSelect) Role.Checkbox else Role.RadioButton) {
                  val cur = picked[q.qid].orEmpty()
                  picked[q.qid] = if (q.multiSelect) (if (on) cur - choice else cur + choice) else (if (on) emptySet() else setOf(choice))
                  if (!q.multiSelect) typed.remove(q.qid)
                }.semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = on }.heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Box(Modifier.size(20.dp).drawBehind {
                val round = if (q.multiSelect) 6.dp.toPx() else size.width / 2
                if (on) drawRoundRect(c.you, cornerRadius = androidx.compose.ui.geometry.CornerRadius(round))
                else drawRoundRect(c.faint, cornerRadius = androidx.compose.ui.geometry.CornerRadius(round), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
              }, contentAlignment = Alignment.Center) { if (on) Icon(Icons.Filled.Check, null, Modifier.size(14.dp), tint = c.onYou) }
              Spacer(Modifier.width(13.dp))
              Text(choice, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = c.ink)
              if (recommended) Text(stringResource(R.string.clarify_recommended), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelMedium, color = c.agent)
            }
          }
          com.jeiel85.caduceus.ui.kit.Field(
            typed[q.qid].orEmpty(), { v -> typed[q.qid] = v; if (!q.multiSelect && v.isNotBlank()) picked.remove(q.qid) },
            stringResource(if (q.choices.isEmpty()) R.string.chat_input else R.string.clarify_other), maxLines = 4,
          )
        }
      }
      val answers = req.questions.mapNotNull { q -> answerOf(q)?.let { q.qid to it } }.toMap()
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LightButton(stringResource(R.string.clarify_skip), onSkip, Modifier.weight(1f), Tone.QUIET, enabled = ready && !guard)
        LightButton(stringResource(R.string.clarify_submit), { onSubmit(answers) }, Modifier.weight(1f), enabled = ready && !guard && answers.isNotEmpty())
      }
    }
  }
}

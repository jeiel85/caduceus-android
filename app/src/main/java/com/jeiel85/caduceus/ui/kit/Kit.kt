package com.jeiel85.caduceus.ui.kit

import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.ui.components.pressScale
import com.jeiel85.caduceus.ui.staff.RailEdge
import com.jeiel85.caduceus.ui.staff.RailX
import com.jeiel85.caduceus.ui.theme.lume

private val BETWEEN_HANGUL = Regex("(?<=[가-힣])(?=[가-힣])")

/** Korean words kept whole at the end of a line, for short text of the app itself (Android breaks inside them). */
fun String.wordsKept(): String = replace(BETWEEN_HANGUL, "\u2060")

/** Text of the app itself: see [wordsKept]. Screen readers and tests get the plain words. */
@Composable
fun Words(
  text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyMedium, color: Color = lume.ink,
  align: TextAlign? = null, maxLines: Int = Int.MAX_VALUE, title: Boolean = false,
) {
  Text(
    remember(text) { text.wordsKept() }, modifier.clearAndSetSemantics { this.text = AnnotatedString(text); if (title) heading() },
    color = color, style = style, textAlign = align, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
  )
}

/** The top of every screen but Home. Its height follows the letters, so large text is not cut. */
@Composable
fun TopLine(
  title: String, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null, sub: String? = null, mark: (@Composable () -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {},
) {
  Row(
    modifier.fillMaxWidth().background(lume.ground).windowInsetsPadding(WindowInsets.statusBars).heightIn(min = 60.dp).padding(start = if (onBack == null) 20.dp else 4.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    onBack?.let { IconButton(it) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = lume.ink) } }
    mark?.let { it(); Spacer(Modifier.size(10.dp)) }
    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
      Text(title, Modifier.semantics { heading() }, style = if (onBack == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium, color = lume.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
      if (!sub.isNullOrEmpty()) Text(sub, style = MaterialTheme.typography.labelSmall, color = lume.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    actions()
  }
}

/** What a button stands for (see [com.jeiel85.caduceus.ui.theme.Lume]). */
enum class Tone { YOU, GATE, QUIET, BAD }

/** The app's button. YOU and GATE are lit; QUIET and BAD are an outline. */
@Composable
fun LightButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, tone: Tone = Tone.YOU, icon: ImageVector? = null, enabled: Boolean = true, height: Dp = 52.dp) {
  val c = lume; val src = remember { MutableInteractionSource() }; val shape = CircleShape
  val fill = when (tone) { Tone.YOU -> c.you; Tone.GATE -> c.gate; else -> Color.Transparent }
  val ink = when (tone) { Tone.YOU -> c.onYou; Tone.GATE -> c.onGate; Tone.QUIET -> c.ink; Tone.BAD -> c.bad }
  val lit = tone == Tone.YOU || tone == Tone.GATE
  Row(
    modifier.pressScale(src).alpha(if (enabled) 1f else .42f)
      .drawBehind {
        // The button lights what is right around it.
        if (lit && enabled && c.dark) scale(1f, (size.height + 30.dp.toPx()) / (size.width + 30.dp.toPx())) {
          val r = size.width / 2 + 15.dp.toPx()
          drawCircle(Brush.radialGradient(0f to fill.copy(alpha = .5f), .72f to fill.copy(alpha = .3f), 1f to Color.Transparent, center = center, radius = r), r)
        }
      }
      .clip(shape)
      .then(if (lit) Modifier.background(Brush.verticalGradient(listOf(lerp(fill, Color.White, if (c.dark) .28f else .12f), fill))) else Modifier.border(BorderStroke(1.25.dp, if (tone == Tone.BAD) c.bad.copy(alpha = .6f) else c.hair), shape).background(c.raised))
      .clickable(src, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = height).padding(horizontal = 22.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
  ) {
    icon?.let { Icon(it, null, Modifier.size(20.dp), tint = ink); Spacer(Modifier.size(8.dp)) }
    Text(text, style = MaterialTheme.typography.labelLarge, color = ink, textAlign = TextAlign.Center)
  }
}

/** A word that can be pressed. */
@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = lume.you, enabled: Boolean = true) {
  Box(modifier.clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 14.dp).alpha(if (enabled) 1f else .45f), contentAlignment = Alignment.Center) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = color)
  }
}

/** A point of light: a state, or where a row hangs on the rail. */
@Composable
fun Bead(color: Color, modifier: Modifier = Modifier, size: Dp = 9.dp, hollow: Boolean = false) {
  val c = lume
  Box(modifier.size(size).drawBehind {
    val r = this.size.minDimension / 2
    if (c.dark && !hollow) drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .45f), Color.Transparent), center, r * 2.8f), r * 2.8f)
    drawCircle(c.ground, r * 1.45f); drawCircle(color, r)
    if (hollow) drawCircle(c.ground, r * .58f) else if (c.dark) drawCircle(Color.White.copy(alpha = .55f), r * .36f)
  })
}

/** A row hanging on the rail ([com.jeiel85.caduceus.ui.staff.Rail]) by its bead, which sits at [at] from the top of the row. */
@Composable
fun OnRail(color: Color, modifier: Modifier = Modifier, at: Dp = 24.dp, hollow: Boolean = false, size: Dp = 9.dp, content: @Composable () -> Unit) {
  Box(modifier.fillMaxWidth()) {
    Bead(color, Modifier.padding(start = RailX - size / 2, top = at - size / 2), size, hollow)
    Box(Modifier.padding(start = RailEdge)) { content() }
  }
}

/** The name of a part of a list. */
@Composable
fun PartTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
  Row(modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Words(text, Modifier.weight(1f), MaterialTheme.typography.titleSmall, lume.soft, title = true)
    trailing?.invoke()
  }
}

/** A short fact with its point of light. */
@Composable
fun Fact(text: String, color: Color, modifier: Modifier = Modifier) {
  Row(modifier.clip(CircleShape).background(lume.high).padding(horizontal = 11.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(7.dp).clip(CircleShape).background(color)); Spacer(Modifier.size(7.dp))
    Text(text, style = MaterialTheme.typography.labelMedium, color = lume.ink)
  }
}

/** One of a few choices in a row. */
@Composable
fun Pick(text: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, count: Int? = null, mark: (@Composable () -> Unit)? = null) {
  val c = lume; val k by animateFloatAsState(if (on) 1f else 0f, label = "pick")
  Row(
    modifier.clip(CircleShape).background(lerp(c.ground, c.youWash, k)).border(1.25.dp, lerp(c.hair, c.you, k), CircleShape)
      .clickable(role = Role.Tab, onClick = onClick).semantics { selected(on) }.heightIn(min = 40.dp).padding(horizontal = 15.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    mark?.let { it(); Spacer(Modifier.size(8.dp)) }
    Text(text, style = MaterialTheme.typography.labelLarge, color = lerp(c.soft, c.ink, k), maxLines = 1, overflow = TextOverflow.Ellipsis)
    count?.takeIf { it > 0 }?.let { Spacer(Modifier.size(7.dp)); Text("$it", style = MaterialTheme.typography.labelMedium, color = if (on) c.you else c.faint) }
  }
}

private fun androidx.compose.ui.semantics.SemanticsPropertyReceiver.selected(on: Boolean) { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = on }

/** A plate that holds a group of settings or a form. */
@Composable
fun Plate(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(22.dp), pad: Dp = 18.dp, gap: Dp = 12.dp, content: @Composable () -> Unit) {
  Column(modifier.fillMaxWidth().clip(shape).background(lume.raised).padding(pad), verticalArrangement = Arrangement.spacedBy(gap)) { content() }
}

/** An empty or failed list: what is so, and what can be done. */
@Composable
fun Note(title: String, body: String?, modifier: Modifier = Modifier, mark: (@Composable () -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
  Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
    mark?.invoke()
    Words(title, Modifier.widthIn(max = 420.dp), MaterialTheme.typography.titleLarge, align = TextAlign.Center)
    body?.takeIf { it.isNotBlank() }?.let { Words(it, Modifier.widthIn(max = 420.dp), MaterialTheme.typography.bodyMedium, lume.soft, TextAlign.Center) }
    action?.let { Spacer(Modifier.size(4.dp)); it() }
  }
}

/** A box to type in, with its name inside until something is there and above it after. */
@Composable
fun Field(
  value: String, onValue: (String) -> Unit, label: String, modifier: Modifier = Modifier, maxLines: Int = 1, enabled: Boolean = true, style: TextStyle = MaterialTheme.typography.bodyLarge,
  keyboard: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default, secret: Boolean = false, note: String? = null, bad: Boolean = false, hint: String? = null, minLines: Int = 1,
  trailing: (@Composable () -> Unit)? = null,
) {
  val c = lume; val src = remember { MutableInteractionSource() }; val on by src.collectIsFocusedAsState()
  val fill = if (c.dark) c.raised else Color.White; val none = Color.Transparent; val shape = RoundedCornerShape(16.dp)
  Column(modifier.fillMaxWidth()) {
    androidx.compose.material3.TextField(
      value, onValue, Modifier.fillMaxWidth().border(if (on || bad) 1.75.dp else 1.25.dp, if (bad) c.bad else if (on) c.you else c.hair, shape), enabled = enabled,
      label = { Text(label) }, singleLine = maxLines == 1, minLines = minLines, maxLines = maxLines, textStyle = style, placeholder = hint?.let { { Text(it, style = style) } }, keyboardOptions = keyboard,
      visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
      isError = bad, trailingIcon = trailing, shape = shape, interactionSource = src,
      colors = androidx.compose.material3.TextFieldDefaults.colors(
        focusedContainerColor = fill, unfocusedContainerColor = fill, disabledContainerColor = fill, errorContainerColor = fill,
        focusedIndicatorColor = none, unfocusedIndicatorColor = none, disabledIndicatorColor = none, errorIndicatorColor = none,
        focusedLabelColor = c.you, unfocusedLabelColor = c.soft, errorLabelColor = c.bad, cursorColor = c.you, focusedTextColor = c.ink, unfocusedTextColor = c.ink,
        focusedPlaceholderColor = c.faint, unfocusedPlaceholderColor = c.faint,
      ),
    )
    note?.let { Words(it, Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp), MaterialTheme.typography.bodySmall, if (bad) c.bad else c.soft) }
  }
}

/** A question before something that cannot be taken back (or is easily done by mistake). */
@Composable
fun Ask(text: String, yes: String, onNo: () -> Unit, bad: Boolean = false, title: String? = null, onYes: () -> Unit) {
  val c = lume
  androidx.compose.material3.AlertDialog(
    onDismissRequest = onNo, containerColor = c.raised, titleContentColor = c.ink, textContentColor = c.ink,
    title = title?.let { { Text(it) } }, text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
    confirmButton = { TextAction(yes, onYes, color = if (bad) c.bad else c.you) },
    dismissButton = { TextAction(stringResource(R.string.action_cancel), onNo, color = c.soft) },
  )
}

/** On or off: a bead at one end of its own short rail. */
@Composable
fun LightSwitch(on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
  val c = lume; val k by animateFloatAsState(if (on) 1f else 0f, label = "switch")
  Box(modifier.size(50.dp, 28.dp).alpha(if (enabled) 1f else .4f).drawBehind {
    val r = this.size.height / 2; val x = r + (this.size.width - 2 * r) * k
    drawRoundRect(lerp(c.high, c.youWash, k), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r))
    drawRoundRect(lerp(c.hair, c.you, k), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r), style = androidx.compose.ui.graphics.drawscope.Stroke(1.25.dp.toPx()))
    if (c.dark) drawCircle(Brush.radialGradient(listOf(c.you.copy(alpha = .5f * k), Color.Transparent), Offset(x, r), r * 1.5f), r * 1.5f, Offset(x, r))
    drawCircle(lerp(c.faint, c.you, k), r * .58f, Offset(x, r)); drawCircle(Color.White.copy(alpha = .55f * k), r * .2f, Offset(x, r))
  })
}

/** A setting that is on or off. The whole row turns it. */
@Composable
fun SwitchRow(title: String, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, body: String? = null, enabled: Boolean = true) {
  Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange).heightIn(min = 52.dp).padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      Words(title, style = MaterialTheme.typography.bodyLarge)
      body?.let { Words(it, style = MaterialTheme.typography.bodySmall, color = lume.soft) }
    }
    Spacer(Modifier.size(14.dp)); LightSwitch(on, enabled = enabled)
  }
}

/** One line of news above a screen (a newer version): what it is, what to do, and a way to put it away. */
@Composable
fun News(text: String, action: String?, onAction: () -> Unit, onClose: () -> Unit, closeLabel: String) {
  val c = lume
  Row(Modifier.fillMaxWidth().background(c.youWash).windowInsetsPadding(WindowInsets.statusBars).padding(start = RailX - 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(8.dp).clip(CircleShape).background(c.you))
    Words(text, Modifier.padding(start = 14.dp).weight(1f), MaterialTheme.typography.labelLarge)
    action?.let { TextAction(it, onAction) }
    IconButton(onClose) { Icon(androidx.compose.material.icons.Icons.Filled.Close, closeLabel, Modifier.size(20.dp), tint = c.soft) }
  }
}

/** A share of something, as light along a line with its bead at the end. */
@Composable
fun Thread(value: Float, ink: Color = lume.you) {
  val c = lume; val k by animateFloatAsState(value.coerceIn(0f, 1f), tween(900), label = "thread")
  Box(Modifier.fillMaxWidth().height(14.dp).drawBehind {
    val y = size.height / 2; val r = 5.dp.toPx(); val x = r + (size.width - 2 * r) * k
    drawLine(c.hair, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx())
    drawLine(Brush.horizontalGradient(listOf(ink.copy(alpha = .25f), ink), 0f, x), Offset(0f, y), Offset(x, y), 3.dp.toPx(), StrokeCap.Round)
    if (c.dark) drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .5f), Color.Transparent), Offset(x, y), r * 2.4f), r * 2.4f, Offset(x, y))
    drawCircle(ink, r, Offset(x, y)); drawCircle(Color.White.copy(alpha = .6f), r * .36f, Offset(x, y))
  })
}

package com.jeiel85.caduceus.ui.chat

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.ReplyQuote
import com.jeiel85.caduceus.ui.components.pressScale
import com.jeiel85.caduceus.ui.kit.TextAction
import com.jeiel85.caduceus.ui.theme.Mono
import com.jeiel85.caduceus.ui.theme.lume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the user writes. Its thread at the top is the end of the rail, so what is sent leaves from here. */
@Composable
internal fun Composer(
  draft: String, onDraft: (String) -> Unit, busy: Boolean, enabled: Boolean, onSend: () -> Unit, onStop: () -> Unit,
  photos: List<Uri>, onPickPhotos: () -> Unit, onRemovePhoto: (Uri) -> Unit, voice: VoiceInput,
  reply: ReplyQuote?, agentName: String, onCancelReply: () -> Unit, onQuote: (ReplyQuote) -> Unit,
  files: List<Uri>, onPickFiles: () -> Unit, onRemoveFile: (Uri) -> Unit,
) {
  val c = lume
  val ready = enabled && voice.phase == VoicePhase.IDLE
  val focus = remember { FocusRequester() }
  val keyboard = LocalSoftwareKeyboardController.current
  // Choosing Reply puts the cursor in the message box, ready to type.
  LaunchedEffect(reply) { if (reply != null && voice.phase == VoicePhase.IDLE) { runCatching { focus.requestFocus() }; keyboard?.show() } }
  Column(
    Modifier.fillMaxWidth().background(c.ground)
      .drawBehind { drawLine(Brush.horizontalGradient(listOf(c.you.copy(alpha = .0f), c.you.copy(alpha = .55f), c.hair, c.hair.copy(alpha = 0f))), Offset(0f, 0f), Offset(size.width, 0f), 1.25.dp.toPx()) }
      .navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
  ) {
    AnimatedVisibility(reply != null) {
      // Keeps showing the last quote while it slides away.
      var last by remember { mutableStateOf(reply) }
      if (reply != null) last = reply
      last?.let { q ->
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.AutoMirrored.Filled.Reply, null, Modifier.size(20.dp), tint = c.you)
          Spacer(Modifier.size(10.dp))
          QuoteBlock(q, agentName, c.ink, Modifier.weight(1f), lines = 1, onClick = { onQuote(q) })
          IconButton(onCancelReply, Modifier.size(44.dp)) { Icon(Icons.Filled.Close, stringResource(R.string.chat_reply_cancel), Modifier.size(18.dp), tint = c.soft) }
        }
      }
    }
    voice.error?.let { Text(it, Modifier.padding(start = 8.dp, bottom = 6.dp), color = c.bad, style = MaterialTheme.typography.bodySmall) }
    if (photos.isNotEmpty()) LazyRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      items(photos, key = { it.toString() }) { PhotoChip(it) { onRemovePhoto(it) } }
    }
    if (files.isNotEmpty()) {
      val resolver = LocalContext.current.contentResolver
      LazyRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(files, key = { it.toString() }) { uri ->
          Row(verticalAlignment = Alignment.CenterVertically) {
            FileChip(remember(uri) { fileName(resolver, uri) })
            IconButton({ onRemoveFile(uri) }, Modifier.size(44.dp)) { Icon(Icons.Filled.Close, stringResource(R.string.chat_file_remove), Modifier.size(16.dp), tint = c.soft) }
          }
        }
      }
    }
    // Typing a slash offers the commands (D-025); anything else after a slash still goes to the server as typed.
    val commands = remember(draft) { SlashCommands.suggest(draft) }
    if (commands.isNotEmpty() && enabled) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(18.dp)).background(c.raised)) {
      commands.forEach { cmd ->
        Row(
          Modifier.fillMaxWidth().clickable { onDraft("/" + cmd.name + if (cmd.takesArgument) " " else "") }.heightIn(min = 46.dp).padding(horizontal = 16.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("/" + cmd.name, style = Mono, color = c.you)
          Spacer(Modifier.size(12.dp))
          Text(stringResource(cmd.about), style = MaterialTheme.typography.bodySmall, color = c.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
      }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
      if (voice.phase == VoicePhase.IDLE) Row(
        Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(if (c.dark) c.raised else Color.White).alpha(if (enabled) 1f else .5f),
        verticalAlignment = Alignment.Bottom,
      ) {
        // One button for both kinds of attachment, as in Telegram: a photo, or any file.
        var attach by remember { mutableStateOf(false) }
        Box {
          IconButton({ attach = true }, Modifier.size(52.dp), enabled = enabled) { Icon(Icons.Filled.Add, stringResource(R.string.chat_attach), tint = c.soft) }
          DropdownMenu(attach, onDismissRequest = { attach = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.chat_attach_photo)) }, { attach = false; onPickPhotos() }, leadingIcon = { Icon(Icons.Filled.AddPhotoAlternate, null) }, enabled = photos.size < ImagePrep.MAX_PHOTOS)
            DropdownMenuItem({ Text(stringResource(R.string.chat_attach_file)) }, { attach = false; onPickFiles() }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null) }, enabled = files.size < FilePrep.MAX_FILES)
          }
        }
        val hint = stringResource(R.string.chat_input)
        BasicTextField(
          draft, onDraft, Modifier.weight(1f).focusRequester(focus).padding(top = 13.dp, bottom = 13.dp, end = 16.dp).semantics { if (draft.isEmpty()) contentDescription = hint },
          enabled = enabled, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink), maxLines = 6, cursorBrush = SolidColor(c.you),
          decorationBox = { field -> Box { if (draft.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis); field() } },
        )
      } else RecordingBar(voice, Modifier.weight(1f))
      Spacer(Modifier.size(8.dp))
      val send = draft.isNotBlank() || photos.isNotEmpty() || files.isNotEmpty()
      when {
        voice.phase == VoicePhase.RECORDING -> Orb(Icons.Filled.Check, stringResource(R.string.chat_voice_done), c.you, c.onYou, onClick = voice.finish)
        voice.phase == VoicePhase.TRANSCRIBING -> Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = c.you) }
        // While the bot works: Stop, or with something typed, send it on top (D-024).
        busy && !send -> Orb(Icons.Filled.Stop, stringResource(R.string.chat_stop), c.badWash, c.bad, lit = false, onClick = onStop)
        // Nothing typed: the same place starts a voice message, as in Telegram.
        !send -> Orb(Icons.Filled.Mic, stringResource(R.string.chat_voice), c.high, c.ink, ready, lit = false, onClick = voice.start)
        else -> Orb(Icons.Filled.ArrowUpward, stringResource(R.string.chat_send), c.you, c.onYou, ready, onClick = onSend)
      }
    }
  }
}

/** The round button at the end of the message box: the staff's orb, lit when there is something to send. */
@Composable
private fun Orb(icon: ImageVector, label: String, fill: Color, ink: Color, enabled: Boolean = true, lit: Boolean = true, onClick: () -> Unit) {
  val src = remember { MutableInteractionSource() }; val c = lume
  Box(
    Modifier.size(52.dp).pressScale(src).alpha(if (enabled) 1f else .45f)
      .drawBehind { if (lit && enabled && c.dark) drawCircle(Brush.radialGradient(listOf(fill.copy(alpha = .4f), Color.Transparent), center, size.width * .8f), size.width * .8f) }
      .clip(CircleShape).background(if (lit) Brush.radialGradient(listOf(lerp(fill, Color.White, if (c.dark) .5f else .25f), fill), Offset(46f, 38f), 110f) else SolidColor(fill))
      .clickable(src, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) { Icon(icon, label, tint = ink) }
}

/** A photo waiting to be sent: its preview with a button to take it off. */
@Composable
private fun PhotoChip(uri: Uri, onRemove: () -> Unit) {
  val resolver = LocalContext.current.contentResolver
  val bitmap by produceState<android.graphics.Bitmap?>(null, uri) { value = withContext(Dispatchers.IO) { ImagePrep.thumbnail(resolver, uri) } }
  Box(Modifier.size(84.dp).clip(RoundedCornerShape(16.dp)).background(lume.high)) {
    bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    IconButton(onRemove, Modifier.align(Alignment.TopEnd).size(40.dp)) {
      Box(Modifier.size(24.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Close, stringResource(R.string.chat_photo_remove), Modifier.size(15.dp), tint = Color.White) }
    }
  }
}

/** While a voice message is recorded: a pulsing dot, the time, and a way to throw it away. */
@Composable
private fun RecordingBar(voice: VoiceInput, modifier: Modifier) {
  val pulse by rememberInfiniteTransition(label = "rec").animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "dot")
  val c = lume
  Row(modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(c.raised).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(10.dp).alpha(if (voice.phase == VoicePhase.RECORDING) pulse else 1f).clip(CircleShape).background(c.bad))
    Spacer(Modifier.size(12.dp))
    Text(
      if (voice.phase == VoicePhase.RECORDING) "%d:%02d".format(voice.seconds / 60, voice.seconds % 60) else stringResource(R.string.chat_voice_transcribing),
      style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"), color = c.ink, modifier = Modifier.weight(1f),
    )
    if (voice.phase == VoicePhase.RECORDING) TextAction(stringResource(R.string.action_cancel), voice.cancel)
  }
}

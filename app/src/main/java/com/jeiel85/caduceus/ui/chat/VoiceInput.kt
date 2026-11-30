package com.jeiel85.caduceus.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import com.jeiel85.caduceus.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class VoicePhase { IDLE, RECORDING, TRANSCRIBING }

/** What the composer shows and does for a voice message (docs/DECISIONS.md D-018). */
class VoiceInput(
  val phase: VoicePhase,
  val seconds: Int,
  /** Why the last attempt gave nothing; shown above the composer until the next one. */
  val error: String?,
  val start: () -> Unit,
  /** Stops recording and sends it to the server for text. */
  val finish: () -> Unit,
  /** Stops recording and throws it away. */
  val cancel: () -> Unit,
)

/** Photos to send are kept as links across a screen rotation. */
internal val uriListSaver = listSaver<List<Uri>, String>(save = { list -> list.map(Uri::toString) }, restore = { list -> list.map(Uri::parse) })

/**
 * Record, transcribe, hand the words to [onWords] (the draft: the user reads and fixes them before
 * sending, as with any dictation). The microphone permission is asked for the first time it is used.
 */
@Composable
fun rememberVoiceInput(transcribe: suspend (ByteArray) -> Result<String>, onWords: (String) -> Unit): VoiceInput {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val recorder = remember { VoiceRecorder(context) }
  var phase by remember { mutableStateOf(VoicePhase.IDLE) }
  var seconds by remember { mutableIntStateOf(0) }
  var error by remember { mutableStateOf<String?>(null) }
  val words by rememberUpdatedState(onWords)
  val convert by rememberUpdatedState(transcribe)
  val noMic = stringResource(R.string.chat_voice_no_mic)
  val denied = stringResource(R.string.chat_voice_denied)
  val failed = stringResource(R.string.chat_voice_failed)
  val silent = stringResource(R.string.chat_voice_silent)

  DisposableEffect(Unit) { onDispose { recorder.cancel() } }
  LaunchedEffect(phase) {
    seconds = 0
    while (phase == VoicePhase.RECORDING) { delay(1_000); seconds++ }
  }

  fun begin() {
    error = null
    if (recorder.start()) phase = VoicePhase.RECORDING else error = noMic
  }

  val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) begin() else error = denied }

  return VoiceInput(
    phase, seconds, error,
    start = {
      if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin()
      else ask.launch(Manifest.permission.RECORD_AUDIO)
    },
    finish = {
      val audio = recorder.stop()
      if (audio == null) {
        phase = VoicePhase.IDLE
        error = silent
      } else {
        phase = VoicePhase.TRANSCRIBING
        scope.launch {
          convert(audio)
            .onSuccess { text -> if (text.isBlank()) error = silent else words(text) }
            .onFailure { error = failed }
          phase = VoicePhase.IDLE
        }
      }
    },
    cancel = { recorder.cancel(); phase = VoicePhase.IDLE },
  )
}

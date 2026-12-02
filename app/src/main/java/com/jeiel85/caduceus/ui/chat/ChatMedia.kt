package com.jeiel85.caduceus.ui.chat

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/** Reads what the user picked to send as a file; null when it cannot be read or is over [FilePrep.MAX_BYTES]. */
internal fun prepareFile(resolver: ContentResolver, uri: Uri): PreparedFile? = runCatching {
  val name = fileName(resolver, uri)
  val bytes = resolver.openInputStream(uri)?.use { input ->
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    while (true) {
      val n = input.read(buf)
      if (n < 0) break
      out.write(buf, 0, n)
      if (out.size() > FilePrep.MAX_BYTES) return null
    }
    out.toByteArray()
  } ?: return null
  PreparedFile(name, resolver.getType(uri) ?: "application/octet-stream", bytes)
}.getOrNull()

internal fun fileName(resolver: ContentResolver, uri: Uri): String = runCatching {
  resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
}.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

/** A file's name with a document icon: one the user is about to send, sent, or the bot points at. */
@Composable
internal fun FileChip(name: String, modifier: Modifier = Modifier, note: String? = null) {
  Row(
    modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 10.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.size(8.dp))
    Column {
      Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
      note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
  }
}

/**
 * Keyed by [mediaKey]: a picture stored on the Hermes server belongs to that server, so the same path on
 * another saved server is another picture (#65).
 */
private object MediaCache {
  private val bitmaps = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
  }
  fun get(key: String): Bitmap? = bitmaps.get(key)
  fun put(key: String, b: Bitmap) { bitmaps.put(key, b) }
}

private const val MAX_IMAGE_BYTES = 12 * 1024 * 1024L
private const val MAX_IMAGE_EDGE = 1600

/** Decoded no larger than [MAX_IMAGE_EDGE] on its long side, so a huge picture cannot exhaust memory. */
private fun decode(bytes: ByteArray): Bitmap? {
  val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
  BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
  var sample = 1
  while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_IMAGE_EDGE) sample *= 2
  return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** What [MediaCache] files a picture under: a web picture by its address, a server's picture by server and path. */
internal fun mediaKey(serverId: String?, ref: MediaRef): String = if (ref.remote) ref.source else serverId.orEmpty() + "\n" + ref.source

/** [serverId] is the server the picture was asked of; after a switch to another one it is not fetched from the new one. */
private fun load(context: Context, ref: MediaRef, serverId: String?): Bitmap? {
  val c = context.container
  val bytes = if (ref.remote) {
    // A picture on the web: fetched without the server's sign-in, which belongs to the Hermes server only.
    val client = c.http.newBuilder().followRedirects(true).build()
    client.newCall(Request.Builder().url(ref.source).build()).execute().use { r ->
      val body = r.body ?: return null
      if (!r.isSuccessful || body.contentLength() > MAX_IMAGE_BYTES) return null
      body.source().let { s -> s.request(MAX_IMAGE_BYTES + 1); if (s.buffer.size > MAX_IMAGE_BYTES) return null; s.buffer.readByteArray() }
    }
  } else {
    val online = c.connection.state.value as? com.jeiel85.caduceus.data.LinkState.Online ?: return null
    if (online.server.id != serverId) return null
    (c.connection.api ?: return null).media(ref.source)
  }
  return decode(bytes)
}

private sealed interface Shown {
  data object Loading : Shown
  data object Failed : Shown
  data class Ready(val bitmap: Bitmap) : Shown
}

/**
 * What the bot's message points at (D-025). A picture stored on the Hermes server is fetched through
 * the dashboard and shown; one on the web is shown after a tap (opening it tells that site the
 * phone's address); any other file is named, since the dashboard serves pictures only.
 */
@Composable
internal fun BotMedia(refs: List<MediaRef>) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    refs.forEach { ref ->
      when {
        !ref.image -> FileChip(ref.name, note = stringResource(R.string.media_on_server))
        else -> BotImage(ref)
      }
    }
  }
}

@Composable
private fun BotImage(ref: MediaRef) {
  val context = LocalContext.current
  var wanted by rememberSaveable(ref.source) { mutableStateOf(!ref.remote) }
  if (!wanted) {
    Surface(
      color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(14.dp),
      modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { wanted = true },
    ) {
      Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Image, null, Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.media_show_image, ref.label.ifBlank { ref.name }), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }
    return
  }
  val serverId = context.container.store.activeServerId
  val key = mediaKey(serverId, ref)
  val shown by produceState<Shown>(MediaCache.get(key)?.let { Shown.Ready(it) } ?: Shown.Loading, key) {
    if (value is Shown.Ready) return@produceState
    val bitmap = withContext(Dispatchers.IO) { runCatching { load(context.applicationContext, ref, serverId) }.getOrNull() }
    value = if (bitmap == null) Shown.Failed else { MediaCache.put(key, bitmap); Shown.Ready(bitmap) }
  }
  when (val s = shown) {
    Shown.Loading -> Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
    Shown.Failed -> FileChip(ref.name, note = stringResource(R.string.media_unavailable))
    is Shown.Ready -> Image(
      s.bitmap.asImageBitmap(), ref.label.ifBlank { null },
      Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Fit,
    )
  }
}

/** Reads a message aloud with the phone's own speech engine; one message at a time. */
internal class Speaker(context: Context) {
  /** The key of the message being read, for its button. */
  var speaking by mutableStateOf<String?>(null)
    private set
  private val app = context.applicationContext
  private var ready = false
  private var pending: Pair<String, String>? = null
  /** Started on the first message read: most conversations never use it. */
  private var tts: TextToSpeech? = null

  private fun start(): TextToSpeech = TextToSpeech(app) { status ->
    ready = status == TextToSpeech.SUCCESS
    val p = pending
    pending = null
    if (ready && p != null) say(p.first, p.second) else if (!ready) speaking = null
  }.also {
    it.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
      override fun onStart(utteranceId: String?) = Unit
      override fun onDone(utteranceId: String?) { if (speaking == utteranceId) speaking = null }
      @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { if (speaking == utteranceId) speaking = null }
      override fun onStop(utteranceId: String?, interrupted: Boolean) { if (speaking == utteranceId) speaking = null }
    })
  }

  /** Reads [text] as message [key], or stops when that message is the one being read. */
  fun toggle(key: String, text: String) {
    if (speaking == key) { stop(); return }
    if (text.isBlank()) return
    speaking = key
    if (tts == null) tts = start()
    if (ready) say(key, text) else pending = key to text
  }

  private fun say(key: String, text: String) {
    // The engine takes a limited length per call: long answers go in pieces, the last one under the message's id.
    val parts = text.chunked(TextToSpeech.getMaxSpeechInputLength().coerceAtMost(3500))
    parts.forEachIndexed { i, part ->
      tts?.speak(part, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, if (i == parts.lastIndex) key else "$key#$i")
    }
  }

  fun stop() { pending = null; speaking = null; tts?.stop() }
  fun release() { tts?.stop(); tts?.shutdown(); tts = null }
}

@Composable
internal fun rememberSpeaker(): Speaker {
  val context = LocalContext.current
  val speaker = remember { Speaker(context) }
  DisposableEffect(speaker) { onDispose { speaker.release() } }
  return speaker
}

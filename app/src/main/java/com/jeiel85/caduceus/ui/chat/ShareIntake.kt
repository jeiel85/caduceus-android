package com.jeiel85.caduceus.ui.chat

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.ui.home.BotAvatar
import com.jeiel85.caduceus.ui.kit.TextAction
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.theme.lume

/**
 * What another app handed over through the share sheet: it goes into a bot's message box, where the
 * user reads it and sends it. Nothing is sent by sharing alone.
 */
data class SharedContent(
  val text: String = "", val photos: List<Uri> = emptyList(), val files: List<Uri> = emptyList(),
  /** Photos and files left out because one message takes no more. */
  val dropped: Int = 0,
) {
  val isEmpty: Boolean get() = text.isBlank() && photos.isEmpty() && files.isEmpty()

  companion object {
    /** Null for an intent that shares nothing this app can take. [typeOf]: a stream's own type, when the intent's is a wildcard. */
    fun from(intent: Intent?, typeOf: (Uri) -> String?): SharedContent? {
      val action = intent?.action
      if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return null
      val streams: List<Uri> = if (action == Intent.ACTION_SEND_MULTIPLE) {
        androidx.core.content.IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
      } else {
        listOfNotNull(androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
      }
      // Only content the sharing app grants: a file path would be read with this app's own access.
      val granted = streams.filter { it.scheme == "content" }.distinct()
      val (photos, files) = granted.partition { (typeOf(it) ?: intent.type).orEmpty().startsWith("image/") }
      return of(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(), photos, files)
    }

    /** A shared page comes as its title (subject) and its address (text): both are kept, the title first. */
    internal fun of(subject: String?, text: String?, photos: List<Uri>, files: List<Uri>): SharedContent? {
      val body = text.orEmpty().trim()
      val title = subject.orEmpty().trim().takeUnless { it.isEmpty() || body.startsWith(it) }
      val words = ChatShare.capped(listOfNotNull(title, body.ifEmpty { null }).joinToString("\n"))
      val dropped = (photos.size - ImagePrep.MAX_PHOTOS).coerceAtLeast(0) + (files.size - FilePrep.MAX_FILES).coerceAtLeast(0)
      return SharedContent(words, photos.take(ImagePrep.MAX_PHOTOS), files.take(FilePrep.MAX_FILES), dropped).takeUnless { it.isEmpty }
    }
  }
}

/** Shared content waiting for its bot: one tap picks it and opens that conversation with the content in the message box. */
@Composable
fun ShareTargetDialog(share: SharedContent, bots: List<Profile>, onPick: (Profile) -> Unit, onDismiss: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss, containerColor = lume.raised,
    title = { Words(stringResource(R.string.share_pick_title), style = MaterialTheme.typography.headlineSmall, title = true) },
    text = {
      Column {
        val parts = listOfNotNull(
          share.text.takeIf { it.isNotBlank() },
          share.photos.size.takeIf { it > 0 }?.let { stringResource(R.string.share_photos, it) },
          share.files.size.takeIf { it > 0 }?.let { stringResource(R.string.share_files, it) },
        )
        Text(parts.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = lume.soft)
        if (share.dropped > 0) {
          Text(stringResource(R.string.share_dropped, share.dropped), style = MaterialTheme.typography.bodySmall, color = lume.bad)
        }
        Spacer(Modifier.size(8.dp))
        if (bots.isEmpty()) Text(stringResource(R.string.share_waiting), style = MaterialTheme.typography.bodyMedium)
        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
          bots.forEach { p ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onPick(p) }.heightIn(min = 56.dp).padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
              BotAvatar(p, 36.dp)
              Spacer(Modifier.size(12.dp))
              Text(p.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
          }
        }
      }
    },
    confirmButton = {},
    dismissButton = { TextAction(stringResource(R.string.action_cancel), onDismiss, color = lume.soft) },
  )
}

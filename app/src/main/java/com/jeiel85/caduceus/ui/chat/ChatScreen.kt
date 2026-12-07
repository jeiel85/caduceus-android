package com.jeiel85.caduceus.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import com.jeiel85.caduceus.ui.components.Haptics
import com.jeiel85.caduceus.ui.components.StreamingCaret
import com.jeiel85.caduceus.ui.components.pressScale
import com.jeiel85.caduceus.ui.components.rememberHaptics
import kotlinx.coroutines.launch
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.ApprovalRequest
import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.data.model.ClarifyQuestion
import com.jeiel85.caduceus.data.model.ClarifyRequest
import com.jeiel85.caduceus.data.model.ReplyQuote
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.net.ReplyFormat
import com.jeiel85.caduceus.ui.components.BrandMark
import com.jeiel85.caduceus.ui.theme.Brand
import com.jeiel85.caduceus.ui.theme.Mono

/** A tapped quote being looked for, and the id of the row it was tapped on (null: the reply bar's quote). */
private data class Seek(val quote: ReplyQuote, val rowId: String?, val tap: Int)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
  state: ChatUiState,
  onBack: () -> Unit,
  /** The words and the photos attached to them (docs/DECISIONS.md D-018). */
  onSend: (String, List<PreparedImage>, ReplyQuote?, List<PreparedFile>) -> Unit,
  onStop: () -> Unit,
  onApproval: (String) -> Unit,
  /** A recorded voice message to text, by the server. */
  onTranscribe: suspend (ByteArray) -> Result<String> = { Result.failure(UnsupportedOperationException()) },
  onClarify: (Map<String, Any>) -> Unit = {},
  onSkipClarify: () -> Unit = {},
  onRetry: () -> Unit = {},
  /** A bot's conversation (docs/DECISIONS.md D-016): its name in place of the session title. */
  titleOverride: String? = null,
  /** The bot's older sessions and alerts, shown above this session's messages. */
  history: List<ThreadBlock> = emptyList(),
  hasOlder: Boolean = false,
  loadingOlder: Boolean = false,
  onLoadOlder: () -> Unit = {},
  /** Shown as a top-bar action: leave the conversation being continued and start a new one. */
  onNewConversation: (() -> Unit)? = null,
  /** A bot's conversation: its profile picture can be changed or removed from the top bar's menu. */
  avatar: AvatarEdit? = null,
  /** Takes back a message that still waits on this phone (D-024). */
  onCancelQueued: (String) -> Unit = {},
  /** [ChatUiState.prefill] went into the message box. */
  onPrefillTaken: () -> Unit = {},
  /** Shared from another app: goes into the message box once, for the user to read and send. */
  share: SharedContent? = null,
  /** The model and thinking effort of this chat; null where they cannot be changed. */
  models: ModelControls? = null,
) {
  var draft by rememberSaveable { mutableStateOf("") }
  LaunchedEffect(state.prefill) { state.prefill?.let { draft = it; onPrefillTaken() } }
  val speaker = rememberSpeaker()
  // The message being answered (docs/DECISIONS.md D-019), shown above the message box until sent or dismissed.
  var replyTo by rememberSaveable(stateSaver = replySaver) { mutableStateOf<ReplyQuote?>(null) }
  val agentName = titleOverride ?: "Hermes"
  val askNotifications = com.jeiel85.caduceus.ui.notify.rememberNotificationAsk()
  val list = rememberLazyListState()
  val haptics = rememberHaptics()
  val scope = rememberCoroutineScope()
  val atBottom by remember { derivedStateOf { val info = list.layoutInfo; val last = info.visibleItemsInfo.lastOrNull(); last == null || last.index >= info.totalItemsCount - 1 } }
  // Rows above this session's messages: "load older", then each older block's label and messages.
  val above = (if (hasOlder) 1 else 0) + history.sumOf { 1 + it.messages.size }
  val hasHistory = history.isNotEmpty()
  // "This conversation" above the live rows; not when they start with an arrival, which has its own label.
  // Also when everything older sits below it (D-033): the old conversation is then told apart from what follows.
  val showLive = (hasHistory || state.arrivalLabels.isNotEmpty()) && state.messages.isNotEmpty() && state.messages.first().key !in state.arrivalLabels
  val liveLabel = if (showLive) 1 else 0
  val tailIndex = above + liveLabel + state.messages.size
  // New rows and cards glide into view; a reply growing in place is followed frame by frame below.
  // Stay pinned to the bottom while the reply grows, unless the user drags up to read; reaching the bottom resumes it.
  var follow by remember { mutableStateOf(true) }
  LaunchedEffect(state.messages.size, state.approval, state.clarify, hasHistory) {
    // Something arriving from the bot (D-023) does not pull a user who scrolled up to read; their own message does.
    // Sent from this screen ("u-"), not a user turn inside an arrived run ("x-").
    val own = state.messages.lastOrNull()?.let { it.role == Role.USER && it.key.startsWith("u-") } == true
    if ((state.messages.isNotEmpty() || hasHistory) && (follow || own)) list.animateScrollToItem(tailIndex)
  }
  val tail by rememberUpdatedState(tailIndex)
  LaunchedEffect(list) {
    list.interactionSource.interactions.collect { if (it is androidx.compose.foundation.interaction.DragInteraction.Start) follow = false }
  }
  LaunchedEffect(list) {
    snapshotFlow { list.isScrollInProgress || list.canScrollForward }.collect { moving -> if (!moving) follow = true }
  }
  LaunchedEffect(list) {
    snapshotFlow { follow && list.canScrollForward && !list.isScrollInProgress }.collect { if (it) list.scrollToItem(tail) }
  }
  // Tapping a quote scrolls to the quoted message and flashes it (QuoteJump.kt).
  val jumpRows = remember(history, state.messages, hasOlder, showLive) {
    buildList {
      var i = if (hasOlder) 1 else 0
      history.forEach { b ->
        i++ // the block's label
        b.messages.forEachIndexed { n, m ->
          val words = if (m.role == Role.USER) ReplyFormat.parse(m.text).second else m.text
          add(JumpRow(i++, m.role != Role.USER, words, id = b.key + "#" + n))
        }
      }
      if (showLive) i++
      state.messages.forEach { m -> add(JumpRow(i++, m.role != Role.USER, m.text, id = "live#" + m.key)) }
    }
  }
  var flash by remember { mutableStateOf<Int?>(null) }
  LaunchedEffect(flash) { if (flash != null) { kotlinx.coroutines.delay(1400); flash = null } }
  val context = LocalContext.current
  // A quote whose message is further up than what is loaded: older pages are read until it shows (QuoteJump.step).
  // The tapped row is found again by its id after each page: a page of older blocks lands above it and shifts its index.
  var seeking by remember { mutableStateOf<Seek?>(null) }
  val taps = remember { intArrayOf(0) }
  val rowsNow by androidx.compose.runtime.rememberUpdatedState(jumpRows)
  val olderNow by androidx.compose.runtime.rememberUpdatedState(hasOlder)
  val loadingNow by androidx.compose.runtime.rememberUpdatedState(loadingOlder)
  LaunchedEffect(seeking) {
    val s = seeking ?: return@LaunchedEffect
    var pagesRead = 0
    while (true) {
      snapshotFlow { loadingNow }.first { !it }
      // No id: the quote in the reply bar, below every row.
      val before = if (s.rowId == null) Int.MAX_VALUE else rowsNow.firstOrNull { it.id == s.rowId }?.index
      val at = before?.let { QuoteJump.find(rowsNow, s.quote, it) }
      when (if (before == null) QuoteJump.Step.GIVE_UP else QuoteJump.step(at != null, olderNow, pagesRead)) {
        QuoteJump.Step.JUMP -> {
          // Scrolled from [scope]: clearing [seeking] cancels this effect, which would cut the scroll short.
          follow = false
          scope.launch { list.animateScrollToItem(at!!); flash = at }
          break
        }
        QuoteJump.Step.LOAD -> {
          pagesRead++
          onLoadOlder()
          // A load shows as loading and then as done, which the top of the loop waits for. One that ends at once
          // (offline, nothing to read) never shows as loading: after a short wait the search goes on, and so ends.
          kotlinx.coroutines.withTimeoutOrNull(500) { snapshotFlow { loadingNow }.first { it } }
        }
        QuoteJump.Step.GIVE_UP -> {
          android.widget.Toast.makeText(context, R.string.chat_quote_missing, android.widget.Toast.LENGTH_SHORT).show()
          break
        }
      }
    }
    seeking = null
  }
  val jumpTo: (ReplyQuote, Int) -> Unit = { q, before ->
    haptics.tick()
    // Numbered, so tapping the same quote again starts a new search.
    seeking = Seek(q, jumpRows.firstOrNull { it.index == before }?.id, ++taps[0])
  }

  var modelSheet by rememberSaveable { mutableStateOf(false) }
  if (modelSheet && models != null) ModelSheet(state.picker, state.model, models) { modelSheet = false }

  Scaffold(
    topBar = {
      CenterAlignedTopAppBar(
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
        title = {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(titleOverride ?: state.title.ifEmpty { stringResource(R.string.chat_new) }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            val sub = listOfNotNull(state.profile.takeIf { titleOverride == null }, state.model.ifEmpty { null }).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        },
        actions = {
          onNewConversation?.let { go ->
            IconButton(onClick = { haptics.tick(); go() }) { Icon(Icons.Filled.Add, stringResource(R.string.thread_new_conversation)) }
          }
          val canExport = state.messages.any { it.text.isNotBlank() } || history.any { it.messages.isNotEmpty() }
          // The model can be changed only in a live session: not while connecting, not in a read-only transcript.
          val canPick = models != null && !state.connecting && !state.reconnecting && state.errorCode == null
          if (avatar != null || canExport || canPick) {
            var menu by remember { mutableStateOf(false) }
            // Registered whether or not there is a picture to change: a launcher cannot come and go with the menu.
            val pickAvatar = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { avatar?.onPick?.invoke(it) } }
            val you = stringResource(R.string.export_you)
            val exportTitle = titleOverride ?: state.title
            Box {
              IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.chats_more)) }
              androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                if (canPick) androidx.compose.material3.DropdownMenuItem(
                  text = { Text(stringResource(R.string.model_menu)) }, onClick = { menu = false; modelSheet = true },
                )
                if (canExport) androidx.compose.material3.DropdownMenuItem(
                  text = { Text(stringResource(R.string.export_menu)) },
                  onClick = { menu = false; shareText(context, ChatExport.text(exportTitle, you, agentName, history, state.messages)) },
                )
                avatar?.let { a ->
                  androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(R.string.avatar_change)) },
                    onClick = { menu = false; pickAvatar.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                  )
                  if (a.hasPicture) androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(R.string.avatar_remove)) }, onClick = { menu = false; a.onRemove() },
                  )
                }
              }
            }
          }
        },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
      )
    },
  ) { pad ->
    Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
      AnimatedVisibility(state.reconnecting) {
        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
          Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
              if (state.reconnectAttempt > 1) stringResource(R.string.chat_reconnect_attempt, state.reconnectAttempt) else stringResource(R.string.chat_reconnect),
              Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            androidx.compose.material3.TextButton(onClick = { haptics.tick(); onRetry() }) { Text(stringResource(R.string.action_retry_now)) }
          }
        }
      }
      Box(Modifier.weight(1f).fillMaxWidth()) {
        when {
          state.connecting -> CircularProgressIndicator(Modifier.align(Alignment.Center))
          state.messages.isEmpty() && !hasHistory -> EmptyChat(Modifier.align(Alignment.Center)) { haptics.confirm(); askNotifications(); onSend(it, emptyList(), null, emptyList()) }
          else -> LazyColumn(
            state = list,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
          ) {
            if (hasOlder) item(key = "older") {
              Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (loadingOlder) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else androidx.compose.material3.TextButton(onClick = { haptics.tick(); onLoadOlder() }) { Text(stringResource(R.string.thread_load_older)) }
              }
            }
            var start = if (hasOlder) 1 else 0
            history.forEach { b ->
              val report = BotThread.reportCount(b)
              val first = start + 1
              start = first + b.messages.size
              item(key = "h-" + b.key) { BlockLabel(b) }
              items(b.messages.size, key = { i -> "h-" + b.key + "-" + i }) { i ->
                val m = b.messages[i]
                // A stored user message may start with a reply pointer (one sent here or a Telegram reply): shown as a quote.
                val row = remember(m) {
                  val (quote, words) = if (m.role == Role.USER) ReplyFormat.parse(m.text) else null to m.text
                  ChatMessage("h-${b.key}-$i", m.role, words, reply = quote)
                }
                val at = first + i
                Flash(flash == at) {
                  MessageRow(row, haptics, agentName, speaker, cron = i < report, onQuote = { jumpTo(it, at) }) { replyTo = it }
                }
              }
            }
            if (showLive) item(key = "live") { BlockLabel(null) }
            val liveStart = start + liveLabel
            // No fade-in: while a reply grows and the list follows it, rows already on screen were faded in again (a flicker).
            itemsIndexed(state.messages, key = { _, m -> m.key }) { i, m ->
              val at = liveStart + i
              Column(Modifier.animateItem(fadeInSpec = null), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Something that reached the bot while this conversation is open starts with its own label.
                state.arrivalLabels[m.key]?.let { BlockLabel(it) }
                m.linkGap?.let { LinkGapLine(it) } ?: Flash(flash == at) { MessageRow(m, haptics, agentName, speaker, onQuote = { jumpTo(it, at) }, onCancelQueued = { onCancelQueued(m.key) }) { q -> replyTo = q } }
              }
            }
            item(key = "tail") {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.busy && (state.thinking || state.messages.lastOrNull { it.linkGap == null }?.let { it.role == Role.USER || it.text.isEmpty() } == true)) {
                  ThinkingDots(state.status ?: stringResource(R.string.chat_thinking))
                }
                state.approval?.let { ApprovalCard(it) { c -> haptics.confirm(); onApproval(c) } }
                state.clarify?.let { ClarifyCard(it, onSubmit = { a -> haptics.confirm(); onClarify(a) }, onSkip = { haptics.tick(); onSkipClarify() }) }
              }
            }
          }
        }
        androidx.compose.animation.AnimatedVisibility(
          !atBottom && (state.messages.isNotEmpty() || hasHistory), modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
          enter = androidx.compose.animation.scaleIn() + fadeIn(), exit = androidx.compose.animation.scaleOut() + fadeOut(),
        ) {
          SmallFloatingActionButton(onClick = { haptics.tick(); scope.launch { list.animateScrollToItem(tailIndex) } }) {
            Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.chat_scroll_bottom))
          }
        }
      }
      val errorText = when (state.errorCode) {
        "ws_blocked" -> stringResource(R.string.err_ws_blocked)
        "ws_auth" -> stringResource(R.string.err_ws_auth)
        ChatViewModel.KANBAN_OWNED -> stringResource(R.string.err_kanban_owned)
        else -> state.error
      }
      // Hermes will refuse this session again: a new conversation is the way on, not Retry.
      val refused = state.errorCode == ChatViewModel.KANBAN_OWNED || state.errorCode == ChatViewModel.RESUME_REFUSED
      errorText?.let {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).padding(vertical = 4.dp))
          when {
            refused -> onNewConversation?.let { go ->
              androidx.compose.material3.TextButton(onClick = { haptics.tick(); go() }) { Text(stringResource(R.string.thread_new_conversation)) }
            }
            state.errorCode != null -> androidx.compose.material3.TextButton(onClick = { haptics.tick(); onRetry() }) { Text(stringResource(R.string.action_retry)) }
          }
        }
      }
      var photos by rememberSaveable(stateSaver = uriListSaver) { mutableStateOf(emptyList<Uri>()) }
      val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ImagePrep.MAX_PHOTOS)) { picked ->
        photos = (photos + picked).distinct().take(ImagePrep.MAX_PHOTOS)
      }
      val voice = rememberVoiceInput(onTranscribe, onWords = { draft = if (draft.isBlank()) it else draft.trimEnd() + " " + it })
      var files by rememberSaveable(stateSaver = uriListSaver) { mutableStateOf(emptyList<Uri>()) }
      // Saved, so a rotation does not put the shared content back after it was sent or cleared.
      var shareTaken by rememberSaveable { mutableStateOf(false) }
      LaunchedEffect(share) {
        if (share == null || shareTaken) return@LaunchedEffect
        shareTaken = true
        if (share.text.isNotBlank()) draft = if (draft.isBlank()) share.text else draft.trimEnd() + "\n" + share.text
        photos = (photos + share.photos).distinct().take(ImagePrep.MAX_PHOTOS)
        files = (files + share.files).distinct().take(FilePrep.MAX_FILES)
      }
      val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked ->
        files = (files + picked).distinct().take(FilePrep.MAX_FILES)
      }
      val tooLarge = stringResource(R.string.chat_file_too_large, FilePrep.MAX_BYTES / (1024 * 1024))
      Composer(
        // No sending into a dead socket: while reconnecting or after a refused upgrade, Retry comes first.
        draft = draft, onDraft = { draft = it }, busy = state.busy, enabled = !state.connecting && !state.reconnecting && state.errorCode == null,
        photos = photos, onPickPhotos = { haptics.tick(); pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onRemovePhoto = { photos = photos - it }, voice = voice,
        files = files, onPickFiles = { haptics.tick(); pickFiles.launch(arrayOf("*/*")) }, onRemoveFile = { files = files - it },
        reply = replyTo, agentName = agentName, onCancelReply = { haptics.tick(); replyTo = null },
        onQuote = { jumpTo(it, tailIndex) },
        onSend = {
          haptics.confirm(); askNotifications()
          val words = draft
          val chosen = photos
          val docs = files
          val answering = replyTo
          // Commands about this screen are the app's own: a new conversation, stopping the answer.
          val local = SlashCommands.name(words).takeIf { chosen.isEmpty() && docs.isEmpty() && answering == null }
          if (local == SlashCommands.NEW && onNewConversation != null) { draft = ""; onNewConversation(); return@Composer }
          if (local == SlashCommands.STOP) { draft = ""; onStop(); return@Composer }
          draft = ""; photos = emptyList(); files = emptyList(); replyTo = null
          // Scaling a photo or reading a file takes a moment: off the main thread, then the message goes out.
          scope.launch {
            val ready = withContext(Dispatchers.IO) { chosen.mapNotNull { ImagePrep.prepare(context.contentResolver, it) } }
            val sending = withContext(Dispatchers.IO) { docs.map { it to prepareFile(context.contentResolver, it) } }
            if (sending.any { it.second == null }) {
              // Nothing goes out without a file the message was written about: the draft comes back to fix it.
              android.widget.Toast.makeText(context, tooLarge, android.widget.Toast.LENGTH_LONG).show()
              draft = words; photos = chosen; files = docs.filter { d -> sending.first { it.first == d }.second != null }; replyTo = answering
              return@launch
            }
            onSend(words, ready, answering, sending.mapNotNull { it.second })
          }
        },
        onStop = { haptics.confirm(); onStop() },
      )
    }
  }
}

/** The line above a block of the bot's timeline: where it came from and when. Null = the conversation being continued. */
@Composable
private fun BlockLabel(b: ThreadBlock?) {
  val what = when (b?.kind) {
    null -> stringResource(R.string.thread_current)
    ThreadBlock.Kind.CRON -> stringResource(R.string.thread_cron, b.label)
    ThreadBlock.Kind.TELEGRAM -> stringResource(R.string.source_telegram)
    ThreadBlock.Kind.ALERT -> stringResource(R.string.thread_alert)
    ThreadBlock.Kind.CHAT -> b.label.ifEmpty { stringResource(R.string.thread_chat) }
    ThreadBlock.Kind.TASK -> b.label.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.thread_task, it) } ?: stringResource(R.string.nav_tasks)
  }
  // The time of the block's first message (the divider sits above it); a block is placed by its latest activity.
  val time = (b?.messages?.firstOrNull()?.atEpochSec?.takeIf { it > 0 } ?: b?.atEpochSec)?.takeIf { it > 0 }?.let {
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date((it * 1000).toLong()))
  }
  Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    androidx.compose.material3.HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
    Text(
      listOfNotNull(what, time).joinToString(" · "), Modifier.padding(horizontal = 10.dp).widthIn(max = 280.dp),
      style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
    androidx.compose.material3.HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
  }
}

/** The server link dropped and came back while this chat was open (D-029); the reply in progress may have been cut. */
@Composable
private fun LinkGapLine(g: com.jeiel85.caduceus.data.model.LinkGap) {
  val fmt = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
  val text = stringResource(
    if (g.interrupted) R.string.chat_link_gap_interrupted else R.string.chat_link_gap,
    fmt.format(java.util.Date(g.downMs)), fmt.format(java.util.Date(g.upMs)),
  )
  Text(
    text, Modifier.fillMaxWidth().padding(horizontal = 24.dp), style = MaterialTheme.typography.labelSmall,
    color = MaterialTheme.colorScheme.outline, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
  )
}

@Composable
private fun EmptyChat(modifier: Modifier, onSuggest: (String) -> Unit) {
  val t = rememberInfiniteTransition(label = "float")
  val dy by t.animateFloat(-6f, 6f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "dy")
  Column(modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
    BrandMark(size = 76.dp, modifier = Modifier.graphicsLayer { translationY = dy })
    Text(stringResource(R.string.chat_empty_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    Text(stringResource(R.string.suggest_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    listOf(R.string.suggest_status, R.string.suggest_failures, R.string.suggest_news).forEach { id ->
      val text = stringResource(id)
      val src = remember { MutableInteractionSource() }
      Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().pressScale(src).clip(RoundedCornerShape(18.dp)).clickable(src, LocalIndication.current) { onSuggest(text) },
      ) { Text(text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium) }
    }
  }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
  m: ChatMessage, haptics: Haptics, agentName: String, speaker: Speaker, cron: Boolean = false,
  /** The quote in this message was tapped: scroll to the message it quotes. */
  onQuote: (ReplyQuote) -> Unit = {},
  onCancelQueued: () -> Unit = {},
  onReply: (ReplyQuote) -> Unit,
) {
  val clipboard = LocalClipboardManager.current
  val context = LocalContext.current
  var expanded by remember { mutableStateOf<String?>(null) }
  if (m.role == Role.USER) {
    // Tap or hold your own message for Reply / Copy / Share, or drag it left to reply, as in Telegram.
    var menu by remember { mutableStateOf(false) }
    val quote = { ReplyQuote(m.text, fromAgent = false) }
    SwipeToReply(enabled = m.text.isNotBlank(), haptics = haptics, onReply = { onReply(quote()) }) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
     Box {
      Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp),
        modifier = Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp))
          .combinedClickable(onClick = { haptics.tick(); menu = true }, onLongClick = { haptics.confirm(); menu = true }),
      ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          m.reply?.let { q -> QuoteBlock(q, agentName, MaterialTheme.colorScheme.onPrimaryContainer, onClick = { onQuote(q) }) }
          m.images.forEach { jpeg ->
            val bmp = remember(jpeg) { android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.asImageBitmap() }
            bmp?.let { Image(it, null, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.FillWidth) }
          }
          m.files.forEach { FileChip(it) }
          Text(m.text, color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyLarge)
          if (m.queued) {
            // Sent while the bot was working (D-024): it runs when that answer ends.
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(stringResource(R.string.chat_queued), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
              if (m.held) androidx.compose.material3.TextButton(onClick = { haptics.tick(); onCancelQueued() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(stringResource(R.string.action_cancel), style = MaterialTheme.typography.labelSmall)
              }
            }
          }
        }
      }
      androidx.compose.material3.DropdownMenu(menu, onDismissRequest = { menu = false }) {
        androidx.compose.material3.DropdownMenuItem(
          text = { Text(stringResource(R.string.chat_reply)) },
          leadingIcon = { Icon(Icons.AutoMirrored.Filled.Reply, null) },
          onClick = { menu = false; onReply(quote()) },
        )
        androidx.compose.material3.DropdownMenuItem(
          text = { Text(stringResource(R.string.chat_copy)) },
          leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
          onClick = { menu = false; clipboard.setText(AnnotatedString(m.text)) },
        )
        androidx.compose.material3.DropdownMenuItem(
          text = { Text(stringResource(R.string.chat_share)) },
          leadingIcon = { Icon(Icons.Filled.Share, null) },
          onClick = { menu = false; shareText(context, m.text) },
        )
      }
     }
    }
    }
  } else {
    // Paced so chunks flow in rather than land in jumps (StreamReveal.kt).
    // Pictures and files the answer points at are shown under its words, once it is complete (D-025).
    val (words, media) = remember(m.text, m.streaming) { if (m.streaming || m.commandOutput) m.text to emptyList() else MediaRefs.split(m.text) }
    val (shownText, revealing) = rememberRevealedText(words, m.streaming)
    val typing = m.streaming || revealing
    val quote = { ReplyQuote(m.text, fromAgent = true, cron = cron || m.cronReport) }
    // Only a finished answer can be answered: a growing one would be quoted half-written.
    SwipeToReply(enabled = !typing && m.text.isNotBlank(), haptics = haptics, onReply = { onReply(quote()) }) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      if (m.tools.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          m.tools.forEach { t ->
            AssistChip(
              onClick = { haptics.tick(); expanded = if (expanded == t.id) null else t.id },
              label = { Text(t.name, maxLines = 1, style = MaterialTheme.typography.labelMedium) },
              leadingIcon = {
                if (t.done) Icon(Icons.Filled.CheckCircle, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                else CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
              },
              colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
              border = null,
            )
          }
        }
        m.tools.firstOrNull { it.id == expanded }?.let { t ->
          Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Text(t.summary.ifEmpty { t.name }, style = Mono, modifier = Modifier.padding(12.dp))
          }
        }
      }
      if (shownText.isNotEmpty() || media.isNotEmpty()) {
        Row(verticalAlignment = Alignment.Top) {
          Box(Modifier.size(26.dp).clip(CircleShape).background(Brand.heroGradient), contentAlignment = Alignment.Center) { BrandMark(size = 18.dp) }
          Spacer(Modifier.size(10.dp))
          Column(Modifier.weight(1f)) {
            if (m.commandOutput) Text(shownText, style = Mono) else MarkdownText(shownText)
            if (media.isNotEmpty() && !typing) { Spacer(Modifier.size(8.dp)); BotMedia(media) }
            if (typing) StreamingCaret()
            if (!typing) {
              Row {
                IconButton(onClick = { haptics.tick(); clipboard.setText(AnnotatedString(m.text)) }, modifier = Modifier.size(32.dp).alpha(0.6f)) {
                  Icon(Icons.Filled.ContentCopy, stringResource(R.string.chat_copy), Modifier.size(16.dp))
                }
                IconButton(onClick = { haptics.tick(); onReply(quote()) }, modifier = Modifier.size(32.dp).alpha(0.6f)) {
                  Icon(Icons.AutoMirrored.Filled.Reply, stringResource(R.string.chat_reply), Modifier.size(16.dp))
                }
                IconButton(onClick = { haptics.tick(); shareText(context, m.text) }, modifier = Modifier.size(32.dp).alpha(0.6f)) {
                  Icon(Icons.Filled.Share, stringResource(R.string.chat_share), Modifier.size(16.dp))
                }
                val reading = speaker.speaking == m.key
                IconButton(onClick = { haptics.tick(); speaker.toggle(m.key, MarkdownParser.plain(words)) }, modifier = Modifier.size(32.dp).alpha(if (reading) 1f else 0.6f)) {
                  Icon(
                    if (reading) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                    stringResource(if (reading) R.string.chat_read_stop else R.string.chat_read_aloud), Modifier.size(16.dp),
                  )
                }
              }
            }
          }
        }
      }
    }
    }
  }
}

/** The system share sheet for a message's words, to send them on to another app. */
private fun shareText(context: android.content.Context, text: String) {
  val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, ChatShare.capped(text))
  context.startActivity(android.content.Intent.createChooser(send, null))
}

/** A message the list just scrolled to (a tapped quote's original): a tint that fades away. */
@Composable
private fun Flash(on: Boolean, content: @Composable () -> Unit) {
  val tint by androidx.compose.animation.animateColorAsState(
    if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent, tween(if (on) 150 else 900), label = "flash",
  )
  // A background, not a clip: a clip would cut off the row while it is dragged aside to reply.
  Box(Modifier.background(tint, RoundedCornerShape(16.dp))) { content() }
}

@Composable
private fun ThinkingDots(label: String) {
  val t = rememberInfiniteTransition(label = "dots")
  val a by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Box(Modifier.size(10.dp).alpha(a).clip(CircleShape).background(Brand.goldGradient))
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}

@Composable
private fun ApprovalCard(req: ApprovalRequest, onChoice: (String) -> Unit) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    shape = RoundedCornerShape(20.dp),
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.approval_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
      }
      if (req.description.isNotEmpty()) Text(req.description, color = MaterialTheme.colorScheme.onTertiaryContainer)
      if (req.command.isNotEmpty()) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = RoundedCornerShape(12.dp)) {
          Text(req.command, style = Mono, modifier = Modifier.padding(10.dp).fillMaxWidth())
        }
      }
      req.choices.filter { it != "deny" }.forEach { c ->
        Button(onClick = { onChoice(c) }, modifier = Modifier.fillMaxWidth()) {
          Text(
            when (c) {
              "once" -> stringResource(R.string.approval_once); "session" -> stringResource(R.string.approval_session)
              "always" -> stringResource(R.string.approval_always); else -> c
            },
          )
        }
      }
      if ("deny" in req.choices) OutlinedButton(onClick = { onChoice("deny") }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.approval_deny)) }
    }
  }
}

/** The agent's `clarify` questions: pick a choice (or several), or type an answer. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ClarifyCard(req: ClarifyRequest, onSubmit: (Map<String, Any>) -> Unit, onSkip: () -> Unit) {
  val picked = remember(req.requestId) { androidx.compose.runtime.mutableStateMapOf<String, Set<String>>() }
  val typed = remember(req.requestId) { androidx.compose.runtime.mutableStateMapOf<String, String>() }
  fun answerOf(q: ClarifyQuestion): Any? {
    val own = typed[q.qid].orEmpty().trim()
    val sel = picked[q.qid].orEmpty()
    return when {
      q.multiSelect -> (sel.toList() + listOfNotNull(own.ifEmpty { null })).ifEmpty { null }
      own.isNotEmpty() -> own
      else -> sel.firstOrNull()
    }
  }
  Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), shape = RoundedCornerShape(20.dp)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.HelpOutline, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.clarify_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
      }
      req.questions.forEach { q ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(q.question, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
          q.choices.forEach { raw ->
            val recommended = raw.endsWith(ClarifyQuestion.RECOMMENDED)
            val choice = raw.removeSuffix(ClarifyQuestion.RECOMMENDED).trim()
            val on = choice in picked[q.qid].orEmpty()
            val src = remember { MutableInteractionSource() }
            Surface(
              color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier.fillMaxWidth().pressScale(src).clip(RoundedCornerShape(14.dp)).clickable(src, LocalIndication.current) {
                val cur = picked[q.qid].orEmpty()
                picked[q.qid] = if (q.multiSelect) (if (on) cur - choice else cur + choice) else (if (on) emptySet() else setOf(choice))
                if (!q.multiSelect) typed.remove(q.qid)
              },
            ) {
              Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (q.multiSelect) androidx.compose.material3.Checkbox(on, null) else androidx.compose.material3.RadioButton(on, null)
                Spacer(Modifier.size(8.dp))
                Text(choice, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                if (recommended) {
                  Surface(color = MaterialTheme.colorScheme.tertiary, shape = RoundedCornerShape(50)) {
                    Text(stringResource(R.string.clarify_recommended), Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                      style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiary)
                  }
                }
              }
            }
          }
          androidx.compose.material3.OutlinedTextField(
            typed[q.qid].orEmpty(),
            { v -> typed[q.qid] = v; if (!q.multiSelect && v.isNotBlank()) picked.remove(q.qid) },
            modifier = Modifier.fillMaxWidth(), maxLines = 4,
            placeholder = { Text(stringResource(if (q.choices.isEmpty()) R.string.chat_input else R.string.clarify_other)) },
          )
        }
      }
      val answers = req.questions.mapNotNull { q -> answerOf(q)?.let { q.qid to it } }.toMap()
      Button(onClick = { onSubmit(answers) }, enabled = answers.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.clarify_submit)) }
      OutlinedButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.clarify_skip)) }
    }
  }
}

@Composable
private fun Composer(
  draft: String, onDraft: (String) -> Unit, busy: Boolean, enabled: Boolean, onSend: () -> Unit, onStop: () -> Unit,
  photos: List<Uri>, onPickPhotos: () -> Unit, onRemovePhoto: (Uri) -> Unit, voice: VoiceInput,
  reply: ReplyQuote?, agentName: String, onCancelReply: () -> Unit, onQuote: (ReplyQuote) -> Unit,
  files: List<Uri>, onPickFiles: () -> Unit, onRemoveFile: (Uri) -> Unit,
) {
  val ready = enabled && voice.phase == VoicePhase.IDLE
  val focus = remember { androidx.compose.ui.focus.FocusRequester() }
  val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
  // Choosing Reply puts the cursor in the message box, ready to type.
  LaunchedEffect(reply) { if (reply != null && voice.phase == VoicePhase.IDLE) { runCatching { focus.requestFocus() }; keyboard?.show() } }
  Surface(color = MaterialTheme.colorScheme.background) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
      AnimatedVisibility(reply != null) {
        // Keeps showing the last quote while it slides away.
        var last by remember { mutableStateOf(reply) }
        if (reply != null) last = reply
        last?.let { q ->
          Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.Reply, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.size(10.dp))
            QuoteBlock(q, agentName, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f), lines = 1, onClick = { onQuote(q) })
            IconButton(onClick = onCancelReply, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Close, stringResource(R.string.chat_reply_cancel), Modifier.size(18.dp)) }
          }
        }
      }
      voice.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp)) }
      if (photos.isNotEmpty()) {
        androidx.compose.foundation.lazy.LazyRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(photos, key = { it.toString() }) { PhotoChip(it) { onRemovePhoto(it) } }
        }
      }
      if (files.isNotEmpty()) {
        val resolver = LocalContext.current.contentResolver
        androidx.compose.foundation.lazy.LazyRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(files, key = { it.toString() }) { uri ->
            Row(verticalAlignment = Alignment.CenterVertically) {
              FileChip(remember(uri) { fileName(resolver, uri) })
              IconButton(onClick = { onRemoveFile(uri) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Close, stringResource(R.string.chat_file_remove), Modifier.size(16.dp))
              }
            }
          }
        }
      }
      // Typing a slash offers the commands (D-025); anything else after a slash still goes to the server as typed.
      val commands = remember(draft) { SlashCommands.suggest(draft) }
      if (commands.isNotEmpty() && enabled) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
          Column {
            commands.forEach { c ->
              Row(
                Modifier.fillMaxWidth().clickable { onDraft("/" + c.name + if (c.takesArgument) " " else "") }.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text("/" + c.name, style = Mono, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(12.dp))
                Text(stringResource(c.about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
          }
        }
      }
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        if (voice.phase == VoicePhase.IDLE) {
          // One button for both kinds of attachment, as in Telegram: a photo, or any file.
          var attach by remember { mutableStateOf(false) }
          Box {
            IconButton(onClick = { attach = true }, enabled = enabled, modifier = Modifier.size(48.dp)) {
              Icon(Icons.Filled.AttachFile, stringResource(R.string.chat_attach))
            }
            androidx.compose.material3.DropdownMenu(attach, onDismissRequest = { attach = false }) {
              androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_attach_photo)) }, leadingIcon = { Icon(Icons.Filled.AddPhotoAlternate, null) },
                enabled = photos.size < ImagePrep.MAX_PHOTOS, onClick = { attach = false; onPickPhotos() },
              )
              androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_attach_file)) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null) },
                enabled = files.size < FilePrep.MAX_FILES, onClick = { attach = false; onPickFiles() },
              )
            }
          }
          TextField(
            value = draft, onValueChange = onDraft, enabled = enabled,
            placeholder = { Text(stringResource(R.string.chat_input)) },
            modifier = Modifier.weight(1f).focusRequester(focus),
            maxLines = 6,
            shape = RoundedCornerShape(26.dp),
            colors = TextFieldDefaults.colors(
              focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
              focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
          )
        } else {
          RecordingBar(voice, Modifier.weight(1f))
        }
        Spacer(Modifier.size(8.dp))
        val send = draft.isNotBlank() || photos.isNotEmpty() || files.isNotEmpty()
        when {
          voice.phase == VoicePhase.RECORDING ->
            FilledIconButton(onClick = voice.finish, modifier = Modifier.size(52.dp)) { Icon(Icons.Filled.Check, stringResource(R.string.chat_voice_done)) }
          voice.phase == VoicePhase.TRANSCRIBING -> Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
          // While the bot works: Stop, or with something typed, send it on top (D-024).
          busy && !send -> FilledIconButton(onClick = onStop, modifier = Modifier.size(52.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Icon(Icons.Filled.Stop, stringResource(R.string.chat_stop), tint = MaterialTheme.colorScheme.onErrorContainer)
          }
          // Nothing typed: the same place starts a voice message, as in Telegram.
          !send -> FilledIconButton(onClick = voice.start, enabled = ready, modifier = Modifier.size(52.dp)) { Icon(Icons.Filled.Mic, stringResource(R.string.chat_voice)) }
          else -> FilledIconButton(onClick = onSend, enabled = ready, modifier = Modifier.size(52.dp)) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.chat_send)) }
        }
      }
    }
  }
}

/** A photo waiting to be sent: its preview with a button to take it off. */
@Composable
private fun PhotoChip(uri: Uri, onRemove: () -> Unit) {
  val resolver = LocalContext.current.contentResolver
  val bitmap by produceState<android.graphics.Bitmap?>(null, uri) { value = withContext(Dispatchers.IO) { ImagePrep.thumbnail(resolver, uri) } }
  Box(Modifier.size(72.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
    bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    IconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd).size(28.dp)) {
      Icon(Icons.Filled.Close, stringResource(R.string.chat_photo_remove), Modifier.size(18.dp), tint = Color.White)
    }
  }
}

/** While a voice message is recorded: a pulsing dot, the time, and a way to throw it away. */
@Composable
private fun RecordingBar(voice: VoiceInput, modifier: Modifier) {
  val pulse by rememberInfiniteTransition(label = "rec").animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "dot")
  Row(
    modifier.height(52.dp).clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.size(10.dp).alpha(if (voice.phase == VoicePhase.RECORDING) pulse else 1f).clip(CircleShape).background(MaterialTheme.colorScheme.error))
    Spacer(Modifier.size(10.dp))
    Text(
      if (voice.phase == VoicePhase.RECORDING) "%d:%02d".format(voice.seconds / 60, voice.seconds % 60) else stringResource(R.string.chat_voice_transcribing),
      style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f),
    )
    if (voice.phase == VoicePhase.RECORDING) {
      androidx.compose.material3.TextButton(onClick = voice.cancel) { Text(stringResource(R.string.action_cancel)) }
    }
  }
}

/** A quoted message: an accent bar, who wrote it, and its first [lines] lines. */
@Composable
private fun QuoteBlock(q: ReplyQuote, agentName: String, color: Color, modifier: Modifier = Modifier, lines: Int = 2, onClick: (() -> Unit)? = null) {
  val accent = MaterialTheme.colorScheme.primary
  Column(
    modifier.clip(RoundedCornerShape(6.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
      .background(accent.copy(alpha = 0.12f))
      .drawBehind { drawRect(accent, size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)) }
      .padding(start = 11.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
  ) {
    Text(
      if (q.fromAgent) agentName else stringResource(R.string.chat_quote_you),
      style = MaterialTheme.typography.labelMedium, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
    Text(
      remember(q.text) { MarkdownParser.plain(q.text) },
      style = MaterialTheme.typography.bodySmall, color = color.copy(alpha = 0.8f), maxLines = lines, overflow = TextOverflow.Ellipsis,
    )
  }
}

private val replySaver = androidx.compose.runtime.saveable.listSaver<ReplyQuote?, Any>(
  save = { q -> if (q == null) emptyList() else listOf(q.text, q.fromAgent, q.cron) },
  restore = { l -> if (l.isEmpty()) null else ReplyQuote(l[0] as String, l[1] as Boolean, l[2] as Boolean) },
)

/** The profile-picture actions of a bot's conversation: [onPick] gets the chosen photo, [onRemove] clears it. */
data class AvatarEdit(val hasPicture: Boolean, val onPick: (android.net.Uri) -> Unit, val onRemove: () -> Unit)

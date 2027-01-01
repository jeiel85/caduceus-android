package com.jeiel85.caduceus.ui.chat

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.ReplyQuote
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.net.ReplyFormat
import com.jeiel85.caduceus.ui.components.rememberHaptics
import com.jeiel85.caduceus.ui.kit.Note
import com.jeiel85.caduceus.ui.kit.OnRail
import com.jeiel85.caduceus.ui.kit.TextAction
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.staff.AgentState
import com.jeiel85.caduceus.ui.staff.Mood
import com.jeiel85.caduceus.ui.staff.Moods
import com.jeiel85.caduceus.ui.staff.Rail
import com.jeiel85.caduceus.ui.staff.Staff
import com.jeiel85.caduceus.ui.staff.StaffMark
import com.jeiel85.caduceus.ui.theme.Mono
import com.jeiel85.caduceus.ui.theme.lume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
  /** The request that was on screen, and the choice. */
  onApproval: (requestId: String, choice: String) -> Unit,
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

  val agent = Moods.of(state)
  val asked = state.approval != null || state.clarify != null
  // The keyboard would cover what is asked; the words typed so far stay in the message box.
  val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
  val focus = androidx.compose.ui.platform.LocalFocusManager.current
  LaunchedEffect(state.approval?.requestId, state.clarify?.requestId) { if (asked) { focus.clearFocus(); keyboard?.hide(); haptics.confirm() } }

  Column(Modifier.fillMaxSize().background(lume.ground)) {
      val who = titleOverride ?: state.title.ifEmpty { stringResource(R.string.chat_new) }
      val what = listOfNotNull(state.profile.takeIf { titleOverride == null }, moodWords(state, agent.mood).ifEmpty { null }).joinToString(" · ")
      Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).heightIn(min = 62.dp).padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
          IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = lume.ink) }
          StaffMark(agent, 40.dp)
          Column(Modifier.weight(1f).padding(start = 10.dp, top = 6.dp, bottom = 6.dp)) {
            Text(who, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, color = lume.ink)
            if (what.isNotEmpty()) Text(what, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = moodInk(agent.mood))
          }
          onNewConversation?.let { go ->
            IconButton(onClick = { haptics.tick(); go() }) { Icon(Icons.Filled.Add, stringResource(R.string.thread_new_conversation), tint = lume.ink) }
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
              IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.chats_more), tint = lume.ink) }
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
      }
    Column(Modifier.weight(1f).fillMaxWidth().imePadding()) {
      AnimatedVisibility(state.reconnecting) {
        Row(Modifier.fillMaxWidth().background(lume.rodWash).padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
          Words(
            if (state.reconnectAttempt > 1) stringResource(R.string.chat_reconnect_attempt, state.reconnectAttempt) else stringResource(R.string.chat_reconnect),
            Modifier.weight(1f).padding(vertical = 8.dp), MaterialTheme.typography.labelMedium,
          )
          TextAction(stringResource(R.string.action_retry_now), { haptics.tick(); onRetry() }, color = lume.ink)
        }
      }
      Box(Modifier.weight(1f).fillMaxWidth()) {
        when {
          state.connecting -> Note(stringResource(R.string.connecting), null, Modifier.align(Alignment.Center), mark = { StaffMark(agent, 96.dp) })
          state.messages.isEmpty() && !hasHistory -> EmptyChat(agent, Modifier.align(Alignment.Center)) { haptics.confirm(); askNotifications(); onSend(it, emptyList(), null, emptyList()) }
          else -> Rail(state = agent)
        }
        if (!state.connecting && (state.messages.isNotEmpty() || hasHistory)) LazyColumn(
            state = list,
            contentPadding = PaddingValues(top = 14.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize(),
          ) {
            if (hasOlder) item(key = "older") {
              Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (loadingOlder) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else TextAction(stringResource(R.string.thread_load_older), { haptics.tick(); onLoadOlder() })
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
              if (agent.mood == Mood.THINK) OnRail(lume.agent, at = 13.dp, hollow = true, size = 11.dp) {
                Text(state.status ?: stringResource(R.string.chat_thinking), Modifier.padding(end = ChatEnd), style = MaterialTheme.typography.bodyLarge, color = lume.agent)
              } else androidx.compose.foundation.layout.Spacer(Modifier.size(1.dp))
            }
          }
        androidx.compose.animation.AnimatedVisibility(
          !atBottom && (state.messages.isNotEmpty() || hasHistory), modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
          enter = androidx.compose.animation.scaleIn() + fadeIn(), exit = androidx.compose.animation.scaleOut() + fadeOut(),
        ) {
          SmallFloatingActionButton(onClick = { haptics.tick(); scope.launch { list.animateScrollToItem(tailIndex) } }, containerColor = lume.high, contentColor = lume.ink, shape = androidx.compose.foundation.shape.CircleShape) {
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
        Row(Modifier.fillMaxWidth().background(lume.badWash).padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(it, color = lume.ink, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
          when {
            refused -> onNewConversation?.let { go ->
              TextAction(stringResource(R.string.thread_new_conversation), { haptics.tick(); go() }, color = lume.ink)
            }
            state.errorCode != null -> TextAction(stringResource(R.string.action_retry), { haptics.tick(); onRetry() }, color = lume.ink)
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
      val linked = !state.connecting && !state.reconnecting && state.errorCode == null
      // What the agent waits for stands where the user would write, above every scroll position (docs/DECISIONS.md D-034).
      if (!asked) Composer(
        // No sending into a dead socket: while reconnecting or after a refused upgrade, Retry comes first.
        draft = draft, onDraft = { draft = it }, busy = state.busy, enabled = linked,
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
      // Recording has its buttons in the message box: when that gives way, what was said so far becomes words in it.
      LaunchedEffect(asked) { if (asked && voice.phase == VoicePhase.RECORDING) voice.finish() }
      val stop: (() -> Unit)? = if (state.busy && linked) ({ haptics.confirm(); onStop() }) else null
      Rising(state.approval) { req ->
        ApprovalGate(req, ready = linked, more = state.approvalsBehind.size, Modifier.upTo(.94f), onStop = stop) { c -> haptics.confirm(); onApproval(req.requestId, c) }
      }
      // Kept under the last question's id, so an answered panel does not go blank while it sinks.
      var askedId by rememberSaveable { mutableStateOf("") }
      state.clarify?.let { askedId = it.requestId }
      val answers = rememberSaveable(askedId, saver = ClarifyDraft.Saver) { ClarifyDraft() }
      Rising(state.clarify.takeIf { state.approval == null }) { q ->
        ClarifyGate(q, answers, ready = linked, Modifier.upTo(.94f), onStop = stop, onSubmit = { a -> haptics.confirm(); onClarify(a) }, onSkip = { haptics.tick(); onSkipClarify() })
      }
    }
  }
}

/** A conversation with nothing in it yet: the staff at rest, and a few things to ask. */
@Composable
private fun EmptyChat(state: AgentState, modifier: Modifier, onSuggest: (String) -> Unit) {
  val c = lume
  Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
    Staff(state, Modifier.fillMaxWidth().height(330.dp))
    Words(stringResource(R.string.chat_empty_hint), Modifier.padding(horizontal = 32.dp).widthIn(max = 460.dp), MaterialTheme.typography.bodyMedium, c.soft, androidx.compose.ui.text.style.TextAlign.Center)
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 16.dp).widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      listOf(R.string.suggest_status, R.string.suggest_failures, R.string.suggest_news).forEach { id ->
        val text = stringResource(id)
        Row(
          Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.youWash.copy(alpha = if (c.dark) .7f else .8f)).clickable { onSuggest(text) }.heightIn(min = 52.dp).padding(horizontal = 18.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Words(text, Modifier.weight(1f), MaterialTheme.typography.bodyMedium)
          Icon(Icons.Filled.ArrowUpward, null, Modifier.size(18.dp), tint = c.you)
        }
      }
    }
  }
}

/** What the agent is doing, in words, under its name. Only what the server said (see [Moods]). */
@Composable
private fun moodWords(state: ChatUiState, mood: Mood): String = when (mood) {
  Mood.LINK -> stringResource(R.string.connecting)
  Mood.LOST -> stringResource(R.string.chat_mood_lost)
  Mood.ASK -> stringResource(if (state.approval != null) R.string.approval_title else R.string.clarify_title)
  Mood.THINK -> state.status ?: stringResource(R.string.chat_thinking)
  Mood.WORK -> state.messages.lastOrNull { it.streaming }?.tools?.lastOrNull { !it.done }?.let { stringResource(R.string.chat_mood_tool, it.name) } ?: stringResource(R.string.chat_thinking)
  Mood.WRITE -> stringResource(R.string.chat_mood_writing)
  Mood.REST, Mood.UNKNOWN -> listOfNotNull(state.model.ifEmpty { null }).joinToString(" · ")
}

@Composable
private fun moodInk(mood: Mood): Color = when (mood) { Mood.ASK -> lume.gate; Mood.THINK, Mood.WORK, Mood.WRITE -> lume.agent; else -> lume.soft }

private val replySaver = androidx.compose.runtime.saveable.listSaver<ReplyQuote?, Any>(
  save = { q -> if (q == null) emptyList() else listOf(q.text, q.fromAgent, q.cron) },
  restore = { l -> if (l.isEmpty()) null else ReplyQuote(l[0] as String, l[1] as Boolean, l[2] as Boolean) },
)

/** The profile-picture actions of a bot's conversation: [onPick] gets the chosen photo, [onRemove] clears it. */
data class AvatarEdit(val hasPicture: Boolean, val onPick: (android.net.Uri) -> Unit, val onRemove: () -> Unit)

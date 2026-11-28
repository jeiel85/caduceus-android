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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Shield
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import com.jeiel85.caduceus.ui.components.Haptics
import com.jeiel85.caduceus.ui.components.StreamingCaret
import com.jeiel85.caduceus.ui.components.pressScale
import com.jeiel85.caduceus.ui.components.rememberHaptics
import kotlinx.coroutines.launch
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.ApprovalRequest
import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.ui.components.BrandMark
import com.jeiel85.caduceus.ui.theme.Brand
import com.jeiel85.caduceus.ui.theme.Mono

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
  state: ChatUiState,
  onBack: () -> Unit,
  onSend: (String) -> Unit,
  onStop: () -> Unit,
  onApproval: (String) -> Unit,
) {
  var draft by rememberSaveable { mutableStateOf("") }
  val list = rememberLazyListState()
  val haptics = rememberHaptics()
  val scope = rememberCoroutineScope()
  val atBottom by remember { derivedStateOf { val info = list.layoutInfo; val last = info.visibleItemsInfo.lastOrNull(); last == null || last.index >= info.totalItemsCount - 1 } }
  val lastText = state.messages.lastOrNull()?.text?.length ?: 0
  LaunchedEffect(state.messages.size, lastText, state.approval, state.busy) {
    if (state.messages.isNotEmpty()) list.animateScrollToItem(state.messages.size)
  }

  Scaffold(
    topBar = {
      CenterAlignedTopAppBar(
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
        title = {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(state.title.ifEmpty { stringResource(R.string.chat_new) }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            val sub = listOfNotNull(state.profile, state.model.ifEmpty { null }).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
      )
    },
  ) { pad ->
    Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
      AnimatedVisibility(state.reconnecting) {
        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
          Text(stringResource(R.string.chat_reconnect), Modifier.padding(8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
        }
      }
      Box(Modifier.weight(1f).fillMaxWidth()) {
        when {
          state.connecting -> CircularProgressIndicator(Modifier.align(Alignment.Center))
          state.messages.isEmpty() -> EmptyChat(Modifier.align(Alignment.Center)) { haptics.confirm(); onSend(it) }
          else -> LazyColumn(
            state = list,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
          ) {
            items(state.messages, key = { it.key }) { Box(Modifier.animateItem()) { MessageRow(it, haptics) } }
            item(key = "tail") {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.busy && (state.thinking || state.messages.lastOrNull()?.let { it.role == Role.USER || it.text.isEmpty() } == true)) {
                  ThinkingDots(state.status ?: stringResource(R.string.chat_thinking))
                }
                state.approval?.let { ApprovalCard(it) { c -> haptics.confirm(); onApproval(c) } }
              }
            }
          }
        }
        androidx.compose.animation.AnimatedVisibility(
          !atBottom && state.messages.isNotEmpty(), modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
          enter = androidx.compose.animation.scaleIn() + fadeIn(), exit = androidx.compose.animation.scaleOut() + fadeOut(),
        ) {
          SmallFloatingActionButton(onClick = { haptics.tick(); scope.launch { list.animateScrollToItem(state.messages.size) } }) {
            Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.chat_scroll_bottom))
          }
        }
      }
      state.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
      }
      Composer(
        draft = draft, onDraft = { draft = it }, busy = state.busy, enabled = !state.connecting,
        onSend = { haptics.confirm(); onSend(draft); draft = "" }, onStop = { haptics.confirm(); onStop() },
      )
    }
  }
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
private fun MessageRow(m: ChatMessage, haptics: Haptics) {
  val clipboard = LocalClipboardManager.current
  var expanded by remember { mutableStateOf<String?>(null) }
  if (m.role == Role.USER) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
      Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp),
        modifier = Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp))
          .combinedClickable(onClick = {}, onLongClick = { haptics.confirm(); clipboard.setText(AnnotatedString(m.text)) }),
      ) {
        Text(m.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyLarge)
      }
    }
  } else {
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
      if (m.text.isNotEmpty()) {
        Row(verticalAlignment = Alignment.Top) {
          Box(Modifier.size(26.dp).clip(CircleShape).background(Brand.heroGradient), contentAlignment = Alignment.Center) { BrandMark(size = 18.dp) }
          Spacer(Modifier.size(10.dp))
          Column(Modifier.weight(1f)) {
            if (m.text.isNotEmpty()) MarkdownText(m.text)
            if (m.streaming) StreamingCaret()
            if (!m.streaming) {
              IconButton(onClick = { haptics.tick(); clipboard.setText(AnnotatedString(m.text)) }, modifier = Modifier.size(32.dp).alpha(0.6f)) {
                Icon(Icons.Filled.ContentCopy, stringResource(R.string.chat_copy), Modifier.size(16.dp))
              }
            }
          }
        }
      }
    }
  }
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

@Composable
private fun Composer(draft: String, onDraft: (String) -> Unit, busy: Boolean, enabled: Boolean, onSend: () -> Unit, onStop: () -> Unit) {
  Surface(color = MaterialTheme.colorScheme.background) {
    Row(
      Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.Bottom,
    ) {
      TextField(
        value = draft, onValueChange = onDraft, enabled = enabled,
        placeholder = { Text(stringResource(R.string.chat_input)) },
        modifier = Modifier.weight(1f),
        maxLines = 6,
        shape = RoundedCornerShape(26.dp),
        colors = TextFieldDefaults.colors(
          focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
          focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
      )
      Spacer(Modifier.size(8.dp))
      AnimatedVisibility(busy, enter = fadeIn(), exit = fadeOut()) {
        FilledIconButton(onClick = onStop, modifier = Modifier.size(52.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
          Icon(Icons.Filled.Stop, stringResource(R.string.chat_stop), tint = MaterialTheme.colorScheme.onErrorContainer)
        }
      }
      AnimatedVisibility(!busy, enter = fadeIn(), exit = fadeOut()) {
        FilledIconButton(onClick = onSend, enabled = enabled && draft.isNotBlank(), modifier = Modifier.size(52.dp)) {
          Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.chat_send))
        }
      }
    }
  }
}

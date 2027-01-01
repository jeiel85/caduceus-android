package com.jeiel85.caduceus.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.ApprovalRequest
import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.ClarifyQuestion
import com.jeiel85.caduceus.data.model.ClarifyRequest
import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.model.CronRun
import com.jeiel85.caduceus.data.model.KanbanBoard
import com.jeiel85.caduceus.data.model.KanbanComment
import com.jeiel85.caduceus.data.model.KanbanDetail
import com.jeiel85.caduceus.data.model.KanbanEvent
import com.jeiel85.caduceus.data.model.KanbanLink
import com.jeiel85.caduceus.data.model.KanbanStatus
import com.jeiel85.caduceus.data.model.KanbanTask
import com.jeiel85.caduceus.data.model.KanbanWorkflow
import com.jeiel85.caduceus.data.model.McpServer
import com.jeiel85.caduceus.data.model.ModelOptions
import com.jeiel85.caduceus.data.model.ModelProvider
import com.jeiel85.caduceus.data.model.PairedUser
import com.jeiel85.caduceus.data.model.Pairing
import com.jeiel85.caduceus.data.model.PairingRequest
import com.jeiel85.caduceus.data.model.Platform
import com.jeiel85.caduceus.data.model.PlatformState
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.model.ServerStatus
import com.jeiel85.caduceus.data.model.SessionSummary
import com.jeiel85.caduceus.data.model.Skill
import com.jeiel85.caduceus.data.model.SshAuth
import com.jeiel85.caduceus.data.model.SshConfig
import com.jeiel85.caduceus.data.model.SystemStats
import com.jeiel85.caduceus.data.model.ToolCall
import com.jeiel85.caduceus.data.model.UpdateInfo
import com.jeiel85.caduceus.data.model.Usage
import com.jeiel85.caduceus.data.model.UsageDay
import com.jeiel85.caduceus.data.model.UsageModel
import com.jeiel85.caduceus.data.model.UsageTotals
import com.jeiel85.caduceus.ui.Overview
import com.jeiel85.caduceus.ui.SessionsState
import com.jeiel85.caduceus.ui.Tab
import com.jeiel85.caduceus.ui.TabLine
import com.jeiel85.caduceus.ui.admin.AdminFrame
import com.jeiel85.caduceus.ui.admin.LogsContent
import com.jeiel85.caduceus.ui.admin.ManageScreen
import com.jeiel85.caduceus.ui.admin.McpContent
import com.jeiel85.caduceus.ui.admin.MessagingContent
import com.jeiel85.caduceus.ui.admin.SkillsContent
import com.jeiel85.caduceus.ui.admin.SystemContent
import com.jeiel85.caduceus.ui.admin.UsageContent
import com.jeiel85.caduceus.ui.chat.BotRow
import com.jeiel85.caduceus.ui.chat.ChatScreen
import com.jeiel85.caduceus.ui.chat.ChatUiState
import com.jeiel85.caduceus.ui.chat.ModelControls
import com.jeiel85.caduceus.ui.chat.ModelPickerState
import com.jeiel85.caduceus.ui.chat.ModelSheet
import com.jeiel85.caduceus.ui.chat.ShareTargetDialog
import com.jeiel85.caduceus.ui.chat.SharedContent
import com.jeiel85.caduceus.ui.connect.ConnectScreen
import com.jeiel85.caduceus.ui.home.CronDetail
import com.jeiel85.caduceus.ui.home.CronScreen
import com.jeiel85.caduceus.ui.home.HomeScreen
import com.jeiel85.caduceus.ui.home.SessionsScreen
import com.jeiel85.caduceus.ui.home.Trouble
import com.jeiel85.caduceus.ui.kanban.BoardViewButton
import com.jeiel85.caduceus.ui.kanban.CreateTaskSheet
import com.jeiel85.caduceus.ui.kanban.KanbanScreen
import com.jeiel85.caduceus.ui.kanban.KanbanState
import com.jeiel85.caduceus.ui.kanban.TaskActions
import com.jeiel85.caduceus.ui.kanban.TaskDetailScreen
import com.jeiel85.caduceus.ui.kanban.TaskDetailState
import com.jeiel85.caduceus.ui.kanban.TaskGroup
import com.jeiel85.caduceus.ui.kit.TopLine
import com.jeiel85.caduceus.ui.lock.LockScreen
import com.jeiel85.caduceus.ui.notify.AlertEntry
import com.jeiel85.caduceus.ui.notify.NotificationCenterButton
import com.jeiel85.caduceus.ui.notify.NotificationCenterScreen
import com.jeiel85.caduceus.ui.settings.SettingsScreen
import com.jeiel85.caduceus.ui.staff.AgentState
import com.jeiel85.caduceus.ui.staff.Mood
import com.jeiel85.caduceus.ui.theme.ThemeMode
import com.jeiel85.caduceus.ui.theme.lume

/** Made-up conversations and servers for the screen pictures. Nothing here comes from a real server. */
internal class Scenes(private val ko: Boolean) {
  private fun t(k: String, e: String) = if (ko) k else e

  private val ask = ChatMessage("u-1", Role.USER, t("어제 밤 백업이 왜 실패했는지 봐줘", "Find out why last night's backup failed"))
  private val tools = listOf(
    ToolCall("t1", "read_file", "backup.log", true), ToolCall("t2", "terminal", "df -h /data", true), ToolCall("t3", "terminal", "du -sh /data/*", true),
  )
  private val found = t(
    "디스크가 가득 차서 멈췄습니다. `/data`에 남은 공간이 **1.2 GB**인데 백업은 6 GB쯤 필요합니다.\n\n가장 큰 것은 지난달 빌드 찌꺼기입니다.\n\n- `tmp-build` 18 GB\n- `old-logs` 4 GB\n\n`tmp-build`는 다시 만들 수 있는 파일이라 지워도 됩니다. 지우고 백업을 다시 돌릴까요?",
    "It stopped because the disk was full. `/data` has **1.2 GB** left and the backup needs about 6 GB.\n\nThe biggest items are last month's build leftovers.\n\n- `tmp-build` 18 GB\n- `old-logs` 4 GB\n\nEverything in `tmp-build` can be made again, so it is safe to delete. Shall I delete it and run the backup again?",
  )
  private val yes = ChatMessage("u-2", Role.USER, t("응, 그렇게 해줘", "Yes, please do"))

  private fun chat(vararg m: ChatMessage) = ChatUiState(title = t("백업 점검", "Backup check"), model = "sonnet", messages = m.toList(), connecting = false)
  private val answered = ChatMessage("a-1", Role.ASSISTANT, found, tools = tools)

  private val short = ApprovalRequest("srq-1", "s", "rm -rf /data/tmp-build", t("폴더를 통째로 지우는 명령이에요", "Deletes a whole folder"), listOf("once", "session", "always", "deny"))
  private val long = short.copy(
    requestId = "srq-2",
    command = "set -euo pipefail\nfor d in /data/tmp-build /data/old-logs /data/cache/thumbnails; do\n  echo \"removing ${'$'}d\"\n  find \"${'$'}d\" -type f -mtime +30 -print0 | xargs -0 -r rm -f\n  find \"${'$'}d\" -type d -empty -delete\ndone\ndocker system prune --all --force --volumes --filter \"until=720h\"\njournalctl --vacuum-time=14d\nrsync -a --delete --exclude='*.tmp' --exclude='node_modules' /data/ /mnt/backup/data/\nsystemctl restart backup.timer\ncurl -fsS -X POST https://example.org/hooks/backup-finished -H 'Content-Type: application/json' -d '{\"host\":\"demo\",\"status\":\"ok\",\"kept_days\":30}'\ndf -h /data /mnt/backup",
    description = t("파일을 지우고, 서비스를 다시 켜고, 밖으로 알림을 보내요", "Deletes files, restarts a service and calls an outside address"),
  )

  val chats: Map<String, ChatUiState> = mapOf(
    "chat" to chat(ask, answered, yes),
    "chat-writing" to chat(ask, ChatMessage("a-1", Role.ASSISTANT, found.substringBefore("\n\n- "), streaming = true, tools = tools)).copy(busy = true),
    "chat-tool" to chat(ask, ChatMessage("a-1", Role.ASSISTANT, "", streaming = true, tools = tools.take(2) + ToolCall("t9", "terminal", "", false))).copy(busy = true),
    "chat-thinking" to chat(ask).copy(busy = true, thinking = true),
    "chat-lost" to chat(ask, answered, yes).copy(reconnecting = true, reconnectAttempt = 3),
    "chat-empty" to chat(),
    "approval" to chat(ask, answered, yes).copy(busy = true, approval = short),
    "approval-long" to chat(ask, answered, yes).copy(busy = true, approval = long, approvalsBehind = listOf(short)),
    "approval-down" to chat(ask, answered, yes).copy(busy = true, approval = short, reconnecting = true),
    "approval-some" to chat(ask, answered, yes).copy(busy = true, approval = short.copy(choices = listOf("once", "deny"))),
    "clarify" to chat(ask, answered, yes).copy(
      busy = true,
      clarify = ClarifyRequest("srq-3", "s", listOf(ClarifyQuestion("q0", t("어느 쪽을 먼저 지울까요?", "Which should go first?"), listOf("tmp-build (Recommended)", "old-logs"), false), ClarifyQuestion("q1", t("끝나면 어디로 알릴까요?", "Where should I tell you when it is done?"), emptyList(), false))),
    ),
  )

  private val now = System.currentTimeMillis() / 1000.0
  private val bots = listOf(
    Profile("default", "claude-sonnet", "anthropic", true, true, 24, t("집 서버와 일정을 돌봐요", "Looks after the home server and the calendar"), botTitle = t("집사", "Butler")),
    Profile("writer", "claude-opus", "anthropic", false, true, 11, t("초안을 쓰고 다듬어요", "Writes and edits drafts"), botTitle = t("글벗", "Editor")),
    Profile("watch", "claude-haiku", "anthropic", false, true, 6, "", botTitle = t("파수꾼", "Watchman")),
  )
  private val jobs = listOf(
    CronJob("j1", t("아침 요약", "Morning summary"), t("매일 07:30", "daily 07:30"), true, false, "default", "ok", "2027-01-01T07:30:04", "2027-01-02T07:30:00", null, t("오늘 일정과 밤사이 서버 상태를 다섯 줄로 정리해줘", "Summarise today's calendar and last night's server state in five lines")),
    CronJob("j2", t("밤 백업 확인", "Backup check"), t("매일 03:10", "daily 03:10"), true, false, "default", "error", "2027-01-01T03:10:22", "2027-01-02T03:10:00", t("디스크에 남은 공간이 없습니다 (/data)", "No space left on device (/data)"), "…"),
    CronJob("j3", t("주간 글감 모으기", "Weekly reading list"), t("월요일 09:00", "Mondays 09:00"), true, true, "writer", "ok", "2026-12-28T09:00:10", null, null, "…"),
  )
  private val status = ServerStatus("0.23.6", true, "running", listOf(PlatformState("Telegram", "connected", false), PlatformState("Discord", "disconnected", false)))
  private val overview = Overview(status, bots, jobs)
  private val sessions = SessionsState(
    listOf(
      SessionSummary("s1", t("백업 점검", "Backup check"), t("디스크가 가득 차서 멈췄습니다", "It stopped because the disk was full"), now - 900, 8, "tui", pinned = true),
      SessionSummary("s2", t("블로그 초안 다듬기", "Blog draft"), t("두 번째 문단을 더 짧게 고쳤습니다", "The second paragraph is shorter now"), now - 5400, 21, "telegram", profile = "writer"),
      SessionSummary("s3", t("아침 요약", "Morning summary"), t("오늘 일정은 두 건입니다", "Two things on the calendar today"), now - 32000, 2, "cron"),
      SessionSummary("s4", "", t("라우터 펌웨어 올려야 할까?", "Should I update the router firmware?"), now - 200000, 5, "tui"),
    ),
    total = 4, nextOffset = 4,
  )
  private val rows = listOf(
    BotRow(bots[0], t("디스크가 가득 차서 멈췄습니다. tmp-build는 지워도 됩니다.", "It stopped because the disk was full. tmp-build is safe to delete."), now - 900, 2),
    BotRow(bots[1], t("두 번째 문단을 더 짧게 고쳤습니다", "The second paragraph is shorter now"), now - 5400, 0),
    BotRow(bots[2], t("밤사이 알림 없음", "Nothing to report overnight"), now - 32000, 0, cron = true),
  )
  private val sec = now.toLong()
  private val server = ServerConfig("s", t("집 서버", "Home server"), "https://home.example.ts.net:9443", "me")
  @Composable private fun Settings() = AdminFrame(t("설정", "Settings"), false, null, {}, null) {
    SettingsScreen(listOf(server, server.copy(id = "s2", name = t("사무실", "Office"), ssh = SshConfig("office.example.net", 22, "me", SshAuth.PASSWORD, "127.0.0.1", 9119, null))), "s", ThemeMode.SYSTEM, {}, "", {}, {}, {}, {}, {})
  }
  private val tasks = listOf(
    KanbanTask("k1", t("가족 사진 정리 규칙 정하기", "Decide how to sort the family photos"), assignee = "default", status = KanbanStatus.BLOCKED, blockKind = "needs_input", latestSummary = t("날짜별로 나눌까요, 사람별로 나눌까요?", "By date, or by person?"), createdAt = sec - 9000, commentCount = 2),
    KanbanTask("k2", t("오래된 로그 지우기", "Clear out old logs"), assignee = "watch", status = KanbanStatus.BLOCKED, consecutiveFailures = 3, lastFailureError = t("권한이 없어 /var/log 를 지우지 못했습니다", "Permission denied on /var/log"), createdAt = sec - 20000),
    KanbanTask("k3", t("공유기 비밀번호 바꾸기", "Change the router password"), status = KanbanStatus.SCHEDULED, createdAt = sec - 50000),
    KanbanTask("k4", t("여행 일정표 초안", "Draft of the trip plan"), assignee = "writer", status = KanbanStatus.RUNNING, startedAt = sec - 720, createdAt = sec - 900),
  )

  @Composable private fun Home(agent: AgentState, trouble: Trouble? = null, o: Overview = overview, running: Int = 0) = HomeScreen(
    agent, t("집 서버", "Home server"), if (trouble == null) "0.23.6" else null, o, {}, {}, {}, {}, trouble, running, if (trouble == null) 1 else 0, {}, if (trouble == null) 2 else 0, {},
  )
  @Composable private fun Tab(title: String, tab: Tab = Tab.CHATS, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) = Column(Modifier.fillMaxSize().background(lume.ground)) {
    TopLine(title) { actions(); NotificationCenterButton {} }; Box(Modifier.weight(1f)) { content() }; TabLine(rememberPagerState(tab.ordinal) { 5 }, tab, { if (it == Tab.TASKS) 2 else if (it == Tab.MANAGE) 1 else 0 }) {}
  }

  @Composable private fun TaskActionsOnTop(board: Boolean) { BoardViewButton(board) {}; IconButton({}) { Icon(Icons.Filled.Add, null, tint = lume.you) } }

  private val others: Map<String, @Composable () -> Unit> = mapOf(
    "home" to { Column(Modifier.background(lume.ground)) { Box(Modifier.weight(1f)) { Home(AgentState(Mood.REST)); Box(Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.statusBars).padding(6.dp)) { NotificationCenterButton {} } }; TabLine(rememberPagerState { 5 }, Tab.HOME, { if (it == Tab.TASKS) 2 else if (it == Tab.MANAGE) 1 else 0 }) {} } },
    "home-work" to { Box(Modifier.fillMaxSize().background(lume.ground)) { Home(AgentState(Mood.WORK), running = 1) } },
    "home-link" to { Box(Modifier.fillMaxSize().background(lume.ground)) { Home(AgentState(Mood.LINK, .6f), o = Overview()) } },
    "home-lost" to { Box(Modifier.fillMaxSize().background(lume.ground)) { Home(AgentState(Mood.LOST), Trouble(t("서버에 연결할 수 없어요. 주소와 네트워크를 확인해 주세요.", "Cannot reach the server. Check the address and the network."), false, {}, {}), Overview()) } },
    "bots" to { Tab(t("대화", "Chats")) { SessionsScreen(sessions, bots, rows, true, {}, {}, {}, {}, {}, { _, _ -> }, {}) } },
    "sessions" to { Tab(t("대화", "Chats")) { SessionsScreen(sessions, bots, rows, false, {}, {}, {}, {}, {}, { _, _ -> }, {}) } },
    "cron" to { Tab(t("자동화", "Automations"), Tab.CRON) { CronScreen(jobs, false, {}, { _, _ -> }, { emptyList() }, { _, _ -> }) } },
    "tasks" to { Tab(t("작업", "Tasks"), Tab.TASKS, { TaskActionsOnTop(false) }) { KanbanScreen(KanbanState(KanbanBoard(tasks, emptyList(), 0)), bots, TaskGroup.NEEDS_YOU, {}, {}, {}, rememberPagerState { 5 }, false) } },
    "board" to { Tab(t("작업", "Tasks"), Tab.TASKS, { TaskActionsOnTop(true) }) { KanbanScreen(KanbanState(KanbanBoard(tasks, emptyList(), 0)), bots, TaskGroup.NEEDS_YOU, {}, {}, {}, rememberPagerState { 5 }, true) } },
    "task" to {
      val d = KanbanDetail(
        tasks[0].copy(body = t("지난 10년 사진이 폴더 여러 개에 흩어져 있어. 나중에 찾기 쉽게 정리할 규칙을 정하고, 중복된 사진은 따로 모아줘.", "Ten years of photos are spread over several folders. Settle on a rule that makes them easy to find, and put duplicates aside.")),
        listOf(KanbanComment(1, "user", t("원본은 지우지 마", "Do not delete the originals"), sec - 8000)),
        listOf(KanbanEvent(1, "created", sec - 9000), KanbanEvent(2, "claimed", sec - 8900), KanbanEvent(3, "blocked", sec - 7000, reason = t("날짜별로 나눌까요, 사람별로 나눌까요?", "By date, or by person?"))),
        emptyList(), listOf(KanbanLink("k9", t("사진 백업하기", "Back up the photos"), "done")), emptyList(),
      )
      TaskDetailScreen(TaskDetailState("k1", detail = d), bots, KanbanWorkflow.DEFAULT, null, {}, {}, TaskActions({ _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {}, {}, {}))
    },
    "create-task" to { Box(Modifier.fillMaxSize().background(lume.ground)) { CreateTaskSheet(bots, null, {}) { _, _, _, _ -> } } },
    "model" to {
      val o = ModelOptions(listOf(ModelProvider("a", "Anthropic", listOf("claude-sonnet", "claude-opus", "claude-haiku")), ModelProvider("l", t("집 서버의 모델", "On the home server"), listOf("qwen-30b"))), "claude-sonnet", "a")
      Box(Modifier.fillMaxSize().background(lume.ground)) { ModelSheet(ModelPickerState(options = o, effort = "medium"), "claude-sonnet", ModelControls({}, { _, _ -> }, {}, {}, {})) {} }
    },
    "share" to { Box(Modifier.fillMaxSize().background(lume.ground)) { ShareTargetDialog(SharedContent(t("이 글을 두 문단으로 줄여 줘", "Cut this text to two paragraphs")), bots, {}) {} } },
    "cron-detail" to { Column(Modifier.fillMaxSize().background(lume.raised).padding(top = 40.dp)) { CronDetail(jobs[0], { listOf(CronRun("r1", now - 9000, "stop", 4, "cron"), CronRun("cron_output:1", now - 95000, "", 0, "cron_output", "[SILENT]")) }) {} } },
    "manage" to { Tab(t("관리", "Manage"), Tab.MANAGE) { ManageScreen(1) {} } },
    "usage" to {
      val days = (1..14).map { UsageDay("2026-12-%02d".format(18 + it - 1), 90_000L + (it * 7919L % 13) * 31_000L, .2 + (it * 7 % 5) * .31, 3 + it % 4) }
      AdminFrame(t("사용량", "Usage"), false, null, {}, {}) { UsageContent(Usage(UsageTotals(14, 1_840_000, 212_000, 3_300_000, 11.42, 58, 731), days, listOf(UsageModel("claude-sonnet", 4_100_000, 7.81, 41), UsageModel("claude-opus", 900_000, 3.4, 9), UsageModel("claude-haiku", 352_000, .21, 8))), 7, {}) }
    },
    "system" to { AdminFrame(t("서버 상태", "Server"), false, "offline", {}, {}) { SystemContent(SystemStats("0.23.6", "Linux", "aarch64", 4, 23.0, 9_800_000_000, 24_000_000_000, 181_000_000_000, 194_000_000_000, 1_234_567, 0.42) to UpdateInfo("0.23.6", true, "")) {} } },
    "messaging" to {
      AdminFrame(t("메신저", "Messaging"), false, null, {}, {}) {
        MessagingContent(
          listOf(Platform("telegram", "Telegram", true, true, "connected", null), Platform("discord", "Discord", true, true, "disconnected", "401 Unauthorized"), Platform("slack", "Slack", false, false, "", null)),
          Pairing(listOf(PairingRequest("telegram", "r1", "100200300", t("민지", "Minji"), 3)), listOf(PairedUser("telegram", "400500600", t("나", "Me")))), {}, {},
        )
      }
    },
    "skills" to { AdminFrame(t("스킬", "Skills"), false, null, {}, {}) { SkillsContent(listOf(Skill("calendar", t("일정을 읽고 더해요", "Reads and adds events"), "life", true, false, 41), Skill("web-search", t("웹을 찾아요", "Searches the web"), "core", true, true, 120), Skill("image-edit", t("그림을 고쳐요", "Edits pictures"), "media", false, false, 0)), bots, null, {}, { _, _ -> }) } },
    "mcp" to { AdminFrame("MCP", false, null, {}, {}) { McpContent(listOf(McpServer("files", true, "stdio", "npx server-filesystem /data"), McpServer("search", false, "http", "http://127.0.0.1:8123/mcp"))) { _, _ -> } } },
    "logs" to { AdminFrame(t("로그", "Logs"), false, null, {}, {}) { LogsContent(listOf("2027-01-01 07:30:01 INFO gateway: started", "2027-01-01 07:30:02 WARNING telegram: slow response (3.2 s)", "2027-01-01 07:30:04 ERROR backup: no space left on device"), "agent", null, {}, {}) } },
    "settings" to { Settings() },
    "connect" to { ConnectScreen(null, false, link = LinkState.Idle, onSubmit = {}, onBack = null) },
    "connect-step" to { ConnectScreen(server, true, link = LinkState.Connecting("auth"), onSubmit = {}, onBack = {}) },
    "center" to {
      val history = LocalContext.current.container.alertHistory
      LaunchedEffect(Unit) {
        history.record(AlertEntry("a1", AlertEntry.KIND_CRON, t("밤 백업 확인", "Backup check"), t("디스크에 남은 공간이 없습니다 (/data)", "No space left on device (/data)"), t("집 서버", "Home server"), System.currentTimeMillis() - 90_000, failed = true))
        history.record(AlertEntry("a2", AlertEntry.KIND_REPLY, t("집사가 답했어요", "Butler replied"), t("디스크가 가득 차서 멈췄습니다. tmp-build는 지워도 됩니다.", "It stopped because the disk was full."), t("집 서버 · 집사", "Home server · Butler"), System.currentTimeMillis() - 60_000, serverId = "s", profile = "default"))
      }
      NotificationCenterScreen({}, { true }, {})
    },
    "lock" to { LockScreen(LocalContext.current.container.appLock) },
  )

  val names get() = chats.keys + others.keys
  @Composable fun Show(name: String) { others[name]?.invoke() ?: Chat(name) }

  @Composable private fun Chat(name: String) = ChatScreen(chats.getValue(name), onBack = {}, onSend = { _, _, _, _ -> }, onStop = {}, onApproval = { _, _ -> }, titleOverride = t("집 서버", "Home server"), onNewConversation = {})
}

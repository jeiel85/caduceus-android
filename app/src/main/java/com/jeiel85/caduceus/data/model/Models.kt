package com.jeiel85.caduceus.data.model

import java.util.UUID

/** How the app reaches a Hermes dashboard. Secrets live in [com.jeiel85.caduceus.data.store.ServerStore], not here. */
data class ServerConfig(
  val id: String = UUID.randomUUID().toString(),
  val name: String,
  /** Dashboard origin as the phone sees it, e.g. `https://host.tailnet.ts.net:9443`. Ignored when [ssh] is set. */
  val baseUrl: String,
  val username: String,
  val ssh: SshConfig? = null,
  /** How the dashboard is signed in to. [AuthKind.TOKEN] = a deployment session token (`HERMES_DASHBOARD_SESSION_TOKEN`). */
  val auth: AuthKind = AuthKind.PASSWORD,
)

enum class AuthKind { PASSWORD, TOKEN }

enum class SshAuth { PASSWORD, PRIVATE_KEY }

data class SshConfig(
  val host: String,
  val port: Int = 22,
  val user: String,
  val auth: SshAuth = SshAuth.PASSWORD,
  /** Where the dashboard listens, as seen from the SSH server. */
  val remoteHost: String = "127.0.0.1",
  val remotePort: Int = 9119,
  /** SHA-256 fingerprint the user accepted on first connect (trust on first use). */
  val hostKeyFingerprint: String? = null,
)

data class Tokens(
  val accessToken: String,
  val refreshToken: String,
  val expiresAtEpochSec: Long,
  val provider: String,
)

data class ServerStatus(
  val version: String,
  val gatewayRunning: Boolean,
  val gatewayState: String,
  val platforms: List<PlatformState>,
)

data class PlatformState(val name: String, val state: String, val needsAttention: Boolean)

data class Profile(
  val name: String,
  val model: String,
  val provider: String,
  val isDefault: Boolean,
  val gatewayRunning: Boolean,
  val skillCount: Int,
  val description: String,
  /** `profile.yaml` `display_name` (presentation only, e.g. "브살렐"). */
  val displayName: String = "",
  /** `profile.yaml` `ui_meta.hermes-bots.title`, the name Hermes Desktop's bot roster shows (e.g. "브살렐 · 개발"). */
  val botTitle: String = "",
) {
  /** What the app calls this bot: its roster title, else its display name, else the profile id. */
  val label: String get() = botTitle.ifEmpty { displayName }.ifEmpty { name }
}

/** One stored message of a session as `/api/sessions/{id}/messages` returns it (text only). */
data class StoredMessage(val role: Role, val text: String, val atEpochSec: Double)

data class SessionSummary(
  val id: String,
  val title: String,
  val preview: String,
  val startedAtEpochSec: Double,
  val messageCount: Int,
  val source: String,
  /** Latest activity (the list is ordered by it); falls back to [startedAtEpochSec]. */
  val lastActiveEpochSec: Double = startedAtEpochSec,
  val pinned: Boolean = false,
  /** The profile that owns it (the server tags every row); rename, delete and open act there. */
  val profile: String? = null,
  /** Put away by the user: left out of the list unless archived sessions are asked for. */
  val archived: Boolean = false,
) {
  /** Ids are only unique within one profile's store: the "All" list mixes profiles. */
  val key: String get() = "${profile.orEmpty()}/$id"
}

/** One provider's models as the picker lists them (`/api/model/options`). */
data class ModelProvider(val slug: String, val name: String, val models: List<String>)

/** What a chat can switch to, and what the profile uses now. */
data class ModelOptions(val providers: List<ModelProvider>, val model: String, val provider: String)

/** One page of `/api/sessions`; [total] is null for search results, which are not paged. */
data class SessionPage(val items: List<SessionSummary>, val total: Int?)

data class CronJob(
  val id: String,
  val name: String,
  val scheduleDisplay: String,
  val enabled: Boolean,
  val paused: Boolean,
  val profile: String,
  val lastStatus: String?,
  val lastRunAt: String?,
  val nextRunAt: String?,
  val lastError: String?,
  val prompt: String,
  /** Hermes' comma-joined delivery targets (`telegram,ntfy:<topic>`); null when the server left it out. */
  val deliver: String? = null,
)

enum class Role { USER, ASSISTANT, SYSTEM }

data class ChatMessage(
  val key: String,
  val role: Role,
  val text: String,
  val streaming: Boolean = false,
  val tools: List<ToolCall> = emptyList(),
  /** Thumbnails (JPEG) of the photos sent with a user message; only this phone shows them, history has none. */
  val images: List<ByteArray> = emptyList(),
  /** The message this user message answers; [text] is then the user's own words only. */
  val reply: ReplyQuote? = null,
  /** A scheduled run's report (the continued cron session's answer): a reply to it is framed as reference only (D-019). */
  val cronReport: Boolean = false,
  /** Names of the files sent with a user message (D-025). */
  val files: List<String> = emptyList(),
  /** A user message sent while the bot was working that waits for the turn to end (D-024). */
  val queued: Boolean = false,
  /** [queued] on this phone only (an older Hermes took no message during a turn): it can still be taken back. */
  val held: Boolean = false,
  /** What a slash command printed: shown as it came, not as the bot's words. */
  val commandOutput: Boolean = false,
  /** Not a message: the link to the server dropped here and came back (docs/DECISIONS.md D-029). */
  val linkGap: LinkGap? = null,
)

/**
 * The open chat lost its server and got it back ([downMs] → [upMs], epoch ms), as Telegram is told
 * "Hermes is shutting down" when the server restarts. [interrupted]: a reply was being written when it dropped.
 */
data class LinkGap(val downMs: Long, val upMs: Long, val interrupted: Boolean)

/**
 * The message a user message answers (docs/DECISIONS.md D-019). [fromAgent] = the bot wrote it; [cron] = it is a
 * scheduled run's result, which Hermes frames as reference only.
 */
data class ReplyQuote(val text: String, val fromAgent: Boolean, val cron: Boolean = false)

data class ToolCall(val id: String, val name: String, val summary: String, val done: Boolean, val failed: Boolean = false)

/** A server→client `approval` request, answered with one of [choices]. */
data class ApprovalRequest(
  val requestId: String,
  val sessionId: String,
  val command: String,
  val description: String,
  val choices: List<String>,
)

/**
 * A server→client `clarify` request: 1–5 questions the agent asks in one call
 * (tools/clarify_tool.py). Answered with `{"answers": {qid: answer}, "outcome": "submitted"}`,
 * where a multi-select answer is a list; an empty result `{}` skips the whole batch.
 */
data class ClarifyRequest(val requestId: String, val sessionId: String, val questions: List<ClarifyQuestion>)

data class ClarifyQuestion(val qid: String, val question: String, val choices: List<String>, val multiSelect: Boolean) {
  /** The agent marks its suggested option by appending this to the first choice. */
  companion object { const val RECOMMENDED = "(Recommended)" }
}

data class UsageTotals(
  val days: Int,
  val inputTokens: Long,
  val outputTokens: Long,
  val cacheReadTokens: Long,
  val estimatedCost: Double,
  val sessions: Int,
  val apiCalls: Int,
)

data class UsageDay(val day: String, val tokens: Long, val cost: Double, val sessions: Int)
data class UsageModel(val model: String, val tokens: Long, val cost: Double, val sessions: Int)
data class Usage(val totals: UsageTotals, val daily: List<UsageDay>, val models: List<UsageModel>)

data class SystemStats(
  val hermesVersion: String,
  val os: String,
  val arch: String,
  val cpuCount: Int,
  val cpuPercent: Double,
  val memUsed: Long,
  val memTotal: Long,
  val diskUsed: Long,
  val diskTotal: Long,
  val uptimeSeconds: Long,
  val loadAvg: Double?,
)

data class UpdateInfo(val currentVersion: String, val updateAvailable: Boolean, val message: String)

data class Platform(
  val id: String,
  val name: String,
  val enabled: Boolean,
  val configured: Boolean,
  val state: String,
  val errorMessage: String?,
)

data class PairingRequest(val platform: String, val requestId: String, val userId: String, val userName: String, val ageMinutes: Int)
data class PairedUser(val platform: String, val userId: String, val userName: String)
data class Pairing(val pending: List<PairingRequest>, val approved: List<PairedUser>)

data class Skill(val name: String, val description: String, val category: String, val enabled: Boolean, val locked: Boolean, val usage: Int)

data class McpServer(val name: String, val enabled: Boolean, val transport: String, val detail: String)

/**
 * One row of a job's run history. An agent run is a session; a run that never woke the agent (a
 * script-only job, an unchanged monitor tick) is its output doc (`cron_output:` id, [preview] = the
 * doc's start, whitespace collapsed), which has no conversation to open. Newer Hermes records such a
 * tick as an empty session ended `cron_suppressed` instead ([suppressed]): no conversation either.
 */
data class CronRun(
  val sessionId: String, val startedAt: Double, val endReason: String, val messageCount: Int,
  val source: String = "", val preview: String = "",
) {
  /** A run whose gate never woke the agent (an unchanged monitor tick): Hermes delivered nothing. */
  val suppressed: Boolean get() = endReason == "cron_suppressed"
  val isSession: Boolean get() = sessionId.isNotEmpty() && source != "cron_output" && !sessionId.startsWith("cron_output:") && !suppressed
}

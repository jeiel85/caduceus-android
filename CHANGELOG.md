# Changelog

## v1.0.0 - 2027-01-01

Every screen is new. Saved servers, passwords, pinned chats, notification history and settings carry over when you update.

**The staff of light**
- The home screen and every conversation show one staff of light that acts out what the agent is doing: at rest, thinking, running a tool, writing, waiting for you, or cut off. It shows only what your server said. When the app does not know, the staff is dim and the text says so (D-034).
- While a reply is being written, light runs along the thread beside the words. At rest it stays in the background.

**Approvals**
- An approval takes the place of the message box, so it is on screen wherever you have scrolled. Folded, it stays as one line.
- The whole command is always shown. A long one scrolls inside the panel, and the panel says that there is more.
- The three permissions now look as different as they are: a point of light for once, a stretch with an end for this conversation, a line that leaves the panel for always. "Always" needs a second press, in a different place.
- The agent can be stopped from the panel, and what you picked for its question is kept when an approval steps in front.
- Fix: when two tools asked for approval at the same time, the second request replaced the first on screen, and the agent kept waiting for an answer you could no longer give. Requests now wait in line.
- Fix: an answer pressed while the connection was down was lost. The buttons are now off until the connection is back, and the panel says why.
- A panel that has just appeared takes no tap for the first 0.45 seconds, so a tap meant for something else answers nothing.

**Everything else**
- Home puts what waits for you first: tasks that need an answer, pairing requests, failed automations.
- New conversation and new task moved from a floating button to the title bar, so nothing covers the end of a list.
- Chats, tasks, automations, management pages, settings, the notification center, connection setup and the app lock are redrawn in the same light, in dark and light themes.
- New app icon, and the app's own typeface (Pretendard and JetBrains Mono, SIL Open Font License 1.1).
- Works down to 360 dp wide screens and up to 200% font size.

## v0.19.1 - 2026-12-07

- Fix: a bot's conversation keeps time order when the conversation you continue is older than what came after it. An alert or cron result sent after your last message there used to appear above that conversation, so days-old messages sat at the bottom, under this morning's alert. Now it appears below them, right above the message box, as in Telegram (D-033).
- Not checked on a device: see `docs/BACKLOG.md`.

## v0.19.0 - 2026-12-06

- The app tells you when battery optimization may hold back ntfy alerts. With "Every alert through ntfy" on, Settings shows a red note under ntfy and a button per app (this app and the ntfy app) that opens its system page to set Battery to "Unrestricted", and once a week a notification says so while it is still optimized (D-032). On Samsung phones "Optimized" is the default, and a cron result can then appear only when you open the app, while Telegram shows it at once.
- Not checked on a device: see `docs/BACKLOG.md`.

## v0.18.2 - 2026-12-06

- Fix: leaving a conversation while the bot is working no longer cuts its reply off. The app used to close the session as soon as you left, and Hermes stopped the running turn with it, so the answer (and every later message in that conversation) was never saved. Now the session is closed only once the reply is done (D-031).
- Not checked on a device: see `docs/BACKLOG.md`.

## v0.18.1 - 2026-12-05

- Fix: a bot's conversation shows the alerts its server sent around Hermes (for example the MVP bot's nightly reports) without setting anything. The "Server alert log" folder now defaults to `/opt/alerts` until you save another one; saving it empty still turns it off (D-030). Before, an unset folder meant the log was never read.
- Not checked on a device: see `docs/BACKLOG.md`.

## v0.18.0 - 2026-12-04

- A bot's conversation shows every alert its server sent around Hermes (issue bot reports, weekly release, repo watchers, mail sorting), read from the server's alert log at the time it was sent, among the cron results in Telegram's order. Before, only the alerts this phone had heard of appeared, so ones missed by the 15-minute check, older than the first check, or seen on another phone were missing (D-029).
- What you type goes to the bot's main conversation (the newest chat written in the app, however old), as in Telegram. Only a message typed right under a cron result continues that run. Before, it went into the newest session of the last 12 hours, which could be a cron run that said nothing, so the bot answered without context.
- An open conversation notes when the server connection dropped and came back (for example a server restart, which Telegram announces as "Hermes is shutting down"), and whether a reply was cut off.
- Fix: a message written into a cron run that had ended silently is shown (Hermes stores no prompt for such a run, and the app took the first message for it).
- Not checked on a device: see `docs/BACKLOG.md`.

## v0.17.2 - 2026-12-03

- Fix: older conversations in a bot's chat are shown whole. The app read only the newest 40 stored rows of each one, and Hermes counts tool steps as rows, so long Telegram chats lost their beginning (all six such chats on our server did).
- Fix: when you replied to a cron result in the app, the run's answer and your conversation after it stay visible once it becomes history (only the run's last answer used to remain).
- Hermes' hidden recovery rows are left out of older conversations, and steered or vetoed prompts show what you typed.
- Older blocks are placed by their latest activity, the order they are loaded in; the divider shows the time of the block's first message.
- Not checked on a device: see `docs/BACKLOG.md`.

## v0.17.1 - 2026-12-03

- Connection check: when the check is over, the server that was in use comes back; checks run one at a time, a closed check no longer touches the next one's result, and a server you pick meanwhile stays picked.
- Share to Caduceus: content waiting for its bot survives the app being closed by the system, and the bot picker says how many photos or files did not fit in one message.
- Pinned sessions are listed first (search results keep the server's order).
- App lock on Android 12 and earlier: the app's screen no longer shows in Recents while the lock is on. On those versions this also stops screenshots of the app while the lock is on.
- Not checked on a device or against a real server: see `docs/BACKLOG.md`.

## v0.17.0 - 2026-12-03

- Model and thinking effort per chat: a conversation's menu opens a sheet with the models the bot is signed in to and the effort levels. A pick applies to that chat only; an expensive model asks first, in Hermes' own words. A server without the model list says so (`/model <name>` still works).
- Pin and archive in the session list ("Show each conversation"): a session's menu pins it, archives it, or moves it back; "Archived chats" shows the archive.
- Share the conversation: a conversation's menu hands its text (older parts included, who wrote what) to the share sheet.
- Share to Caduceus: text, photos and files shared from another app go into the message box of the bot you pick. Nothing is sent until you press send.
- App lock (Settings → Security): the phone's fingerprint, face or screen lock is asked for when the app opens and after it was away for a minute. Notifications still arrive and can be answered from the notification. Uses the platform prompt, so no new library; the build now declares `USE_BIOMETRIC`, which Android grants without asking.
- Connection check (Settings → Servers): each saved server has a check button that connects anew and shows where it stops: reach, sign-in, dashboard API (with the round trip), chat connection.
- Not checked on a device or against a real server: see `docs/BACKLOG.md`.

## v0.16.2 - 2026-12-03

- Tapping a quote whose message is further up than what is loaded now reads older pages (five at most) until it shows, instead of only saying it is not on screen.
- A conversation opened again shows the files sent with a message as file chips, as when it was sent.
- Opening a linked task and pressing back returns to the card you came from.
- Settings shows when the background check last ran.
- Fix: searching under "All" shows what the other bots found when one bot's store cannot be searched; a failing cron list no longer holds back host alerts and task alerts in the same pass.
- Fix: an open conversation asks a failing server less often (up to every five minutes); a task run no longer counts as unread in Chats; pictures of bots deleted on the server are dropped; the same ntfy event no longer starts the same read twice.
- Fix: an ntfy approval alert survives starting the app; sharing a very long message no longer fails; pictures from one server are not shown for another; turning Task alerts off clears the task alerts already shown; removing a server also removes its alerts from the notification center.
- A refused profile picture says why (too big, or a kind of image Hermes cannot use). A task action's result is no longer shown after switching to another server.
- Release check: a tag is refused unless its versionCode is set once and above the last release's.

## v0.16.1 - 2026-12-03

- Tasks tab: the list/board switch moved to the top bar, so the group chips are no longer cut off by it. The chip row uses the whole width, lines up with the cards and keeps the selected chip in view.
- Tasks tab: an empty group, an empty board and a load error are shown in the middle of the page with an icon instead of at the top-left.

## v0.16.0 - 2026-12-02

- New: send while the bot is working. With something typed, the stop button becomes send. Hermes either steers the running answer or runs your message after it; a waiting message says so, and on an older Hermes (which refuses a message mid-answer) the app holds it, sends it when the answer ends, and lets you cancel it meanwhile.
- New: attach any file, not only photos. The attach button offers a photo or a file: up to 4 files of 20 MB each per message.
- New: pictures the bot sends are shown under its answer. Pictures stored on the Hermes server load at once; a picture on the web loads when you tap it. Other files the bot points at are shown by name (the dashboard serves pictures only).
- New: slash commands. Typing "/" offers /new, /stop, /retry, /undo, /model, /compress, /usage, /status and /help; any other command is sent to Hermes as typed.
- New: read aloud. A speaker button under an answer reads it with the phone's speech engine.
- Tasks tab: swipe sideways between its groups. One drag moves either the groups or the main tabs, never both, and a drag on the chip row no longer changes tab.
- Fix: a reply cut off by a reconnect is closed instead of growing forever; a socket opened after the screen left is closed.
- Fix: a message shown in a snackbar could come back after it was dismissed; a server added twice in a row no longer overwrites the first; Manage shows the new server's data after switching; a bare link no longer swallows the Korean text or punctuation after it; pausing or running a cron job of another profile reaches that profile.
- Fix: an ntfy setup interrupted midway is finished on the next pass and cleaned up when turned off; a task that could not be parked or assigned is not left behind half-created; Manage says when an action failed because the phone is offline; editing a server no longer leaves the screen before the new connection is up.

## v0.15.0 - 2026-12-02

- New: a bot's conversation now updates while it is open, as in Telegram. A cron result, a task run or a host alert that reaches the bot shows up at the end of the chat, with its label, without leaving and opening the conversation again. The app checks every 20 seconds while it is in front, and at once when an alert arrives. If you scrolled up to read, it does not pull you down.

## v0.14.1 - 2026-12-01

- Fix: after a bot ran a Kanban task, opening that bot's conversation showed "Session … is a Kanban worker transcript" and kept reconnecting. The conversation no longer continues a task's run (Hermes only lets the board resume it): it continues your own chat or starts a new one, and the run stays above as "Task · <title>".
- Fix: when Hermes refuses to resume a session (a task's run, or one too long to resume), the chat stops retrying. A task's run opened from the chat list is shown read-only, with a pointer to the Tasks tab and, in a bot's conversation, a New conversation button.

## v0.14.0 - 2026-12-01

- New: task alerts. When a bot asks a question on a Kanban task, a task stops, or a bot finishes one, the bot tells you, in the same message style as its other alerts: the task's title in bold, then the question, the reason it stopped, or the result. Tapping opens the task. Your own to-dos are not announced when you finish them.
- New: answer a bot's question straight from the alert. "Reply" sends your answer as a comment and resumes the task, like "Send and resume" in the app; the alert says when it was sent.
- The 15-minute check compares the board with the last one it saw (the first look only records it). With "Every alert through ntfy" on and the chat-alert hook on the server updated (hermes-setting `setup-chat-alerts.sh`), alerts come at once; only the task's id passes through ntfy, and the app reads the task itself. The same news rings once either way. Settings > Notifications > "Task alerts" turns them off.
- Fix: a hook event this version does not know is no longer shown as raw JSON.

## v0.13.0 - 2026-12-01

- New: alerts now come from the bot, as in Telegram. A cron result, a server alert, a finished answer or an approval shows the bot's name as the title and its profile picture (or its coloured initial) beside it; on Android 11 and later it sits in the "Conversations" section with the picture large and the app as a small badge. The server name moves to the header. Pictures are kept on the phone, so alerts that arrive while the app is closed show them too.
- New: each bot gets a conversation shortcut: long-press the app icon to open a bot's chat directly.
- Changed: a cron alert opens with the job's name in bold, then the result. "Run finished" only shows when the run returned nothing; failed runs keep their status line. The alert's time is when the run ended.
- Fix: approvals and questions that arrive through ntfy while the app is closed now pop up like the in-app ones (the "Approvals and questions" channel) instead of arriving silently in the shade.
- Removing a server also removes its bots' pictures, names and shortcuts from the phone.

## v0.12.0 - 2026-12-01

- New: a Tasks tab between Chats and Automations shows the server's Hermes Kanban board (the `kanban` dashboard plugin; nothing to install). The eight server columns are folded into four groups: Needs you (a bot's question, a card stopped after failures, your own to-dos), In progress, Queued and Done. A board view shows one column at a time with chips to jump between them. The tab badge and a Home card count what waits on you.
- New: a card's page shows its result, the request, earlier and sub-tasks, and its history as one timeline (created, started, the bot's question, comments, resumed, finished, failed). On a blocked card the message box answers the bot and "Send and resume" puts it back to work; elsewhere it adds a comment the running bot also reads. The ⋮ menu changes the bot, marks it done (one line is kept as the result, as the server asks), holds, archives or deletes it.
- New: New task needs a title and a bot. "Start now" runs it within a minute; "Hold" parks it until you start it; "Only me" keeps it as your own to-do that no bot takes. Held cards and to-dos sit in the server's Scheduled column, the one the dispatcher never picks up (a plain Todo card would start at the next tick).
- The board refreshes live through the plugin's event socket while the tab or a card is open. Alerts for finished or blocked tasks come in a later version.

## v0.11.0 - 2026-12-01

- New: drag a message to the left to reply, as in Telegram and WhatsApp. A reply arrow slides in from the right and fills in with a firm tick at the trigger point; let go there to reply, or come back before letting go to cancel. Works on your messages and the bot's (once an answer has finished), in older sessions too. The reply arrow and the tap menu stay; screen readers get the same "Reply" action.
- New: tap a quote, in a sent bubble or in the bar above the message box, to scroll to the quoted message; it flashes briefly. A quote whose message is not loaded (an older session not opened yet, or a Telegram message) says so.
- New: Share a message to another app, from the share icon under a bot message or the menu of your own message.

## v0.10.1 - 2026-12-01

- Fix: a cron run that Hermes skipped because nothing changed (for example an unchanged "GitHub CI 감시" monitor tick) no longer raises a "Run finished" alert with nothing in it. Newer Hermes records such a tick as an empty session ended `cron_suppressed` instead of a `no_change` output doc, and the app did not recognise it as quiet. In the job's run history the tick now shows as "Nothing delivered" and no longer opens an empty conversation. Runs that report something, and failed runs, are alerted as before.

## v0.10.0 - 2026-11-30

- New: bots show their profile pictures in the Chats list and on Home. The app asks the server for each profile's avatar (`profiles.get_asset`, the picture Hermes Desktop shows too); a bot without one keeps its coloured initial. Pictures are fetched again whenever the overview reloads, and are decoded at avatar size so a large picture cannot use up memory.
- New: change or remove a bot's profile picture from the ⋮ menu of its conversation. The photo's centre is cut square (at most 640 px) and stored on your server as the bot's avatar (`profiles.set_asset`), so it works without Telegram. With hermes-setting's `bot-avatar-sync` timer the bot's Telegram picture follows within a few minutes, and a picture changed with @BotFather comes back to the app.

## v0.9.0 - 2026-11-30

- New: reply to a message, as in Telegram. Tap the reply arrow under a bot message, or tap your own message and choose Reply; the quote shows above the message box (X cancels) and inside your bubble once sent. Hermes receives it the way it receives a Telegram reply (`[Replying to your previous message: "…"]` before your words, the whole message quoted), so "올려" under a draft now tells the agent which draft you mean. A reply to a cron result is marked as a past report, not a new instruction. Replies stored in the history, including ones made in Telegram, show as quotes too.

## v0.8.1 - 2026-11-30

- Change: a reply in a chat now flows in a few characters at a time instead of jumping a whole chunk from the server at once, and the list follows it smoothly as it grows. Scrolling up to read during a reply leaves you there; scrolling back to the bottom follows again.
- Fix: while a reply was coming in, the messages on screen briefly faded out and back in.

## v0.8.0 - 2026-11-30

- New: chat alerts while the app is closed. A shell hook that hermes-setting installs on the server (`scripts/setup-chat-alerts.sh`) sends a small event through ntfy when a chat turn started in the app finishes or Hermes waits for an approval or question; with "Every alert through ntfy" on, the app shows "Hermes replied" (with the answer read from your server) or an approval/question alert, and tapping opens that bot's conversation, where the approval card appears. Nothing is shown for Telegram, cron or command-line sessions or while the app is in front. Approvals still wait only as long as the server's `approvals.timeout` (5 minutes by default). The event (bot, chat id, kind) passes through the ntfy server as plain text; neither the answer nor the command to approve does.
- New: a long cron result that ntfy cut at 4096 characters is replaced, in the same notification and notification-center entry, by the full result read from your server.
- New: send photos (up to 4, from the photo picker) and voice messages. The attach button is left of the message box; with nothing typed the send button becomes a microphone: record, tap the check, and the server turns it into text in the box for you to fix and send. Needs speech-to-text set up in Hermes. The app now declares the microphone permission, asked only when you first record.
- Change: a notification that is filled in afterwards (the answer after "Hermes replied", the full cron result) does not ring a second time; a new answer or a new run of the same job still rings.

## v0.7.0 - 2026-11-30

- New: Settings > Notifications > "Every alert through ntfy" is one switch. Turned on, the app registers with ntfy and sets up Hermes on each saved server itself through the dashboard: every profile gets `NTFY_SERVER_URL` and a random `NTFY_TOPIC`, and every cron job also delivers to this phone, keeping its Telegram and other targets. New jobs are added at the next 15-minute check. Turned off, it removes only what it added. Profiles with their own ntfy setup are left alone, and a server that refuses a change says why on the same screen. No gateway restart is needed. The first connect with ntfy installed turns it on. The copy-and-paste snippet is gone.

## v0.6.1 - 2026-11-30

- Change: swiping between the main tabs now follows your finger, Telegram style. The next tab is already drawn beside the current one while you drag, a quick flick moves on, a slow release goes to whichever tab fills more of the screen, and the bottom bar's highlight slides along. Tapping a tab slides there too.

## v0.6.0 - 2026-11-30

- New: Chats lists your bots, Telegram style: one row per bot with its name, latest message, time and unread count, newest first. The profile chips (and swiping between them) are gone; "Show every conversation separately" keeps the old list.
- New: a bot's conversation shows its cron results (the answer only), Telegram chats, app chats and server alerts on one timeline, with "Show earlier" for older parts. A message continues the bot's latest session from the last 12 hours, so a reply under a cron result is read with that run's context. The + button starts a new conversation.
- New: bot names follow the server. Hermes' `profile.yaml` names (`ui_meta.hermes-bots.title`, `display_name`) appear in the list, the conversation, Home and notifications.
- New: alerts that server scripts send to Telegram around Hermes (mail sorting, repo watchers, server monitor) can reach the app. Set Settings > Notifications > "Server alert log" to the folder holding `alerts-YYYY-MM-DD.log` (for example `/opt/alerts`); the 15-minute check shows new ones under the bot that sent them. A copy pushed through ntfy arrives at once and is not shown twice.
- Change: tapping a cron or alert notification opens that bot's conversation.

## v0.5.3 - 2026-11-30

- Fix: the white Caduceus icon in the status bar and notifications was about half its intended size, because it reused the launcher's themed-icon layer with its wide margins. Notifications now use their own icon that fills the slot like other apps' icons.

## v0.5.2 - 2026-11-30

- Fix: in Automations > a job's recent runs, a run that never woke the agent (an unchanged watch tick, a script-only job) opened an empty chat that does not exist. It now opens nothing and says what happened: "Nothing delivered", or "Output only" with the script's output.

## v0.5.1 - 2026-11-30

- Fix: notifications (cron results, replies, approvals, update notices) and their channel names followed the phone's language even when Settings set another app language. They now use the app language, and a change applies to the next notification without restarting the app.

## v0.5.0 - 2026-11-30

- Cron alerts show the result, and quiet runs no longer alert. A watch job such as "GitHub CI 감시" (a Hermes `--monitor-script` job every 2 hours) mostly ends without waking the agent or with `[SILENT]`; Hermes delivers nothing for those, but the app still alerted "finished" with nothing to read. Those runs are now skipped (a failed run is always told), a run that only wrote its output doc (script-only jobs) shows that output, and the run is looked up in the job's own profile.
- A collapsed cron alert now puts the whole result on one line ("🔴 CI 실패 · repo | workflow | branch — cause · …") instead of only its first line; expanded, it shows the status and the result as written.
- One-hand navigation: swipe sideways anywhere on the main screen to move between tabs. On Chats, a swipe first walks the profile filters (All → each profile) and moves on to the next tab past either end.
- Chat rows no longer swipe to delete, since that swipe now changes the filter; long-press a conversation to rename or delete it. The notification center keeps swipe-to-delete.

## v0.4.2 - 2026-11-30

- Cron alerts now carry the run's result: the agent's final reply follows the status in the notification (its first line when collapsed) and in the notification center. If the result cannot be read, the alert still goes out with the status alone.

## v0.4.1 - 2026-11-29

- Fix: the chat list's "All" showed only the default profile's conversations. It now lists every profile's (each row shows its profile), and a search under "All" looks in every profile.
- Renaming or deleting a conversation now acts in the profile that owns it. Before, it reached only the default profile's conversations, even under another profile's filter.

## v0.4.0 - 2026-11-29

- Notification center: the bell at the top of the main screen lists finished replies, cron results and ntfy messages from the last 30 days, with a badge for new ones. They are kept even when Android notifications are off or swiped away. Swipe one left to delete it, or clear all; an alert that knows its conversation opens it. Kept only on this phone.
- Tapping an ntfy alert (or a cron alert without its run) now opens the notification center, where the full text is.
- Play build: asks Google Play for a new version (when the app comes to the front, at most every 6 hours, and every 12 hours in the background) and shows a banner, a Settings row and one notification per version that open the Play listing. Google Play still does the installing. Same as the Homebase and AI Usage apps.

## v0.3.1 - 2026-11-29

- Fix: release builds crashed as soon as they opened (GitHub build since v0.2.1, Play build v0.3.0). R8 removed the constructor WorkManager uses to open its database; it is kept now, and CI fails a release whose R8 output drops such a constructor (`tools/check_r8_keep.py`).
- GitHub build: v0.2.1 to v0.3.0 cannot start, so their in-app updater cannot fetch this fix. Download `caduceus-v0.3.1.apk` from this release and install it over the old one once; your servers and sign-ins stay. Updates after that arrive by themselves.

## v0.3.0 - 2026-11-29

- Cron job results as notifications. About every 15 minutes the app checks the cron jobs of your saved servers (not SSH-tunnel ones) and notifies runs that finished since the last check, with their status; tapping opens the run. Settings > Notifications turns it off.
- Instant results through ntfy: in Settings, register with the ntfy app (UnifiedPush) and copy the Hermes settings it shows (`NTFY_*` in the profile `.env`, `--deliver telegram,ntfy:<topic>` on the cron job). Hermes' built-in ntfy platform then pushes each result at once; a run seen by both paths is notified once.
- A reply that finishes while Caduceus is in the background is notified; tapping opens that chat.
- Android 13+ asks for notification permission once when the app opens (cron alerts are on by default). Settings shows when notifications are blocked and opens the system screen.
- Play build: WorkManager is now included for the cron check, without a foreground service.

## v0.2.2 - 2026-11-29

- QR scan: while the scanner downloads, the quick-connect card shows a progress bar and a Cancel button. Without Google Play services, or without the Play Store when the scanner still has to be downloaded, the app says so at once instead of waiting 3 minutes; an already downloaded scanner opens even with the Play Store disabled.
- QR scan messages now carry a short reason code (for example `timeout`, `api-17`, `no-play-store`, `mlkit-13`) to quote in bug reports.
- Closing the scanner without a code no longer claims the scanner is unavailable: current Play services report Back as an error (`mlkit-13`), which now reads "No QR code was read".
- Rotating the screen keeps a scan in progress and what you typed on the Connect screen (passwords, keys and proxy headers are not saved across rotation).

## v0.2.1 - 2026-11-29

- GitHub build: in-app automatic updates, like the other sideloaded EL Studio apps. Each release carries `update.json`; the app checks it when it comes to the front (at most every 6 hours) and every 12 hours in the background, downloads the APK, verifies its size, SHA-256, package and version and that this install is signed with the GitHub key, then installs it. On Android 12+ it installs while you are not using the app (Settings can turn the background check and automatic install off); otherwise a banner and a notification offer it. Android asks once to allow installs from Caduceus. The Play build is unchanged (Google Play updates it).
- Approval/question alerts left from a closed app are cleared on start without touching update notifications.
- v0.2.0 and earlier have no updater: install v0.2.1 from GitHub Releases once; later versions arrive by themselves.

## v0.2.0 - 2026-11-28

- Answer the agent's questions (`clarify`): one to five questions per card, single or multiple choice with the recommended option marked, your own answer, or skip.
- Approval and question notifications while Caduceus is in the background; approvals can be answered (allow once / deny) from the notification. Android 13+ asks for notification permission once, when you send your first message.
- Questions and approvals still waiting after a reconnect come back on screen.
- Sign in with a deployment session token (`HERMES_DASHBOARD_SESSION_TOKEN`) instead of a password.
- Proxy headers per server (e.g. Cloudflare Access service tokens), stored encrypted and sent only to that dashboard.
- Connection diagnostics: a proxy refusal is told apart from a wrong password; a non-Hermes server, Hermes older than v0.23, and a proxy that blocks WebSocket upgrades each get their own message.
- If the phone can no longer decrypt saved sign-in data (for example after the screen lock was removed), the app says so and asks you to sign in again.
- Chat reconnects back off from 1 s to 30 s and show the attempt count, with a Retry now button.
- Chat list loads older chats as you scroll, marks pinned chats and shows the latest activity time.
- Markdown tables in replies (scroll sideways when wide).
- Usage chart days are sorted by date.

## v0.1.2 - 2026-11-28

- One-line server setup: `curl -fsSL https://github.com/jeiel85/caduceus-android/releases/latest/download/caduceus-link.py | python3 -` finds the `tailscale serve` address and dashboard username and prints the connection QR in the terminal (built-in QR encoder, no `qrencode` needed). The script is attached to every release.
- Fix: "Scan QR" no longer gives up when Google Play services' first download of the scanner fails. Play services retries in the background, so the app keeps waiting (up to 3 minutes) and opens the scanner once it is ready; Back from the scanner no longer leaves a message behind.

## v0.1.1 - 2026-11-28

- New app icon (drawn with Codex image generation): geometric gold wings and diamond-tipped staff with teal and sky-blue serpents. Used for the launcher, themed (monochrome) icon, splash screen, in-app mark, store listing and website.

## v0.1.0 - 2026-11-28

First public build (MVP).

- Connect to a self-hosted Hermes Agent dashboard (v0.23+) with username/password using the native PKCE sign-in; tokens refresh automatically.
- Optional SSH tunnel (password or private key) with host-key pinning, for dashboards that only listen on the server.
- Home: gateway state, messaging platforms, automation summary, agent profiles.
- Chats: search, profile filter, resume existing sessions (Telegram, cron, terminal).
- Conversation: streaming replies with Markdown and code blocks, tool-call chips, stop, approval requests (once / session / always / deny), auto-reconnect.
- Automations: see failures, run now, pause and resume.
- Manage tab (parity review of the web dashboard): usage and cost by model with a daily chart, system stats with gateway restart, messaging platforms and pairing approvals (badge on Home and the tab), per-profile skills, MCP servers, logs.
- Quick connect: QR scan, phone-camera deep link (`caduceus://connect`), or pasted code; generators in `tools/caduceus-link.py` and on the website.
- Chats: rename, delete, swipe to delete. Automations: details sheet with prompt and recent runs.
- Interactions: haptics, press feedback, quick-start prompts, streaming caret, expandable tool calls, skeleton loading, animated charts and gauges.
- Multiple servers, dark/light theme, English and Korean with an in-app language switch.
- Clear, translated connection errors (wrong password, unreachable, SSH host key changed).
- Secrets encrypted with the Android Keystore and excluded from backups. No analytics.

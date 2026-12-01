package com.jeiel85.caduceus.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jeiel85.caduceus.container

/**
 * Broadcasts from the UnifiedPush distributor. Exported (the distributor is another app), so every
 * broadcast is checked against the token this install registered with; anything else is dropped.
 */
class PushReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val state = PushState(context)
    val token = intent.getStringExtra(UnifiedPush.EXTRA_TOKEN)
    val current = state.token
    if (token == null || token != current) {
      // A registration from before a reinstall or a reset: the distributor never drops it by itself.
      if (token != null && (intent.action == UnifiedPush.ACTION_NEW_ENDPOINT || intent.action == UnifiedPush.ACTION_MESSAGE)) {
        UnifiedPush.unregisterStale(context, token)
      }
      return
    }
    // The spec wants every NEW_ENDPOINT (also the distributor's periodic ping) and MESSAGE that carries
    // an id acknowledged; an unacknowledged endpoint may be dropped after 30 seconds.
    if (intent.action == UnifiedPush.ACTION_NEW_ENDPOINT || intent.action == UnifiedPush.ACTION_MESSAGE) {
      intent.getStringExtra(UnifiedPush.EXTRA_ID)?.let { id -> state.distributor?.let { UnifiedPush.ack(context, it, token, id) } }
    }
    when (intent.action) {
      UnifiedPush.ACTION_NEW_ENDPOINT -> intent.getStringExtra(UnifiedPush.EXTRA_ENDPOINT)?.takeIf { it.isNotBlank() }?.let { endpoint ->
        val changed = endpoint != state.endpoint
        state.setEndpoint(endpoint)
        // A first or a new topic: Hermes on each server has to deliver there (D-017). The distributor's
        // periodic repeat of the same endpoint changes nothing.
        if (changed && context.container.ntfySync.enabled == true) NtfySync.request(context)
      }
      UnifiedPush.ACTION_REGISTRATION_FAILED -> state.registrationFailed()
      UnifiedPush.ACTION_UNREGISTERED -> state.clear()
      UnifiedPush.ACTION_MESSAGE -> {
        val bytes = intent.getByteArrayExtra(UnifiedPush.EXTRA_BYTES_MESSAGE) ?: return
        val text = bytes.toString(Charsets.UTF_8)
        val c = context.container
        // A Hermes lifecycle event (a chat answer done, an approval waiting), not text to show (D-018).
        HookEvent.parse(text)?.let { c.hookAlerts.handle(it); return }
        // A hook event this version does not know (a newer server script): not text to show.
        if (HookEvent.isHookJson(text)) return
        val msg = PushMessage.parse(text)
        if (msg.body.isEmpty() && msg.title == null) return
        // Switched off: what is still on its way while the servers are being put back is not shown.
        if (c.ntfySync.enabled == false) return
        // A host alert copied to ntfy (D-015): under its bot, once even if the alert log shows it later.
        if (msg.profile != null) {
          if (!c.recentAlerts.claim(RecentAlerts.alertKey(msg.body))) return
          val server = c.store.activeServerId?.let(c.store::get)
          if (server != null) c.activityNotifier.botAlert(server.id, server.name, msg.profile, msg.body) else c.activityNotifier.pushed(msg)
          return
        }
        // Already told by the 15-minute check (or a repeated push): do not ring twice.
        if (msg.jobId != null && !c.recentAlerts.claim(msg.jobId)) return
        val entry = c.activityNotifier.pushed(msg)
        // ntfy cuts long results at 4096 characters and drops files: the app reads the whole result itself.
        if (msg.jobId != null) PushDetailWorker.fillCron(context, msg.jobId, entry, msg.title, msg.body)
      }
    }
  }
}

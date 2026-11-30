package com.jeiel85.caduceus.push

import org.json.JSONArray
import org.json.JSONObject

/**
 * The `hooks.outbound` entry the app adds to a profile's config so Hermes tells this phone, through
 * ntfy, when a chat answer is done or the agent waits for the user (docs/DECISIONS.md D-018).
 * Hermes POSTs the hook's JSON (agent/outbound_webhooks.py) to the phone's ntfy topic; [HookEvent]
 * reads it. Ours is the entry named [NAME]; every other entry is kept exactly as it was.
 */
object OutboundHooks {
  const val NAME = "caduceus"

  /**
   * `on_session_end` fires at the end of every turn, `on_human_input_request` when an approval or a
   * question is shown. `post_llm_call` is left out on purpose: its payload carries the whole
   * conversation history, which would pass through the ntfy server (and exceed its 4096-byte limit).
   */
  val EVENTS = listOf("on_session_end", "on_human_input_request")

  fun entry(url: String): JSONObject = JSONObject().put("name", NAME).put("url", url).put("events", JSONArray(EVENTS)).put("timeout", 10)

  /** [existing] with our entry set to [url] (replacing the old one in place), or taken out when [url] is null. */
  fun edit(existing: JSONArray?, url: String?): JSONArray {
    val out = JSONArray()
    var placed = false
    for (i in 0 until (existing?.length() ?: 0)) {
      val item = existing!!.opt(i)
      if (item is JSONObject && item.optString("name") == NAME) {
        if (url != null && !placed) { out.put(entry(url)); placed = true }
        continue
      }
      out.put(item)
    }
    if (url != null && !placed) out.put(entry(url))
    return out
  }

  fun has(existing: JSONArray?, url: String): Boolean =
    (0 until (existing?.length() ?: 0)).any { i -> existing!!.optJSONObject(i)?.let { it.optString("name") == NAME && it.optString("url") == url } == true }
}

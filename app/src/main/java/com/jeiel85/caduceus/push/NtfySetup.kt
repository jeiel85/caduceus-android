package com.jeiel85.caduceus.push

import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.net.ApiException
import com.jeiel85.caduceus.data.net.HermesApi
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/**
 * What the app changed on one Hermes server for "every alert through ntfy" (docs/DECISIONS.md D-017).
 * Kept on the phone so that turning it off removes exactly this and nothing the user set up.
 *
 * - [written]: per profile set up by the app, the `.env` keys it wrote there (a profile that already
 *   had its own `NTFY_TOPIC` on the default server only got `NTFY_SERVER_URL`).
 * - [skipped]: profiles left alone, jobs included, because they already have their own ntfy setup.
 * - [refused]: profiles whose `.env` write the server refused, with its reason (a managed or locked key).
 * - [unfinished]: profiles a pass broke off in (the server stopped answering); done again next time.
 * - [moving]: profiles whose app-written `NTFY_SERVER_URL` still names an earlier ntfy server
 *   because the server refused the update; kept until the update goes through.
 * - [topic]: the push topic added to the cron jobs; [oldTopics]: earlier ones still to take out.
 */
data class NtfyRecord(
  val server: String,
  val topic: String,
  val oldTopics: Set<String> = emptySet(),
  val written: Map<String, List<String>> = emptyMap(),
  val skipped: Set<String> = emptySet(),
  val refused: Map<String, String> = emptyMap(),
  val unfinished: Set<String> = emptySet(),
  val moving: Set<String> = emptySet(),
  /** Jobs that deliver to [topic] after the last pass. */
  val jobs: Int = 0,
  /** Jobs whose `deliver` the server would not change in the last pass. */
  val failedJobs: Int = 0,
  /** Profiles that carry the app's `hooks.outbound` entry (D-018), all pointing at [hookUrl]. */
  val hooks: Set<String> = emptySet(),
  /** The webhook address [hooks] carry; null while no pass has finished with the hooks on. */
  val hookUrl: String? = null,
  /** The "chat alerts" switch as the last pass saw it. */
  val hooksOn: Boolean = false,
  /** Profiles whose config write the server refused for the hooks, with its reason. */
  val hookRefused: Map<String, String> = emptyMap(),
) {
  /** Profiles whose cron jobs get the target: the env is in place (ours or the user's own). */
  val ready: Set<String> get() = written.keys - refused.keys - unfinished - moving

  fun encode(): String = JSONObject()
    .put("server", server).put("topic", topic).put("old", JSONArray(oldTopics.toList()))
    .put("written", JSONObject().apply { written.forEach { (p, keys) -> put(p, JSONArray(keys)) } })
    .put("skipped", JSONArray(skipped.toList()))
    .put("refused", JSONObject(refused))
    .put("unfinished", JSONArray(unfinished.toList()))
    .put("moving", JSONArray(moving.toList()))
    .put("jobs", jobs).put("failedJobs", failedJobs)
    .put("hooks", JSONArray(hooks.toList())).put("hookUrl", hookUrl ?: "").put("hooksOn", hooksOn)
    .put("hookRefused", JSONObject(hookRefused))
    .toString()

  companion object {
    fun decode(raw: String?): NtfyRecord? = raw?.let {
      runCatching {
        val o = JSONObject(it)
        val w = o.optJSONObject("written") ?: JSONObject()
        val r = o.optJSONObject("refused") ?: JSONObject()
        NtfyRecord(
          server = o.getString("server"), topic = o.getString("topic"), oldTopics = o.optJSONArray("old").strings().toSet(),
          written = w.keys().asSequence().associateWith { p -> w.optJSONArray(p).strings() },
          skipped = o.optJSONArray("skipped").strings().toSet(),
          refused = r.keys().asSequence().associateWith { p -> r.optString(p) },
          unfinished = o.optJSONArray("unfinished").strings().toSet(),
          moving = o.optJSONArray("moving").strings().toSet(),
          jobs = o.optInt("jobs"), failedJobs = o.optInt("failedJobs"),
          hooks = o.optJSONArray("hooks").strings().toSet(), hookUrl = o.optString("hookUrl").ifEmpty { null },
          hooksOn = o.optBoolean("hooksOn"),
          hookRefused = (o.optJSONObject("hookRefused") ?: JSONObject()).let { h -> h.keys().asSequence().associateWith { k -> h.optString(k) } },
        )
      }.getOrNull()
    }

    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }.filter { it.isNotEmpty() }
  }
}

/** Hermes' comma-joined `deliver` value (cron/scheduler_delivery.py `_resolve_delivery_targets`). */
object DeliverTargets {
  fun ntfy(topic: String) = "ntfy:$topic"

  private fun parts(deliver: String?) = deliver.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

  /**
   * [deliver] without the [remove] targets and with [add] at the end; existing targets keep their
   * order. A job with no targets is `local` (saved only), which stays in front so taking ours out
   * again gives back `local`.
   */
  fun edit(deliver: String?, remove: Set<String>, add: String?): String {
    val kept = parts(deliver).filter { it !in remove }.ifEmpty { listOf("local") }
    return (if (add == null || add in kept) kept else kept + add).joinToString(",")
  }

  fun has(deliver: String?, target: String) = target in parts(deliver)
}

/**
 * Applies or takes back ntfy delivery on one server through its dashboard (D-017). Blocking: call it
 * off the main thread. Hermes rebuilds a profile's secrets from its `.env` for every cron run
 * (cron/scheduler.py `_install_fire_secret_scope`), so no gateway restart is needed.
 */
class NtfySetup(private val api: HermesApi, private val random: () -> String = { inboxTopic() }) {
  /**
   * Makes every profile able to post to ntfy and every cron job in those profiles deliver to [target]
   * as well. [jobs] the caller just read, if any. A refused write is recorded in the result; a
   * network failure is thrown as [Partial] carrying what was already changed, so it is not lost.
   */
  fun apply(target: NtfyTarget, before: NtfyRecord?, jobs: List<CronJob>? = null, hooks: Boolean = false): NtfyRecord {
    val written = before?.written.orEmpty().mapValues { it.value.toMutableList() }.toMutableMap()
    val skipped = before?.skipped.orEmpty().toMutableSet()
    val refused = before?.refused.orEmpty().toMutableMap()
    val unfinished = before?.unfinished.orEmpty().toMutableSet()
    val moving = before?.moving.orEmpty().toMutableSet()
    val old = (before?.oldTopics.orEmpty() + listOfNotNull(before?.topic)).filter { it != target.topic }.toSet()
    val hookSet = before?.hooks.orEmpty().toMutableSet()
    val hookRefused = before?.hookRefused.orEmpty().toMutableMap()
    val hookUrl = "${target.server}/${target.topic}"
    fun record(oldLeft: Set<String>, count: Int, failed: Int, server: String = target.server, hooksDone: Boolean = true) = NtfyRecord(
      server = server, topic = target.topic, oldTopics = oldLeft,
      written = written, skipped = skipped, refused = refused, unfinished = unfinished, moving = moving, jobs = count, failedJobs = failed,
      hooks = hookSet, hookUrl = if (hooks && hooksDone) hookUrl else before?.hookUrl.takeIf { hookSet.isNotEmpty() },
      hooksOn = hooks && hooksDone, hookRefused = hookRefused,
    )
    try {
      val names = api.profiles().map { it.name }.filter { it.isNotEmpty() }
      for (p in names) {
        // A move this pass, or one the server refused before: the record's server is already the new one then.
        val serverMoved = NTFY_SERVER in written[p].orEmpty() && (p in moving || (before != null && before.server != target.server))
        if (p in skipped || (p in written && p !in refused && p !in unfinished && !serverMoved)) continue
        refused.remove(p)
        // Marked until its writes are through, so an outage halfway leaves it to be finished next time.
        unfinished += p
        try {
          if (serverMoved) {
            // The distributor moved to another ntfy server: the URL the app wrote follows it.
            moving += p
            api.putEnv(NTFY_SERVER, target.server, p)
            moving -= p
            unfinished -= p
            continue
          }
          val set = api.envKeysSet(p)
          val keys = written.getOrPut(p) { mutableListOf() }
          // The profile has its own ntfy server, or its own topic on a server other than ours: either
          // change would break what the user set up there, so the profile and its jobs are left out.
          if ((NTFY_SERVER in set && NTFY_SERVER !in keys) || (NTFY_TOPIC in set && NTFY_TOPIC !in keys && target.server != DEFAULT_SERVER)) {
            if (keys.isEmpty()) written.remove(p)
            skipped += p
            unfinished -= p
            continue
          }
          if (NTFY_SERVER !in set) { api.putEnv(NTFY_SERVER, target.server, p); keys += NTFY_SERVER }
          // Hermes' ntfy platform starts only with a topic of its own to read. Nothing should ever post
          // there, so it is random, written once and not kept on the phone.
          if (NTFY_TOPIC !in set) { api.putEnv(NTFY_TOPIC, random(), p); keys += NTFY_TOPIC }
          unfinished -= p
        } catch (e: ApiException) {
          if (!refusal(e)) throw e
          refused[p] = e.message.orEmpty()
          unfinished -= p
        }
      }
      val ours = DeliverTargets.ntfy(target.topic)
      val strip = old.map(DeliverTargets::ntfy).toSet()
      val ready = written.keys - refused.keys - unfinished - moving
      var count = 0
      var failed = 0
      // Old topics still on a job the app manages (its profile is not ready yet, or the server would
      // not change the job): kept in the record so a later pass or turning it off takes them out.
      val leftover = mutableSetOf<String>()
      fun carriesOld(job: CronJob) { if (job.profile in written) leftover += old.filter { DeliverTargets.has(job.deliver, DeliverTargets.ntfy(it)) } }
      for (job in jobs ?: api.cronJobs()) {
        // Jobs of a profile the app did not set up (or not finished setting up) keep their targets as they are.
        if (job.profile !in ready) { carriesOld(job); continue }
        val next = DeliverTargets.edit(job.deliver, strip, ours)
        if (next != normalized(job.deliver)) {
          try {
            api.setCronDeliver(job.id, next, job.profile)
          } catch (e: ApiException) {
            if (!refusal(e)) throw e
            failed++
            carriesOld(job)
            if (DeliverTargets.has(job.deliver, ours)) count++
            continue
          }
        }
        count++
      }
      hookPass(names, hooks, hookUrl, before?.hookUrl, hookSet, hookRefused)
      return record(leftover, count, failed)
    } catch (e: Exception) {
      // Unreachable, signed out, a proxy: keep what is already on the server, old topics included.
      // A server move not finished everywhere is redone next time (the writes repeat harmlessly).
      throw Partial(record(old, before?.jobs ?: 0, before?.failedJobs ?: 0, before?.server ?: target.server, hooksDone = false), e)
    }
  }

  /**
   * The chat alerts (D-018): every profile of the server carries the app's `hooks.outbound` entry
   * pointing at [url], or none does when [on] is false. [done] are the profiles already in place at
   * [doneUrl]; a profile the server refuses is listed in [refused] and left alone.
   */
  private fun hookPass(names: List<String>, on: Boolean, url: String, doneUrl: String?, done: MutableSet<String>, refused: MutableMap<String, String>) {
    if (on) {
      for (p in names) {
        if (p in done && doneUrl == url) continue
        refused.remove(p)
        try {
          api.setOutboundHooks(p, OutboundHooks.edit(api.outboundHooks(p), url))
          done += p
        } catch (e: ApiException) {
          if (!refusal(e)) throw e
          refused[p] = e.message.orEmpty()
        }
      }
      // A profile that is gone from the server has nothing left to change.
      done.retainAll(names.toSet())
      refused.keys.retainAll(names.toSet())
    } else {
      for (p in done.toList()) {
        try {
          if (p in names) api.setOutboundHooks(p, OutboundHooks.edit(api.outboundHooks(p), null))
          done -= p
        } catch (e: ApiException) {
          if (!refusal(e)) throw e
          refused[p] = e.message.orEmpty()
        }
      }
      if (done.isEmpty()) refused.clear()
    }
  }

  /**
   * Takes out what [record] says the app added: its topics from every job, then the `.env` keys it
   * wrote. Returns null when all of it is gone, else what is left for a later pass. The keys stay
   * while a job still delivers to ntfy, so that job does not start failing.
   */
  fun remove(record: NtfyRecord): NtfyRecord? {
    val topics = (record.oldTopics + record.topic).map(DeliverTargets::ntfy).toSet()
    var failed = 0
    for (job in api.cronJobs()) {
      if (job.profile !in record.written) continue
      val next = DeliverTargets.edit(job.deliver, topics, null)
      if (next == normalized(job.deliver)) continue
      try {
        api.setCronDeliver(job.id, next, job.profile)
      } catch (e: ApiException) {
        if (!refusal(e)) throw e
        failed++
      }
    }
    if (failed > 0) return record.copy(failedJobs = failed)
    val hooksLeft = record.hooks.toMutableSet()
    val hookRefused = mutableMapOf<String, String>()
    hookPass(api.profiles().map { it.name }, false, "", record.hookUrl, hooksLeft, hookRefused)
    val left = record.written.mapValues { it.value.toMutableList() }.toMutableMap()
    val refused = mutableMapOf<String, String>()
    val unfinished = record.unfinished.toMutableSet()
    fun progress() = record.copy(
      written = left.toMap(), refused = refused, unfinished = unfinished, failedJobs = 0,
      hooks = hooksLeft, hooksOn = false, hookRefused = hookRefused,
    )
    for ((p, keys) in record.written) {
      val rest = left.getValue(p)
      try {
        // The topic first: without it the profile's ntfy platform is off at once.
        for (k in keys.sortedBy { if (it == NTFY_TOPIC) 0 else 1 }) {
          api.deleteEnv(k, p)
          rest.remove(k)
        }
        left.remove(p)
        unfinished -= p
      } catch (e: Exception) {
        // A profile with some keys gone must be set up again if the switch goes back on before
        // the rest is removed, so it is marked unfinished and the keys already deleted are dropped.
        unfinished += p
        if (e !is ApiException || !refusal(e)) throw Partial(progress(), e)
        refused[p] = e.message.orEmpty()
      }
    }
    return if (left.isEmpty() && hooksLeft.isEmpty()) null else progress()
  }

  /** Thrown by [apply] or [remove] when the server stopped answering midway; [record] holds what was changed by then. */
  class Partial(val record: NtfyRecord, cause: Throwable) : Exception(cause.message, cause)

  /** The server said no (validation, a locked key, a missing profile), as opposed to an outage or a lost sign-in. */
  private fun refusal(e: ApiException) = e.code in 400..499 && e.code != 401 && e.code != 408 && e.code != 429

  /** How Hermes stores a blank `deliver` (cron/jobs.py create_job: no origin → `local`). */
  private fun normalized(deliver: String?) = DeliverTargets.edit(deliver, emptySet(), null)

  companion object {
    const val NTFY_SERVER = "NTFY_SERVER_URL"
    const val NTFY_TOPIC = "NTFY_TOPIC"
    /** The ntfy platform's default when `NTFY_SERVER_URL` is unset (plugins/platforms/ntfy/adapter.py). */
    const val DEFAULT_SERVER = "https://ntfy.sh"

    /** 128 random bits: the topic name is the only thing guarding what Hermes reads from it. */
    fun inboxTopic(): String {
      val b = ByteArray(16).also { SecureRandom().nextBytes(it) }
      return "hermes-in-" + b.joinToString("") { "%02x".format(it) }
    }
  }
}

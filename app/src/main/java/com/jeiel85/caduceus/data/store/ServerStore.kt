package com.jeiel85.caduceus.data.store

import android.content.SharedPreferences
import com.jeiel85.caduceus.data.model.AuthKind
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.model.SshAuth
import com.jeiel85.caduceus.data.model.SshConfig
import com.jeiel85.caduceus.data.model.Tokens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Kinds of per-server secret. Each is sealed with [SecretBox] under its own preference key. */
enum class Secret { DASHBOARD_PASSWORD, SSH_PASSWORD, SSH_PRIVATE_KEY, SSH_KEY_PASSPHRASE, TOKENS, SESSION_TOKEN, EXTRA_HEADERS }

/**
 * Saved servers (plain JSON — no secrets) plus their sealed secrets. One SharedPreferences
 * file; cloud backup and device transfer exclude it (res/xml/data_extraction_rules.xml).
 */
class ServerStore(private val prefs: SharedPreferences, private val box: SecretBox) {
  private val _servers = MutableStateFlow(load())
  val servers: StateFlow<List<ServerConfig>> = _servers.asStateFlow()

  var activeServerId: String?
    get() = prefs.getString(KEY_ACTIVE, null)?.takeIf { id -> _servers.value.any { it.id == id } }
      ?: _servers.value.firstOrNull()?.id
    set(value) { prefs.edit().putString(KEY_ACTIVE, value).apply() }

  fun get(id: String): ServerConfig? = _servers.value.firstOrNull { it.id == id }

  fun upsert(server: ServerConfig) {
    val next = _servers.value.filterNot { it.id == server.id } + server
    save(next)
  }

  fun remove(id: String) {
    save(_servers.value.filterNot { it.id == id })
    prefs.edit().apply { Secret.entries.forEach { remove(secretKey(id, it)) } }.apply()
  }

  fun secret(id: String, kind: Secret): String? =
    prefs.getString(secretKey(id, kind), null)?.let(box::open)

  fun putSecret(id: String, kind: Secret, value: String?) {
    prefs.edit().apply {
      if (value.isNullOrEmpty()) remove(secretKey(id, kind)) else putString(secretKey(id, kind), box.seal(value))
    }.apply()
  }

  /**
   * Secrets stored for [id] that can no longer be decrypted — the Keystore key is gone (screen
   * lock removed, credentials cleared, a restore onto another device). The caller tells the user
   * to sign in again instead of failing with a misleading "wrong password".
   */
  fun unreadableSecrets(id: String): List<Secret> =
    Secret.entries.filter { kind -> prefs.getString(secretKey(id, kind), null)?.let { box.open(it) == null } == true }

  /** Drops [kinds] for [id] (used after [unreadableSecrets] so fresh values can be saved). */
  fun clearSecrets(id: String, kinds: Collection<Secret>) {
    prefs.edit().apply { kinds.forEach { remove(secretKey(id, it)) } }.apply()
  }

  /** Extra request headers for a proxy in front of the dashboard (e.g. Cloudflare Access service tokens). */
  fun extraHeaders(id: String): Map<String, String> = secret(id, Secret.EXTRA_HEADERS)?.let { raw ->
    runCatching { JSONObject(raw).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }.getOrNull()
  } ?: emptyMap()

  fun putExtraHeaders(id: String, headers: Map<String, String>) =
    putSecret(id, Secret.EXTRA_HEADERS, headers.takeIf { it.isNotEmpty() }?.let { JSONObject(it).toString() })

  fun tokens(id: String): Tokens? = secret(id, Secret.TOKENS)?.let { raw ->
    runCatching {
      val o = JSONObject(raw)
      Tokens(o.getString("a"), o.getString("r"), o.getLong("e"), o.getString("p"))
    }.getOrNull()
  }

  fun putTokens(id: String, tokens: Tokens?) = putSecret(
    id, Secret.TOKENS,
    tokens?.let { JSONObject().put("a", it.accessToken).put("r", it.refreshToken).put("e", it.expiresAtEpochSec).put("p", it.provider).toString() },
  )

  private fun save(list: List<ServerConfig>) {
    prefs.edit().putString(KEY_SERVERS, encode(list).toString()).apply()
    _servers.value = list
  }

  private fun load(): List<ServerConfig> =
    prefs.getString(KEY_SERVERS, null)?.let { runCatching { decode(JSONArray(it)) }.getOrNull() } ?: emptyList()

  private fun secretKey(id: String, kind: Secret) = "secret.$id.${kind.name}"

  companion object {
    private const val KEY_SERVERS = "servers.v1"
    private const val KEY_ACTIVE = "active.v1"

    fun encode(list: List<ServerConfig>): JSONArray = JSONArray().apply {
      list.forEach { s ->
        put(JSONObject().apply {
          put("id", s.id); put("name", s.name); put("baseUrl", s.baseUrl); put("username", s.username)
          if (s.auth != AuthKind.PASSWORD) put("auth", s.auth.name)
          s.ssh?.let { ssh ->
            put("ssh", JSONObject().apply {
              put("host", ssh.host); put("port", ssh.port); put("user", ssh.user); put("auth", ssh.auth.name)
              put("remoteHost", ssh.remoteHost); put("remotePort", ssh.remotePort)
              ssh.hostKeyFingerprint?.let { put("hostKey", it) }
            })
          }
        })
      }
    }

    fun decode(arr: JSONArray): List<ServerConfig> = (0 until arr.length()).map { i ->
      val o = arr.getJSONObject(i)
      ServerConfig(
        id = o.getString("id"), name = o.getString("name"), baseUrl = o.optString("baseUrl"),
        username = o.optString("username"),
        auth = runCatching { AuthKind.valueOf(o.optString("auth")) }.getOrDefault(AuthKind.PASSWORD),
        ssh = o.optJSONObject("ssh")?.let { s ->
          SshConfig(
            host = s.getString("host"), port = s.optInt("port", 22), user = s.getString("user"),
            auth = runCatching { SshAuth.valueOf(s.optString("auth")) }.getOrDefault(SshAuth.PASSWORD),
            remoteHost = s.optString("remoteHost", "127.0.0.1"), remotePort = s.optInt("remotePort", 9119),
            hostKeyFingerprint = s.optString("hostKey").ifEmpty { null },
          )
        },
      )
    }
  }
}

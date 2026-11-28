package com.jeiel85.caduceus.update

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import com.jeiel85.caduceus.BuildConfig
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/**
 * GitHub (standalone APK) channel only: asks the GitHub API for the latest release and links to
 * it. The APK is downloaded and installed by the user through the browser — the app holds no
 * install permission (docs/DECISIONS.md D-004).
 */
@Composable
fun UpdateSection() {
  val http = LocalContext.current.container.http
  val uri = LocalUriHandler.current
  val scope = rememberCoroutineScope()
  var result by remember { mutableStateOf<String?>(null) }
  var latestUrl by remember { mutableStateOf<String?>(null) }
  val labels = Triple(stringResource(R.string.update_latest), stringResource(R.string.update_failed), stringResource(R.string.update_available, "%s"))
  TextButton(onClick = {
    scope.launch {
      val r = withContext(Dispatchers.IO) {
        runCatching {
          val req = Request.Builder().url("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .header("Accept", "application/vnd.github+json").build()
          http.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "HTTP ${resp.code}" }
            val o = JSONObject(resp.body!!.string())
            o.getString("tag_name").removePrefix("v") to o.getString("html_url")
          }
        }
      }
      r.onSuccess { (tag, url) ->
        if (isNewer(tag, BuildConfig.VERSION_NAME)) { result = labels.third.format(tag); latestUrl = url } else { result = labels.first; latestUrl = null }
      }.onFailure { result = labels.second; latestUrl = null }
    }
  }) { Text(stringResource(R.string.settings_update)) }
  result?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
  latestUrl?.let { url -> TextButton(onClick = { uri.openUri(url) }) { Text(stringResource(R.string.update_open)) } }
}

internal fun isNewer(candidate: String, current: String): Boolean {
  fun parts(v: String) = v.split('.', '-').map { it.toIntOrNull() ?: 0 }
  val a = parts(candidate); val b = parts(current)
  for (i in 0 until maxOf(a.size, b.size)) {
    val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
    if (x != y) return x > y
  }
  return false
}

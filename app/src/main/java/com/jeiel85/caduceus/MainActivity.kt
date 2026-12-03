package com.jeiel85.caduceus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jeiel85.caduceus.ui.AppRoot
import com.jeiel85.caduceus.ui.MainViewModel
import com.jeiel85.caduceus.ui.theme.CaduceusTheme

class MainActivity : ComponentActivity() {
  /** The intent of the share that waits for its bot, saved with the activity's state. */
  private var shareIntent: android.content.Intent? = null

  override fun onNewIntent(intent: android.content.Intent) {
    super.onNewIntent(intent)
    handleLink(intent)
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    // The intent itself: one that came to the running activity is not what a new process is started with.
    if (container.incomingShare.value != null) shareIntent?.let { outState.putParcelable(SHARE_WAITING, it) }
  }

  private fun handleLink(intent: android.content.Intent?) {
    // Something shared from another app: kept until the user picks the bot it goes to.
    com.jeiel85.caduceus.ui.chat.SharedContent.from(intent) { contentResolver.getType(it) }?.let {
      container.incomingShare.value = it
      shareIntent = intent
      return
    }
    // A tapped reply or cron notification; only servers saved on this device are opened.
    com.jeiel85.caduceus.ui.notify.OpenChat.from(intent)?.takeIf { container.store.get(it.serverId) != null }?.let {
      container.openChat.value = it
      return
    }
    if (intent?.getBooleanExtra(com.jeiel85.caduceus.ui.notify.OpenChat.EXTRA_OPEN_CENTER, false) == true) {
      container.openCenter.value = true
      return
    }
    val data = intent?.data ?: return
    com.jeiel85.caduceus.data.ConnectLink.parse(data.toString())?.let { container.incomingLink.value = it }
  }

  override fun onStart() {
    super.onStart()
    container.appLock.onStart()
    container.foreground.value = true
  }

  override fun onStop() {
    container.foreground.value = false
    // A rotation is not leaving the app.
    if (!isChangingConfigurations) container.appLock.onStop()
    super.onStop()
  }

  override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLocale.wrap(newBase))

  override fun onCreate(savedInstanceState: Bundle?) {
    installSplashScreen()
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    // After a recreation (rotation) or a relaunch from Recents the same intent comes back: it was handled.
    val fromHistory = (intent.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
    if (savedInstanceState == null && !fromHistory) handleLink(intent)
    // The process ended while a share waited for its bot: its intent was saved with the activity's
    // state and the task still holds the sharing app's read grant, so the content is read again.
    savedInstanceState?.let { androidx.core.os.BundleCompat.getParcelable(it, SHARE_WAITING, android.content.Intent::class.java) }?.let { waiting ->
      shareIntent = waiting
      if (container.incomingShare.value == null) {
        container.incomingShare.value = com.jeiel85.caduceus.ui.chat.SharedContent.from(waiting) { contentResolver.getType(it) }
      }
    }
    com.jeiel85.caduceus.update.UpdateHooks.onAppStart(this, intent)
    com.jeiel85.caduceus.watch.ActivityScheduler.sync(this)
    com.jeiel85.caduceus.ui.lock.AppLock.applyTo(this, container.appLock.enabled)
    setContent {
      val main: MainViewModel = viewModel()
      val theme by main.theme.collectAsStateWithLifecycle()
      val locked by container.appLock.locked.collectAsStateWithLifecycle()
      // The app leaves the composition while locked, so nothing of it (a dialog, a screen reader's view)
      // stays reachable; what its screens had saved comes back with it.
      val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
      CaduceusTheme(theme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          if (locked) com.jeiel85.caduceus.ui.lock.LockScreen(container.appLock)
          else saved.SaveableStateProvider("app") { AppRoot(main) }
        }
      }
    }
  }

  private companion object {
    const val SHARE_WAITING = "share_waiting"
  }
}

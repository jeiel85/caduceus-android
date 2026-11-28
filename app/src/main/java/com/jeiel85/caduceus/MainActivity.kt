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
  override fun onNewIntent(intent: android.content.Intent) {
    super.onNewIntent(intent)
    handleLink(intent)
  }

  private fun handleLink(intent: android.content.Intent?) {
    val data = intent?.data ?: return
    com.jeiel85.caduceus.data.ConnectLink.parse(data.toString())?.let { container.incomingLink.value = it }
  }

  override fun onStart() {
    super.onStart()
    container.foreground.value = true
  }

  override fun onStop() {
    container.foreground.value = false
    super.onStop()
  }

  override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLocale.wrap(newBase))

  override fun onCreate(savedInstanceState: Bundle?) {
    installSplashScreen()
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    handleLink(intent)
    com.jeiel85.caduceus.update.UpdateHooks.onAppStart(this)
    setContent {
      val main: MainViewModel = viewModel()
      val theme by main.theme.collectAsStateWithLifecycle()
      CaduceusTheme(theme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { AppRoot(main) }
      }
    }
  }
}

package com.jeiel85.caduceus

import android.app.Application
import android.content.Context
import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.store.KeystoreSecretBox
import com.jeiel85.caduceus.data.store.ServerStore
import okhttp3.OkHttpClient
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security
import java.util.concurrent.TimeUnit

/** Hand-wired dependencies; small enough that a DI framework would only add weight (docs/DECISIONS.md D-002). */
class AppContainer(context: Context) {
  val http: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .pingInterval(20, TimeUnit.SECONDS)
    .build()
  val store = ServerStore(context.getSharedPreferences("caduceus", Context.MODE_PRIVATE), KeystoreSecretBox())
  val connection = Connection(http, store)
  val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
  /** A connect link opened from outside (QR via the camera app, a tapped link); consumed by AppRoot. */
  val incomingLink = kotlinx.coroutines.flow.MutableStateFlow<com.jeiel85.caduceus.data.ConnectLink?>(null)
}

class CaduceusApp : Application() {
  lateinit var container: AppContainer
    private set

  override fun onCreate() {
    super.onCreate()
    // Android ships a trimmed "BC" provider without Ed25519/X25519; JSch needs the full one.
    Security.removeProvider("BC")
    Security.insertProviderAt(BouncyCastleProvider(), 1)
    container = AppContainer(this)
  }
}

val Context.container: AppContainer get() = (applicationContext as CaduceusApp).container

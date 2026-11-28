package com.jeiel85.caduceus.push

import android.app.BroadcastOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.util.UUID

/**
 * The UnifiedPush connector side (spec AND_3, https://unifiedpush.org/developers/spec/android/) with
 * plain broadcast intents instead of the connector library, as in Homebase. A distributor app (ntfy)
 * holds the one persistent connection; Caduceus only registers, receives [PushReceiver] broadcasts
 * and acknowledges them (docs/DECISIONS.md D-013).
 */
object UnifiedPush {
  // App → distributor
  private const val ACTION_REGISTER = "org.unifiedpush.android.distributor.REGISTER"
  private const val ACTION_UNREGISTER = "org.unifiedpush.android.distributor.UNREGISTER"
  private const val ACTION_MESSAGE_ACK = "org.unifiedpush.android.distributor.MESSAGE_ACK"

  // Distributor → app
  const val ACTION_NEW_ENDPOINT = "org.unifiedpush.android.connector.NEW_ENDPOINT"
  const val ACTION_MESSAGE = "org.unifiedpush.android.connector.MESSAGE"
  const val ACTION_REGISTRATION_FAILED = "org.unifiedpush.android.connector.REGISTRATION_FAILED"
  const val ACTION_UNREGISTERED = "org.unifiedpush.android.connector.UNREGISTERED"

  const val EXTRA_TOKEN = "token"
  const val EXTRA_ENDPOINT = "endpoint"
  const val EXTRA_BYTES_MESSAGE = "bytesMessage"
  const val EXTRA_ID = "id"
  private const val EXTRA_MESSAGE = "message"
  private const val EXTRA_PI = "pi"
  /** Legacy (AND_2) extra some distributors still read to know which app registered. */
  private const val EXTRA_APPLICATION = "application"
  /** The spec's identity carrier: an immutable PendingIntent whose creator package is ours. */
  private const val DUMMY_APP = "org.unifiedpush.dummy_app"

  const val NTFY_PACKAGE = "io.heckel.ntfy"

  /** Installed distributor packages (needs the `<queries>` entry for ACTION_REGISTER, API 30+). */
  fun distributors(context: Context): List<String> {
    val pm = context.packageManager
    val intent = Intent(ACTION_REGISTER)
    val receivers = if (Build.VERSION.SDK_INT >= 33) {
      pm.queryBroadcastReceivers(intent, PackageManager.ResolveInfoFlags.of(0))
    } else {
      @Suppress("DEPRECATION")
      pm.queryBroadcastReceivers(intent, 0)
    }
    return receivers.mapNotNull { it.activityInfo?.packageName }.distinct().filter { it != context.packageName }
      .sortedBy { if (it == NTFY_PACKAGE) 0 else 1 }
  }

  fun label(context: Context, pkg: String): String = runCatching {
    val pm = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= 33) pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
    else @Suppress("DEPRECATION") pm.getApplicationInfo(pkg, 0)
    pm.getApplicationLabel(info).toString()
  }.getOrDefault(pkg)

  /** Asks [distributor] for an endpoint with a fresh token; the answer arrives as NEW_ENDPOINT. */
  fun register(context: Context, distributor: String, description: String) {
    val state = PushState(context)
    // A registration this replaces is let go first, or the distributor keeps its subscription for good.
    val previousToken = state.token
    val previousDistributor = state.distributor
    val token = UUID.randomUUID().toString()
    state.startRegistration(token, distributor)
    if (previousToken != null && previousDistributor != null) sendUnregister(context, previousDistributor, previousToken)
    send(
      context,
      Intent(ACTION_REGISTER).setPackage(distributor)
        .putExtra(EXTRA_TOKEN, token).putExtra(EXTRA_MESSAGE, description)
        .putExtra(EXTRA_APPLICATION, context.packageName).putExtra(EXTRA_PI, identity(context)),
    )
  }

  /** Tells the distributor to drop our endpoint; the token is forgotten at once (spec MUST). */
  fun unregister(context: Context) {
    val state = PushState(context)
    val token = state.token
    val distributor = state.distributor
    state.clear()
    if (token != null && distributor != null) sendUnregister(context, distributor, token)
  }

  /** UNREGISTER for a token this install no longer holds, to every distributor (the broadcast does not say who sent it). */
  fun unregisterStale(context: Context, token: String) {
    distributors(context).forEach { sendUnregister(context, it, token) }
  }

  fun ack(context: Context, distributor: String, token: String, id: String) =
    send(context, Intent(ACTION_MESSAGE_ACK).setPackage(distributor).putExtra(EXTRA_TOKEN, token).putExtra(EXTRA_ID, id))

  private fun sendUnregister(context: Context, distributor: String, token: String) = send(
    context,
    Intent(ACTION_UNREGISTER).setPackage(distributor).putExtra(EXTRA_TOKEN, token)
      .putExtra(EXTRA_APPLICATION, context.packageName).putExtra(EXTRA_PI, identity(context)),
  )

  private fun identity(context: Context): PendingIntent =
    PendingIntent.getBroadcast(context, 0, Intent().setPackage(DUMMY_APP), PendingIntent.FLAG_IMMUTABLE)

  /** On API 34+ the spec identifies the sender by a broadcast that shares its identity. */
  private fun send(context: Context, intent: Intent) {
    if (Build.VERSION.SDK_INT >= 34) {
      context.sendBroadcast(intent, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle())
    } else {
      context.sendBroadcast(intent)
    }
  }
}

package com.jeiel85.caduceus.update

import android.content.Context
import androidx.compose.runtime.Composable

/** Play builds update through Google Play; this channel has no update code (docs/DECISIONS.md D-004, D-012). */
@Composable
fun UpdateSection() = Unit

@Composable
fun UpdateBanner() = Unit

object UpdateHooks {
  fun onAppStart(context: Context) = Unit
}

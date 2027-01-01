package com.jeiel85.caduceus.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.ui.BotLook

/** Each bot's picture by profile name, provided where bots are listed (DashboardViewModel.avatars). */
val LocalBotAvatars = compositionLocalOf<Map<String, ImageBitmap>> { emptyMap() }

/** A bot's round avatar: its picture when the server has one, else the first letter of its name on a colour of its own. */
@Composable
fun BotAvatar(p: Profile, size: Dp) {
  LocalBotAvatars.current[p.name]?.let { img ->
    Image(img, null, Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
    return
  }
  val own = Color(BotLook.color(p.name))
  Box(Modifier.size(size).clip(CircleShape).background(Brush.verticalGradient(listOf(lerp(own, Color.White, .16f), lerp(own, Color.Black, .12f)))).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
    // The letter belongs to the circle, so it grows with that and not with the font size. The name is beside it.
    val letter = with(LocalDensity.current) { (size * .42f).toSp() }
    Text(BotLook.initial(p.label), color = Color.White, style = MaterialTheme.typography.titleLarge.copy(fontSize = letter, lineHeight = letter * 1.2f))
  }
}

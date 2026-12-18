package com.jonhararagi.animeart.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.jonhararagi.animeart.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val KapiArtCocoa = Color(0xFF241A19)
private val KapiArtPanel = Color(0xFF2B211F)
private val KapiArtRaised = Color(0xFF392B29)
private val KapiArtBrown = Color(0xFF4C352F)
private val KapiArtCream = Color(0xFFFFF4EB)
private val KapiArtBlush = Color(0xFFF2A2A0)
private val KapiArtCoral = Color(0xFFE6817B)
private val KapiArtMuted = Color(0xFFD8C3B8)

private val KapiArtColors = darkColorScheme(
    primary = KapiArtBlush,
    onPrimary = KapiArtCocoa,
    primaryContainer = KapiArtBrown,
    onPrimaryContainer = KapiArtCream,
    secondary = KapiArtCoral,
    onSecondary = KapiArtCocoa,
    secondaryContainer = KapiArtRaised,
    onSecondaryContainer = KapiArtCream,
    tertiary = KapiArtMuted,
    onTertiary = KapiArtCocoa,
    background = KapiArtCocoa,
    onBackground = KapiArtCream,
    surface = KapiArtPanel,
    onSurface = KapiArtCream,
    surfaceVariant = KapiArtRaised,
    onSurfaceVariant = KapiArtMuted,
    outline = Color(0xFF765B53),
    outlineVariant = Color(0xFF4C3934),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005)
)

@Composable
fun KapiArtTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KapiArtColors,
        shapes = androidx.compose.material3.Shapes(
            extraSmall = RoundedCornerShape(9.dp),
            small = RoundedCornerShape(13.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(24.dp),
            extraLarge = RoundedCornerShape(30.dp)
        ),
        content = content
    )
}

@Composable
fun KapiArtMascot(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val mascot by produceState<ImageBitmap?>(initialValue = null) {
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("web/assets/kapiart-mascot.png").use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            }.getOrNull()
        }
        value = decoded
    }

    if (mascot != null) {
        Image(
            bitmap = mascot!!,
            contentDescription = "Mascota de KapiArt",
            modifier = modifier,
            contentScale = ContentScale.Fit
        )
    } else {
        Image(
            painter = painterResource(R.drawable.ic_animeart_launcher),
            contentDescription = "Mascota de KapiArt",
            modifier = modifier,
            contentScale = ContentScale.Fit
        )
    }
}

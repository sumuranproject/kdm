// SPDX-License-Identifier: GPL-3.0-or-later
package id.kdm.app

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Warna sesuai prototype: app, card, ink, dim, acc, on, tone, onTone. */
class Palette(
    val app: Color, val card: Color, val ink: Color, val dim: Color,
    val acc: Color, val on: Color, val tone: Color, val onTone: Color,
)

fun fixedPalette(hue: Int, dark: Boolean): Palette {
    val h = hue.toFloat()
    fun c(s: Float, l: Float) = Color.hsl(h, s, l)
    return if (dark) Palette(
        app = c(.14f, .08f), card = c(.14f, .15f), ink = c(.20f, .92f), dim = c(.14f, .76f),
        acc = c(.80f, .82f), on = c(.60f, .16f), tone = c(.38f, .28f), onTone = c(.80f, .93f)
    ) else Palette(
        app = c(.45f, .97f), card = c(.35f, .92f), ink = c(.15f, .11f), dim = c(.10f, .31f),
        acc = c(.55f, .29f), on = Color.White, tone = c(.75f, .87f), onTone = c(.65f, .17f)
    )
}

fun dynamicPalette(ctx: Context, dark: Boolean): Palette {
    val cs = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    return Palette(
        app = cs.background, card = cs.surfaceContainerHigh, ink = cs.onSurface, dim = cs.onSurfaceVariant,
        acc = cs.primary, on = cs.onPrimary, tone = cs.primaryContainer, onTone = cs.onPrimaryContainer
    )
}

val LocalPalette = staticCompositionLocalOf { fixedPalette(265, true) }

@Composable
fun XdmTheme(settings: Settings, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val p = if (settings.hue < 0 && Build.VERSION.SDK_INT >= 31) dynamicPalette(ctx, dark)
    else fixedPalette(if (settings.hue < 0) 265 else settings.hue, dark)
    val scheme = if (dark) darkColorScheme(
        primary = p.acc, onPrimary = p.on, primaryContainer = p.tone, onPrimaryContainer = p.onTone,
        secondaryContainer = p.tone, onSecondaryContainer = p.onTone,
        background = p.app, onBackground = p.ink, surface = p.app, onSurface = p.ink,
        surfaceVariant = p.card, onSurfaceVariant = p.dim, surfaceContainerHigh = p.card
    ) else lightColorScheme(
        primary = p.acc, onPrimary = p.on, primaryContainer = p.tone, onPrimaryContainer = p.onTone,
        secondaryContainer = p.tone, onSecondaryContainer = p.onTone,
        background = p.app, onBackground = p.ink, surface = p.app, onSurface = p.ink,
        surfaceVariant = p.card, onSurfaceVariant = p.dim, surfaceContainerHigh = p.card
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

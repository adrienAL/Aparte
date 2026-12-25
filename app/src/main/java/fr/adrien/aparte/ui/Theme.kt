package fr.adrien.aparte.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.adrien.aparte.R
import fr.adrien.aparte.logic.Settings
import fr.adrien.aparte.logic.ThemeMode

class Palette(
    val dark: Boolean, val page: Color, val zone: Color, val field: Color, val ink: Color, val sub: Color,
    val action: Color, val onAction: Color, val select: Color, val accent: Color, val danger: Color,
    val message: Color, val pinned: Color,
) {
    val pinnedZone = lerp(zone, pinned, if (dark) .16f else .34f)
    val pinnedInk = if (dark) lerp(pinned, Color.White, .3f) else lerp(pinned, Color.Black, .6f)
    /** Bulles de gauche et tâches faites : la couleur des messages, atténuée. */
    val leftBubble = lerp(lerp(zone, message, if (dark) .3f else .15f), field, if (dark) .3f else .6f)
    fun faded(c: Color) = lerp(zone, c, if (dark) .5f else .55f)
}

val LocalPalette = staticCompositionLocalOf<Palette> { error("thème absent") }

private val INK = Color(0xFF0E2530)
/** Encre ou blanc, selon ce qui se lit le mieux. */
fun onColor(c: Color): Color {
    val l = c.luminance() + .05f
    return if (1.05f / l >= l / (INK.luminance() + .05f)) Color.White else INK
}

class Tint(val name: String, val light: Color, val dark: Color)
val MESSAGE_TINTS = listOf(
    Tint("Ardoise", Color(0xFF1F4557), Color(0xFF37708A)), Tint("Forêt", Color(0xFF1E5B47), Color(0xFF35806A)),
    Tint("Prune", Color(0xFF5B2D5E), Color(0xFF8A5590)), Tint("Brique", Color(0xFF8A3B22), Color(0xFFA9573C)),
    Tint("Océan", Color(0xFF1C5DB8), Color(0xFF3E7BD0)), Tint("Encre", Color(0xFF2B2F38), Color(0xFF555C6B)),
)
val PINNED_TINTS = listOf(
    Tint("Lilas", Color(0xFFCDB4F0), Color(0xFFB79AE3)), Tint("Miel", Color(0xFFF6CF7A), Color(0xFFE0B657)),
    Tint("Menthe", Color(0xFF9FDBC0), Color(0xFF7FC4A5)), Tint("Corail", Color(0xFFF5B09A), Color(0xFFE39780)),
    Tint("Ciel", Color(0xFFA6D0F2), Color(0xFF86B7DE)), Tint("Rose", Color(0xFFF3B5D0), Color(0xFFDD98B7)),
)
/** Pastilles des conversations : fond, texte. */
val AVATARS = listOf(
    Color(0xFFF2A68D) to Color(0xFF4F1B0A), Color(0xFFF6C66B) to Color(0xFF4A3000), Color(0xFF8FCFB4) to Color(0xFF0B3B28),
    Color(0xFF9CC3EE) to Color(0xFF0C2F57), Color(0xFFC9B1EE) to Color(0xFF331A5C), Color(0xFFF0A9C7) to Color(0xFF551433),
    Color(0xFFC5D37A) to Color(0xFF323A05), Color(0xFFA9BECA) to Color(0xFF14303D),
)

@OptIn(ExperimentalTextApi::class)
private fun font(res: Int, w: Int) = Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val Onest = FontFamily(font(R.font.onest, 400), font(R.font.onest, 500), font(R.font.onest, 600))
val Bricolage = FontFamily(font(R.font.bricolage, 700))

fun title(size: Int) = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size * 1.2f).sp)

/** Taille du texte : celle du téléphone, multipliée par les réglages de l'appli et des messages. */
class TextScale(val phone: Float, val app: Float, val message: Float)
val LocalTextScale = staticCompositionLocalOf { TextScale(1f, 1f, 1f) }

/** [max] borne la taille finale là où la place est comptée. */
@Composable
fun Scaled(factor: Float, max: Float = 10f, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, (LocalTextScale.current.phone * factor).coerceAtMost(max)), content = content)
}

/** À remettre dans chaque fenêtre (feuille, dialogue) : Android y rétablit la densité du téléphone. */
@Composable fun AppText(max: Float = 10f, content: @Composable () -> Unit) = Scaled(LocalTextScale.current.app, max, content)
@Composable fun MessageText(content: @Composable () -> Unit) = Scaled(LocalTextScale.current.message, content = content)

@Composable
fun isDark(s: Settings) = when (s.theme) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }

@Composable
fun AparteTheme(s: Settings, content: @Composable () -> Unit) {
    val dark = isDark(s)
    val m = MESSAGE_TINTS.getOrElse(s.messageColor) { MESSAGE_TINTS[0] }
    val p = PINNED_TINTS.getOrElse(s.pinnedColor) { PINNED_TINTS[0] }
    val c = if (dark) Palette(
        true, Color(0xFF0C171D), Color(0xFF16262F), Color(0xFF223742), Color(0xFFE6F0F5), Color(0xFFA3B9C4),
        Color(0xFF9CCDE4), Color(0xFF0B2733), Color(0xFF5A4616), Color(0xFFE8743B), Color(0xFFFFB4A2), m.dark, p.dark,
    ) else Palette(
        false, Color(0xFFC9DAE6), Color(0xFFF5F9FC), Color(0xFFDCE8F0), Color(0xFF14303D), Color(0xFF4A6573),
        Color(0xFF1F4557), Color.White, Color(0xFFF9D9A0), Color(0xFFE8743B), Color(0xFFA8321A), m.light, p.light,
    )
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.action, onPrimary = c.onAction, background = c.page, onBackground = c.ink, surface = c.zone, onSurface = c.ink,
        surfaceVariant = c.field, onSurfaceVariant = c.sub, surfaceContainer = c.zone, surfaceContainerHigh = c.zone, surfaceContainerLow = c.zone,
        surfaceContainerHighest = c.field, outline = c.sub, error = c.danger, secondaryContainer = c.field, onSecondaryContainer = c.ink,
    )
    val body = TextStyle(fontFamily = Onest, fontSize = 15.sp, lineHeight = 21.sp)
    val t = Typography(
        headlineSmall = title(22), titleLarge = title(22), titleMedium = title(18),
        bodyLarge = body, bodyMedium = body, bodySmall = body.copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = body.copy(fontWeight = FontWeight.SemiBold), labelMedium = body.copy(fontSize = 13.sp), labelSmall = body.copy(fontSize = 12.sp),
    )
    val sizes = TextScale(LocalConfiguration.current.fontScale, s.appScale, s.messageScale)
    CompositionLocalProvider(LocalPalette provides c, LocalTextScale provides sizes) {
        MaterialTheme(scheme, typography = t) { AppText { CompositionLocalProvider(LocalContentColor provides c.ink, content = content) } }
    }
}

/** Icônes au trait, dessinées pour l'appli (24 × 24). */
object Ic {
    private fun i(d: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(d), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
    private const val RING = "M21 12a9 9 0 1 1 -18 0a9 9 0 1 1 18 0"
    val Dots = i("M5.6 12a.6 .6 0 1 1 -1.2 0a.6 .6 0 1 1 1.2 0M12.6 12a.6 .6 0 1 1 -1.2 0a.6 .6 0 1 1 1.2 0M19.6 12a.6 .6 0 1 1 -1.2 0a.6 .6 0 1 1 1.2 0")
    val Back = i("M19 12H5M11 6l-6 6 6 6")
    val Pin = i("M9 4h6l-1 6 3 3v2H7v-2l3-3-1-6zM12 15v5")
    val Unpin = i("M9 4h6l-1 6 3 3v2H7v-2l3-3-1-6zM12 15v5M4 4l16 16")
    val Plus = i("M12 5v14M5 12h14")
    val Camera = i("M4 8h3l2-3h6l2 3h3v11H4zM15.5 13a3.5 3.5 0 1 1 -7 0a3.5 3.5 0 1 1 7 0")
    val Send = i("M5 12h14M13 6l6 6-6 6")
    val Todo = i(RING)
    val Done = i("$RING M8 12.5l3 3 5-6")
    val Text = i("M5 6h14M5 12h14M5 18h8")
    val Clock = i("$RING M12 7v5l3 2")
    val Bell = i("M6 17V11a6 6 0 0 1 12 0v6l2 1H4zM10 21h4")
    val Reply = i("M9 7l-5 5 5 5M4 12h10a6 6 0 0 1 6 6")
    val Copy = i("M9 11a2 2 0 0 1 2-2h7a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2zM5 15V6a2 2 0 0 1 2-2h8")
    val Trash = i("M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13")
    val Swap = i("M4 8h15M15 4l4 4-4 4M20 16H5M9 12l-4 4 4 4")
    val Close = i("M6 6l12 12M18 6L6 18")
    val ListI = i("M4 7h16M4 12h16M4 17h10")
    val Chat = i("M4 5h16v11H10l-5 4v-4H4z")
    val Play = i("M8 5l11 7-11 7z")
    val Pause = i("M9 5v14M15 5v14")
    val Grip = i("M5 9h14M5 15h14")
    val Box = i("M4 8h16v12H4zM3 4h18v4H3zM10 12h4")
    val Right = i("M9 6l6 6-6 6")
    val Down = i("M6 9l6 6 6-6")
    val Mic = i("M9 6a3 3 0 0 1 6 0v5a3 3 0 0 1-6 0zM5 11a7 7 0 0 0 14 0M12 18v3")
    val Edit = i("M4 20l1-5L16 4l4 4L9 19zM13 7l4 4")
    val Search = i("M17 11a6 6 0 1 1 -12 0a6 6 0 1 1 12 0M15.5 15.5L20 20")
    val Image = i("M4 5h16v14H4zM4 16l5-5 4 4 3-3 4 4M15 9h.01")
    val File = i("M6 3h8l5 5v13H6zM14 3v5h5")
    val Mail = i("M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM4 7l8 6 8-6")
    val Key = i("M12 15a4 4 0 1 1 -8 0a4 4 0 1 1 8 0M11 12l8-8M16 7l3 3")
    val Lock = i("M6 11h12v9H6zM8 11V8a4 4 0 0 1 8 0v3")
    val Gear = i("M4 7h9M17 7h3M4 17h3M11 17h9M17 7a2 2 0 1 1 -4 0a2 2 0 1 1 4 0M11 17a2 2 0 1 1 -4 0a2 2 0 1 1 4 0")
    val Resize = i("M12 3v18M8 7l4-4 4 4M8 17l4 4 4-4")
}

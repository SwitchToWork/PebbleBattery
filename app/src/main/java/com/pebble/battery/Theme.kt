package com.pebble.battery

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** Pebble light is the original Pebble look (blue to violet, lavender backdrop); the other four are PackageMe's Light, Dark, Pitch black and sage Material. */
/** DynamicYou takes its colours from the phone (wallpaper-based Material You, Android 12+) and follows the phone's light/dark setting. */
enum class AppTheme(val label: String) { Pebble("Pebble light"), Light("Light"), Dark("Dark"), Pitch("Pitch black"), Material("Material"), DynamicYou("DynamicYou") }

/** Accent colours from PackageMe. `Custom` uses Settings.customAccent. */
enum class Accent(val label: String, val main: Long, val deep: Long) {
    Blue("Blue", 0xFF1B6EF3, 0xFF1557C0), Purple("Purple", 0xFF8B5CF6, 0xFF7C3AED), Green("Green", 0xFF12B76A, 0xFF0E9F5A),
    Pink("Pink", 0xFFEC4899, 0xFFDB2777), Amber("Amber", 0xFFF59E0B, 0xFFD97706), Sage("Sage", 0xFF4C6B2F, 0xFF3F5A22),
    Pebble("Pebble", 0xFF9B6BFF, 0xFF3B6BFF), Custom("Custom", 0xFF1B6EF3, 0xFF1557C0),
}

/** One resolved palette. Every colour animates when the theme changes. */
@Immutable
class Pal(
    val dark: Boolean, val bg: Color, val card: Color, val ink: Color, val muted: Color, val hair: Color, val chip: Color, val seg: Color,
    val accent: Color, val accentD: Color, val soft: Color, val onAccent: Color, val avBg: Color, val avFg: Color,
    val ok: Color, val danger: Color, val warn: Color,
    val bgTop: Color = bg, val bgMid: Color = bg, val bgBot: Color = bg,
)

private fun shade(c: Color, f: Float): Color = lerp(c, if (f < 0) Color.Black else Color.White, kotlin.math.abs(f))

/** Material You scheme from the device, or null before Android 12 (DynamicYou then falls back to a blue Material look). */
@Composable
fun deviceScheme(): ColorScheme? {
    if (android.os.Build.VERSION.SDK_INT < 31) return null
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return if (androidx.compose.foundation.isSystemInDarkTheme()) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
}

/** Maps a Material You scheme onto Pebble's palette, so the wallpaper colours reach every card, pill, chip and switch. */
fun palFromScheme(cs: ColorScheme, dark: Boolean) = Pal(
    dark, cs.surfaceContainer, if (dark) cs.surfaceContainerHigh else cs.surfaceContainerLowest, cs.onSurface, cs.onSurfaceVariant, cs.outlineVariant,
    if (dark) cs.surfaceContainerHighest else cs.surfaceContainerHigh, cs.surfaceContainerHighest, cs.primary, cs.primary, cs.primaryContainer, cs.onPrimary,
    cs.primaryContainer, cs.onPrimaryContainer, Color(0xFF4C7A2B), cs.error, Color(0xFFC08A1E),
)

fun buildPal(theme: AppTheme, accent: Accent, custom: Long, device: ColorScheme? = null, sysDark: Boolean = false): Pal {
    if (theme == AppTheme.DynamicYou) return if (device != null) palFromScheme(device, sysDark) else buildPal(if (sysDark) AppTheme.Dark else AppTheme.Light, Accent.Blue, custom)
    val darkTheme = theme == AppTheme.Dark || theme == AppTheme.Pitch
    val main = if (accent == Accent.Custom) Color(CoreColor.fit(custom, darkTheme)) else Color(accent.main)       // a custom colour is moved a little if it would hardly show on the cards
    val deep0 = if (accent == Accent.Custom) shade(main, -0.25f) else Color(accent.deep)
    val dark = theme == AppTheme.Dark || theme == AppTheme.Pitch
    fun c(v: Long) = Color(0xFF000000 or v)
    val (bg, card, ink, muted, hair, chip, seg) = when (theme) {
        AppTheme.Light -> listOf(c(0xF2F2F2), c(0xFFFFFF), c(0x191919), c(0x767676), c(0xEFEFEF), c(0xF0F0F0), c(0xE8E8E8))
        AppTheme.Dark -> listOf(c(0x161719), c(0x242527), c(0xF2F2F2), c(0xB3B3B3), c(0x333436), c(0x323335), c(0x323335))
        AppTheme.Pitch -> listOf(c(0x000000), c(0x0D0D0F), c(0xF2F2F2), c(0xA8A8A8), c(0x1D1D20), c(0x171719), c(0x171719))
        AppTheme.Pebble -> listOf(c(0xF0F0FF), c(0xFFFFFF), c(0x0F1230), c(0x6B7185), c(0xE3E6F2), c(0xECEEF8), c(0xE3E6F2))
        AppTheme.DynamicYou -> listOf(c(0xF2F2F2), c(0xFFFFFF), c(0x191919), c(0x767676), c(0xEFEFEF), c(0xF0F0F0), c(0xE8E8E8))
        AppTheme.Material -> listOf(c(0xE9EDE2), c(0xFFFFFF), c(0x1D2A17), c(0x5C6B55), c(0xE6EADD), c(0xEFF2E8), c(0xE2E7D8))
    }
    val deep = if (dark) main else deep0
    val soft = if (dark) lerp(card, main, .18f) else lerp(Color.White, main, .2f)
    return Pal(
        dark, bg, card, ink, muted, hair, chip, seg, main, deep, soft,
        if (deep.luminance() > .45f) c(0x151515) else Color.White,
        if (theme == AppTheme.Material) c(0xE3EAD6) else soft,
        if (theme == AppTheme.Material) c(0x2F4719) else if (dark) ink else deep,
        if (theme == AppTheme.Pebble) c(0x16A34A) else c(0x4C7A2B), c(0xB4402C), c(0xC08A1E),
        if (theme == AppTheme.Pebble) c(0xD6E3FF) else bg, bg, if (theme == AppTheme.Pebble) c(0xFBE8F5) else bg,
    )
}
private operator fun <T> List<T>.component6() = this[5]
private operator fun <T> List<T>.component7() = this[6]

@Composable
private fun Color.anim(spec: AnimationSpec<Color>) = animateColorAsState(this, spec, label = "pal").value

@Composable
private fun Pal.animated(s: AnimationSpec<Color>) = Pal(
    dark, bg.anim(s), card.anim(s), ink.anim(s), muted.anim(s), hair.anim(s), chip.anim(s), seg.anim(s),
    accent.anim(s), accentD.anim(s), soft.anim(s), onAccent.anim(s), avBg.anim(s), avFg.anim(s), ok, danger, warn,
    bgTop.anim(s), bgMid.anim(s), bgBot.anim(s),
)

val LocalPal = compositionLocalOf { buildPal(AppTheme.Material, Accent.Sage, 0) }
val LocalGlow = compositionLocalOf { true }
val LocalSmooth = compositionLocalOf { true }

/** Design tokens. Same names as before, but they now follow the current theme. */
object PB {
    val Ink: Color @Composable get() = LocalPal.current.ink
    val Muted: Color @Composable get() = LocalPal.current.muted
    val Blue: Color @Composable get() = LocalPal.current.accentD        // accent, strong
    val Violet: Color @Composable get() = LocalPal.current.accent       // accent, bright
    val Chip: Color @Composable get() = LocalPal.current.chip
    val Hairline: Color @Composable get() = LocalPal.current.hair
    val Green: Color @Composable get() = LocalPal.current.ok
    val Card: Color @Composable get() = LocalPal.current.card
    val Seg: Color @Composable get() = LocalPal.current.seg
    val Soft: Color @Composable get() = LocalPal.current.soft
    val OnAccent: Color @Composable get() = LocalPal.current.onAccent
    val AvBg: Color @Composable get() = LocalPal.current.avBg
    val AvFg: Color @Composable get() = LocalPal.current.avFg
    val Danger: Color @Composable get() = LocalPal.current.danger
    val Warn: Color @Composable get() = LocalPal.current.warn
    val Glow: Color @Composable get() = if (LocalGlow.current) LocalPal.current.accent.copy(.35f) else Color.Black.copy(.18f)
    val Brand: Brush @Composable get() = Brush.horizontalGradient(listOf(LocalPal.current.accentD, LocalPal.current.accent))
    val Backdrop: Brush @Composable get() = LocalPal.current.let { Brush.verticalGradient(listOf(it.bgTop, it.bgMid, it.bgBot)) }
    /** Workspace / group colours (PackageMe palette). */
    val Swatches = listOf(0xFF4C6B2F, 0xFF6B5B8A, 0xFFC08A1E, 0xFF3F7F78, 0xFFB4402C, 0xFF5B7FA6, 0xFF8A5A7A, 0xFF7A8F3A)
}

@OptIn(ExperimentalTextApi::class)
val PBFont = FontFamily(listOf(400 to FontWeight.Normal, 500 to FontWeight.Medium, 600 to FontWeight.SemiBold,
    700 to FontWeight.Bold, 800 to FontWeight.ExtraBold, 900 to FontWeight.Black).map { (w, fw) ->
    Font(R.font.onegit_sans, fw, variationSettings = FontVariation.Settings(FontVariation.weight(w)))
})

private fun Typography.withFont(f: FontFamily): Typography {
    fun TextStyle.x() = copy(fontFamily = f)
    return copy(displayLarge.x(), displayMedium.x(), displaySmall.x(), headlineLarge.x(), headlineMedium.x(), headlineSmall.x(),
        titleLarge.x(), titleMedium.x(), titleSmall.x(), bodyLarge.x(), bodyMedium.x(), bodySmall.x(), labelLarge.x(), labelMedium.x(), labelSmall.x())
}

@Composable
fun PebbleTheme(s: Settings, privateOn: Boolean = false, content: @Composable () -> Unit) {
    val device = deviceScheme()
    val sysDark = androidx.compose.foundation.isSystemInDarkTheme()
    // Private browsing fades the whole app to a dark purple look, so it is obvious at a glance.
    val target = remember(s.theme, s.accent, s.customAccent, device, sysDark, privateOn) {
        if (privateOn) buildPal(AppTheme.Pitch, Accent.Purple, s.customAccent) else buildPal(s.theme, s.accent, s.customAccent, device, sysDark)
    }
    val pal = target.animated(if (s.smooth) tween(480, easing = FastOutSlowInEasing) else snap())
    val font = if (s.sysFont) FontFamily.Default else PBFont
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        val w = (view.context as Activity).window
        WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = !pal.dark; isAppearanceLightNavigationBars = !pal.dark }
    }
    val scheme = if (pal.dark) darkColorScheme(
        primary = pal.accentD, onPrimary = pal.onAccent, surface = pal.card, onSurface = pal.ink, background = pal.bg, onBackground = pal.ink,
        surfaceVariant = pal.chip, onSurfaceVariant = pal.muted, outline = pal.muted, outlineVariant = pal.hair, surfaceTint = Color.Transparent,
    ) else lightColorScheme(
        primary = pal.accentD, onPrimary = pal.onAccent, surface = pal.card, onSurface = pal.ink, background = pal.bg, onBackground = pal.ink,
        surfaceVariant = pal.chip, onSurfaceVariant = pal.muted, outline = pal.muted, outlineVariant = pal.hair, surfaceTint = Color.Transparent,
    )
    CompositionLocalProvider(LocalPal provides pal, LocalGlow provides s.glow, LocalSmooth provides s.smooth) {
        MaterialTheme(colorScheme = scheme, typography = remember(font) { Typography().withFont(font) }, content = content)
    }
}

@Composable
fun SoftCard(modifier: Modifier = Modifier, radius: Dp = 28.dp, content: @Composable ColumnScope.() -> Unit) = Surface(
    modifier = modifier, shape = RoundedCornerShape(radius), color = PB.Card, shadowElevation = 4.dp, tonalElevation = 0.dp,
) { Column(content = content) }

@Composable
fun IconPill(icon: ImageVector, desc: String, enabled: Boolean = true, tint: Color = PB.Blue, bg: Color = PB.Card, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val bgA by animateColorAsState(bg, tween(260), label = "pillBg")
    val tintA by animateColorAsState(if (enabled) tint else tint.copy(0.3f), tween(200), label = "pillTint")
    Box(
        Modifier.bouncy(enabled = enabled, onLongClick = onLong, onClick = onClick).size(40.dp).shadow(1.5.dp, CircleShape).clip(CircleShape).background(bgA),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = tintA, modifier = Modifier.size(20.dp)) }
}

@Composable
fun TextPill(text: String, icon: ImageVector? = null, leading: (@Composable () -> Unit)? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.bouncy(onLongClick = onLong, onClick = onClick).height(40.dp).shadow(1.5.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(PB.Card)
            .padding(horizontal = 14.dp).animateContentSize(),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        leading?.invoke()
        if (icon != null) Icon(icon, null, tint = PB.Blue, modifier = Modifier.size(18.dp))
        Text(text, color = PB.Blue, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Letter avatar. Default is white-on-colour (workspaces); sites use the soft PackageMe look via PB.AvBg / PB.AvFg. */
@Composable
fun Avatar(letter: String, color: Color, size: Dp = 28.dp, onColor: Color = Color.White) = Box(
    Modifier.size(size).clip(CircleShape).background(color), contentAlignment = Alignment.Center,
) { Text(letter.take(2).uppercase(), color = onColor, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold) }

/** PackageMe segmented control: soft track, white selected thumb. The thumb colour fades. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) = Row(
    Modifier.clip(RoundedCornerShape(50)).background(PB.Seg).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
) {
    options.forEachIndexed { i, o ->
        val on = i == selected
        val bg by animateColorAsState(if (on) PB.Card else Color.Transparent, tween(220), label = "seg")
        Box(Modifier.clip(RoundedCornerShape(50)).background(bg).clickable { onSelect(i) }.padding(horizontal = 11.dp, vertical = 6.dp)) {
            Text(o, fontSize = 13.sp, color = if (on) PB.Blue else PB.Muted, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun PBSwitch(checked: Boolean, onChange: (Boolean) -> Unit) = Switch(
    checked, onChange, colors = SwitchDefaults.colors(
        checkedTrackColor = PB.Blue, checkedThumbColor = Color.White, checkedBorderColor = Color.Transparent,
        uncheckedTrackColor = PB.Seg, uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent,
    ),
)

@Composable
fun SectionLabel(text: String) = Text(
    text.lowercase().replaceFirstChar { it.uppercase() }, color = PB.Muted, fontSize = 14.sp, letterSpacing = 0.3.sp, fontWeight = FontWeight.Bold,
)

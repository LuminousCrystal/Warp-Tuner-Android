package io.wtune

import android.os.Build
import androidx.compose.material3.*
import androidx.compose.ui.res.colorResource
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

var rev by mutableIntStateOf(0)
fun flag(k: String, d: Boolean = false) = rev.let { Vpn.prefs.getBoolean(k, d) }
fun int(k: String, d: Int) = rev.let { Vpn.prefs.getInt(k, d) }
fun str(k: String, d: String = "") = rev.let { Vpn.prefs.getString(k, d) ?: d }
fun save(k: String, v: Any) {
    Vpn.prefs.edit().apply {
        when (v) { is Boolean -> putBoolean(k, v); is Int -> putInt(k, v); is String -> putString(k, v) }
    }.apply()
    rev++
}

class V(val name: String, val dark: Boolean, val bg: Long, val surface: Long, val text: Long, val border: Long, val accent: Long)
/** light and dark are the variants used by "Auto". */
class Family(val name: String, val light: Int, val dark: Int, val variants: List<V>)

val families = listOf(
    Family("Classic", 0, 1, listOf(
        V("White & Orange", false, 0xFFFFFFFF, 0xFFF6F6F7, 0xFF1D1D1F, 0xFFE2E2E5, 0xFFF4761B),
        V("Dark & Orange", true, 0xFF121212, 0xFF1E1E1F, 0xFFF2F2F2, 0xFF353537, 0xFFFF8A33),
        V("Slate & Orange", true, 0xFF0F172A, 0xFF1E293B, 0xFFE2E8F0, 0xFF334155, 0xFFFB923C),
        V("AMOLED & Amber", true, 0xFF000000, 0xFF0E0E0E, 0xFFEDEDED, 0xFF262626, 0xFFFFB300),
        V("Cobalt", false, 0xFFF7F9FD, 0xFFFFFFFF, 0xFF111A2E, 0xFFD8E0EF, 0xFF1F5AE0),
        V("Forest", false, 0xFFFAF5E9, 0xFFFFFCF4, 0xFF23291F, 0xFFE3DAC3, 0xFF2E6B45))),
    Family("Catppuccin", 0, 3, listOf(
        V("Latte", false, 0xFFEFF1F5, 0xFFE6E9EF, 0xFF4C4F69, 0xFFBCC0CC, 0xFF8839EF),
        V("Frappé", true, 0xFF303446, 0xFF414559, 0xFFC6D0F5, 0xFF51576D, 0xFFCA9EE6),
        V("Macchiato", true, 0xFF24273A, 0xFF363A4F, 0xFFCAD3F5, 0xFF494D64, 0xFFC6A0F6),
        V("Mocha", true, 0xFF1E1E2E, 0xFF313244, 0xFFCDD6F4, 0xFF45475A, 0xFFCBA6F7))),
    Family("Rosé Pine", 2, 0, listOf(
        V("Main", true, 0xFF191724, 0xFF1F1D2E, 0xFFE0DEF4, 0xFF403D52, 0xFFEBBCBA),
        V("Moon", true, 0xFF232136, 0xFF2A273F, 0xFFE0DEF4, 0xFF44415A, 0xFFEA9A97),
        V("Dawn", false, 0xFFFAF4ED, 0xFFFFFAF3, 0xFF575279, 0xFFDFDAD9, 0xFFB4637A))),
    Family("Gruvbox", 1, 0, listOf(
        V("Dark", true, 0xFF282828, 0xFF3C3836, 0xFFEBDBB2, 0xFF504945, 0xFFFE8019),
        V("Light", false, 0xFFFBF1C7, 0xFFF2E5BC, 0xFF3C3836, 0xFFD5C4A1, 0xFFAF3A03))),
    Family("Nord", 1, 0, listOf(
        V("Polar Night", true, 0xFF2E3440, 0xFF3B4252, 0xFFECEFF4, 0xFF4C566A, 0xFF88C0D0),
        V("Snow Storm", false, 0xFFECEFF4, 0xFFFFFFFF, 0xFF2E3440, 0xFFD8DEE9, 0xFF5E81AC))),
    Family("Tokyo Night", 2, 0, listOf(
        V("Night", true, 0xFF1A1B26, 0xFF24283B, 0xFFC0CAF5, 0xFF414868, 0xFF7AA2F7),
        V("Storm", true, 0xFF24283B, 0xFF292E42, 0xFFC0CAF5, 0xFF414868, 0xFF7AA2F7),
        V("Day", false, 0xFFE1E2E7, 0xFFD5D6DB, 0xFF3760BF, 0xFFC4C8DA, 0xFF2E7DE9))),
    Family("Dracula", 1, 0, listOf(
        V("Alucard", false, 0xFFFFFBEB, 0xFFEFEDDC, 0xFF1F1F1F, 0xFFCFCFDE, 0xFF644AC9),
        V("Dracula", true, 0xFF282A36, 0xFF44475A, 0xFFF8F8F2, 0xFF6272A4, 0xFFBD93F9))),
)

val styles = listOf("Tonal" to PaletteStyle.TonalSpot, "Vibrant" to PaletteStyle.Vibrant,
    "Expressive" to PaletteStyle.Expressive, "Rainbow" to PaletteStyle.Rainbow,
    "Fruit salad" to PaletteStyle.FruitSalad, "Neutral" to PaletteStyle.Neutral)

@Composable
fun scheme(systemDark: Boolean): Pair<ColorScheme, Boolean> {
    val style = int("wallpaper", 0)
    if (style > 0) {
        val choice = int("theme", 0)
        val night = if (choice == 0) systemDark else choice == 2
        // Seed from the wallpaper on Android 12+, otherwise from the Classic orange.
        val seed = if (Build.VERSION.SDK_INT >= 31) colorResource(android.R.color.system_accent1_500) else Color(0xFFF4761B)
        val d = dynamicColorScheme(seed, night, isAmoled = false, style = styles[(style - 1).coerceIn(styles.indices)].second)
        return d.copy(background = d.surfaceContainerLow, surface = d.surfaceContainerLow,
            surfaceVariant = d.surfaceContainerHighest) to night
    }
    val f = families[int("family", 0).coerceIn(families.indices)]
    val mode = int("theme", 0)
    val auto = if (if (mode == 0) systemDark else mode == 2) f.dark else f.light
    val t = f.variants.getOrNull(int("variant", -1)) ?: f.variants[auto]
    val accent = Color(t.accent)
    val surface = Color(t.surface)
    val text = Color(t.text)
    val soft = lerp(surface, accent, 0.18f)
    val base = if (t.dark) darkColorScheme() else lightColorScheme()
    return base.copy(primary = accent, onPrimary = if (t.dark) Color(t.bg) else Color.White,
        primaryContainer = soft, onPrimaryContainer = text, secondaryContainer = soft, onSecondaryContainer = text,
        tertiary = accent, background = Color(t.bg), onBackground = text, surface = Color(t.bg), onSurface = text,
        surfaceVariant = surface, onSurfaceVariant = lerp(text, surface, 0.25f), surfaceContainer = surface,
        surfaceContainerHigh = surface, surfaceContainerHighest = surface, surfaceContainerLow = surface,
        outline = Color(t.border), outlineVariant = Color(t.border)) to t.dark
}

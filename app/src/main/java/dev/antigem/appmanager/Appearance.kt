package dev.antigem.appmanager

import android.content.SharedPreferences
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/**
 * Immutable snapshot of every appearance switch, handed to components through
 * [LocalAppearanceTraits] instead of reading [AppSettings] directly.
 */
@Immutable
internal data class AppearanceTraits(
    val dark: Boolean = true,
    val amoled: Boolean = false,
    val pureBlack: Boolean = false,
    val liquidGlass: Boolean = false,
    val outlines: Boolean = true,
    val parallax: Boolean = true,
    val blur: Float = 0f,
    val transparency: Float = 0.50f,
    val depth: Float = 12f,
    val reflection: Float = 0.60f,
    val edgeBrightness: Float = 0.70f,
    val tint: Float = 0.35f,
    val uiScale: Float = 1f,
)

internal val LocalAppearanceTraits = staticCompositionLocalOf { AppearanceTraits() }

/** Adapters that turn [AppearanceTraits] into values components draw with. */
internal object AppearanceDefaults {
    private val traits: AppearanceTraits
        @Composable @ReadOnlyComposable get() = LocalAppearanceTraits.current

    @Composable fun glass(): Boolean = traits.liquidGlass
    @Composable fun outlines(): Boolean = traits.outlines
    @Composable fun parallax(): Boolean = traits.parallax
    @Composable fun blur(): Float = traits.blur
    @Composable fun transparency(): Float = traits.transparency
    @Composable fun depth(): Float = traits.depth
    @Composable fun reflection(): Float = traits.reflection
    @Composable fun edgeBrightness(): Float = traits.edgeBrightness
    @Composable fun tint(): Float = traits.tint

    /** Opacity of a glass fill, the same curve [GlassSurface] has always used. */
    @Composable fun fillAlpha(): Float =
        if (traits.liquidGlass) (1f - traits.transparency).coerceIn(0.08f, 0.96f) else 1f
}

internal enum class RandomInterval(val label: String) {
    ON_LAUNCH("Every launch"),
    DAILY("Daily"),
    EVERY_3_DAYS("Every 3 days"),
}

/**
 * Glass presets. Heavy is the default: a blurred animated backdrop, low-fill surfaces and strong
 * rims. Balanced halves the blur and depth; Off keeps the pre-existing flat look.
 */
internal enum class GlassQuality(
    val label: String,
    val transparency: Float,
    val blur: Float,
    val depth: Float,
    val reflection: Float,
    val edge: Float,
    val tint: Float,
) {
    OFF("Off", 0.50f, 0f, 0f, 0f, 0.50f, 0.20f),
    BALANCED("Balanced", 0.50f, 8f, 14f, 0.70f, 0.80f, 0.35f),
    HEAVY("Heavy", 0.55f, 14f, 22f, 0.90f, 0.95f, 0.42f);

    fun applyToSettings() {
        AppSettings.glassTransparency.floatValue = transparency
        AppSettings.backgroundBlur.floatValue = blur
        AppSettings.glassDepth.floatValue = depth
        AppSettings.glassReflection.floatValue = reflection
        AppSettings.edgeBrightness.floatValue = edge
        AppSettings.glassTint.floatValue = tint
        AppSettings.glassQuality.value = this
    }
}

internal fun randomBackgroundFor(interval: RandomInterval, seed: Long): BackgroundType {
    val pool = BackgroundType.entries.filter { it != BackgroundType.NONE }
    return pool[Random(seed).nextInt(pool.size)]
}

private fun contentOn(color: Color): Color =
    if (color.luminance() > 0.45f) Color(0xFF111111) else Color.White

/**
 * Expands the five colours of an [AppTheme] into a full Material 3 scheme, so components
 * Pocket does not style by hand still follow the theme. Containers are derived with [lerp]
 * rather than declared, which keeps every theme consistent without a colour table per theme.
 */
internal fun AppTheme.toColorScheme(
    customAccent: Color?,
    dark: Boolean,
    pureBlack: Boolean,
): ColorScheme {
    val accent = customAccent ?: if (dark) darkAccent else lightAccent
    val page = when {
        dark && pureBlack -> Color.Black
        dark -> darkPage
        else -> lightPage
    }
    val surface = if (dark) lerp(page, Color.White, 0.07f) else lerp(page, Color.White, 0.62f)
    val surfaceHigh = if (dark) lerp(surface, Color.White, 0.06f) else lerp(surface, Color.White, 0.45f)
    val surfaceHighest = if (dark) lerp(surface, Color.White, 0.10f) else Color.White
    val onPage = if (dark) Color(0xFFE7F0EC) else Color(0xFF18312C)
    val onVariant = if (dark) lerp(onPage, page, 0.30f) else lerp(onPage, page, 0.35f)
    val primaryContainer = lerp(accent, page, if (dark) 0.72f else 0.82f)
    val secondary = lerp(accent, secondaryAccent, 0.55f)
    val secondaryContainer = lerp(secondary, page, if (dark) 0.74f else 0.84f)
    val tertiary = secondaryAccent
    val tertiaryContainer = lerp(tertiary, page, if (dark) 0.76f else 0.86f)
    val outline = if (dark) lerp(onPage, page, 0.45f) else lerp(onPage, page, 0.55f)
    val outlineVariant = if (dark) lerp(onPage, page, 0.75f) else lerp(onPage, page, 0.68f)

    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent,
        onPrimary = contentOn(accent),
        primaryContainer = primaryContainer,
        onPrimaryContainer = contentOn(primaryContainer),
        secondary = secondary,
        onSecondary = contentOn(secondary),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = contentOn(secondaryContainer),
        tertiary = tertiary,
        onTertiary = contentOn(tertiary),
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = contentOn(tertiaryContainer),
        background = page,
        onBackground = onPage,
        surface = surface,
        onSurface = onPage,
        surfaceVariant = if (dark) lerp(surface, onPage, 0.08f) else lerp(page, onPage, 0.06f),
        onSurfaceVariant = onVariant,
        surfaceContainerLowest = page,
        surfaceContainerLow = if (dark) lerp(page, surface, 0.5f) else lerp(page, Color.White, 0.35f),
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceHigh,
        surfaceContainerHighest = surfaceHighest,
        surfaceBright = surfaceHighest,
        surfaceDim = if (dark) lerp(page, Color.Black, 0.3f) else page,
        surfaceTint = accent,
        inverseSurface = onPage,
        inverseOnSurface = page,
        inversePrimary = lerp(accent, Color.White, 0.4f),
        outline = outline,
        outlineVariant = outlineVariant,
        scrim = Color.Black,
    )
}

/**
 * Reads and writes every appearance preference in one place, and stores named looks as JSON
 * so a whole look can be saved and restored as one value.
 */
internal object AppearanceStore {
    private const val PRESETS_KEY = "appearance_presets"

    fun save(prefs: SharedPreferences) {
        prefs.edit()
            .putBoolean("dark_mode", AppSettings.darkMode.value)
            .putString("theme", AppSettings.theme.value.name)
            .putString("custom_accent", AppSettings.customAccent.value?.let(::colorToHex).orEmpty())
            .putBoolean("liquid_glass", AppSettings.liquidGlass.value)
            .putBoolean("settings_icon_custom", AppSettings.settingsIconCustom.value)
            .putBoolean("refresh_icon_custom", AppSettings.refreshIconCustom.value)
            .putBoolean("outlines", AppSettings.outlines.value)
            .putString("background_type", AppSettings.background.value.name)
            .putBoolean("parallax", AppSettings.parallax.value)
            .putBoolean("pure_black", AppSettings.pureBlack.value)
            .putFloat("ui_scale", AppSettings.uiScale.floatValue)
            .putBoolean("random_background", AppSettings.randomBackground.value)
            .putString("random_interval", AppSettings.randomInterval.value.name)
            .putInt("refresh_rate", AppSettings.refreshRate.intValue)
            .putBoolean("refresh_rate_user_set", AppSettings.refreshRateUserSet.value)
            .putFloat("glass_transparency", AppSettings.glassTransparency.floatValue)
            .putFloat("background_blur", AppSettings.backgroundBlur.floatValue)
            .putFloat("glass_depth", AppSettings.glassDepth.floatValue)
            .putFloat("glass_reflection", AppSettings.glassReflection.floatValue)
            .putFloat("edge_brightness", AppSettings.edgeBrightness.floatValue)
            .putFloat("glass_tint", AppSettings.glassTint.floatValue)
            .putString("glass_quality", AppSettings.glassQuality.value.name)
            .apply()
    }

    fun loadPresets(prefs: SharedPreferences): List<Pair<String, JSONObject>> = runCatching {
        val raw = prefs.getString(PRESETS_KEY, null) ?: return emptyList()
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val name = item.optString("name")
            if (name.isBlank()) null else name to item
        }
    }.getOrDefault(emptyList())

    fun savePreset(prefs: SharedPreferences, name: String): List<Pair<String, JSONObject>> {
        val snapshot = capture().put("name", name)
        val updated = loadPresets(prefs).filterNot { it.first.equals(name, ignoreCase = true) } + (name to snapshot)
        writePresets(prefs, updated)
        return updated
    }

    fun deletePreset(prefs: SharedPreferences, name: String): List<Pair<String, JSONObject>> {
        val updated = loadPresets(prefs).filterNot { it.first.equals(name, ignoreCase = true) }
        writePresets(prefs, updated)
        return updated
    }

    private fun writePresets(prefs: SharedPreferences, presets: List<Pair<String, JSONObject>>) {
        val array = JSONArray()
        presets.forEach { array.put(it.second) }
        prefs.edit().putString(PRESETS_KEY, array.toString()).apply()
    }

    fun capture(): JSONObject = JSONObject().apply {
        put("theme", AppSettings.theme.value.name)
        put("dark", AppSettings.darkMode.value)
        put("pureBlack", AppSettings.pureBlack.value)
        put("accent", AppSettings.customAccent.value?.let(::colorToHex).orEmpty())
        put("liquidGlass", AppSettings.liquidGlass.value)
        put("outlines", AppSettings.outlines.value)
        put("parallax", AppSettings.parallax.value)
        put("background", AppSettings.background.value.name)
        put("randomBackground", AppSettings.randomBackground.value)
        put("randomInterval", AppSettings.randomInterval.value.name)
        put("uiScale", AppSettings.uiScale.floatValue.toDouble())
        put("transparency", AppSettings.glassTransparency.floatValue.toDouble())
        put("blur", AppSettings.backgroundBlur.floatValue.toDouble())
        put("depth", AppSettings.glassDepth.floatValue.toDouble())
        put("reflection", AppSettings.glassReflection.floatValue.toDouble())
        put("edge", AppSettings.edgeBrightness.floatValue.toDouble())
        put("tint", AppSettings.glassTint.floatValue.toDouble())
    }

    fun apply(prefs: SharedPreferences, preset: JSONObject) {
        AppSettings.theme.value = runCatching {
            AppTheme.valueOf(preset.optString("theme", AppTheme.AMOLED.name))
        }.getOrDefault(AppTheme.AMOLED)
        AppSettings.darkMode.value = preset.optBoolean("dark", true)
        AppSettings.pureBlack.value = preset.optBoolean("pureBlack", false)
        AppSettings.customAccent.value = preset.optString("accent")
            .takeIf { it.isNotBlank() }
            ?.let { hex -> runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull() }
        AppSettings.liquidGlass.value = preset.optBoolean("liquidGlass", true)
        AppSettings.outlines.value = preset.optBoolean("outlines", true)
        AppSettings.parallax.value = preset.optBoolean("parallax", true)
        AppSettings.background.value = runCatching {
            BackgroundType.valueOf(preset.optString("background", BackgroundType.SPACE.name))
        }.getOrDefault(BackgroundType.SPACE)
        AppSettings.randomBackground.value = preset.optBoolean("randomBackground", false)
        AppSettings.randomInterval.value = runCatching {
            RandomInterval.valueOf(preset.optString("randomInterval", RandomInterval.DAILY.name))
        }.getOrDefault(RandomInterval.DAILY)
        AppSettings.uiScale.floatValue = preset.optDouble("uiScale", 1.0).toFloat().coerceIn(0.85f, 1.15f)
        AppSettings.glassTransparency.floatValue = preset.optDouble("transparency", 0.50).toFloat().coerceIn(0.05f, 0.90f)
        AppSettings.backgroundBlur.floatValue = preset.optDouble("blur", 0.0).toFloat().coerceIn(0f, 24f)
        AppSettings.glassDepth.floatValue = preset.optDouble("depth", 12.0).toFloat().coerceIn(0f, 28f)
        AppSettings.glassReflection.floatValue = preset.optDouble("reflection", 0.60).toFloat().coerceIn(0f, 1f)
        AppSettings.edgeBrightness.floatValue = preset.optDouble("edge", 0.70).toFloat().coerceIn(0f, 1f)
        AppSettings.glassTint.floatValue = preset.optDouble("tint", 0.35).toFloat().coerceIn(0f, 1f)
        save(prefs)
    }
}

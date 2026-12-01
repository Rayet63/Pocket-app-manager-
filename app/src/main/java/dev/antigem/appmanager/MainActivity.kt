package dev.antigem.appmanager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.graphics.Color as AndroidColor
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.DateFormat
import java.text.DecimalFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class AppTheme(
    val label: String,
    val lightAccent: Color,
    val darkAccent: Color,
    val secondaryAccent: Color,
    val lightPage: Color,
    val darkPage: Color,
) {
    AMOLED("AMOLED Black", Color(0xFF00AFAE), Color(0xFF66DCC4), Color(0xFF1E5AA8), Color.Black, Color.Black),
    MORPHE("Morphe Blue", Color(0xFF1E5AA8), Color(0xFF7CB4FF), Color(0xFF00AFAE), Color(0xFFE3ECF8), Color(0xFF0D1420)),
    MINT("Mint", Color(0xFF146A4D), Color(0xFF82D7C0), Color(0xFF2EA88B), Color(0xFFDAEDE8), Color(0xFF101A17)),
    OCEAN("Ocean", Color(0xFF315FA8), Color(0xFF91B9FF), Color(0xFF00B8D4), Color(0xFFDFEAF8), Color(0xFF111722)),
    VIOLET("Violet", Color(0xFF7047A3), Color(0xFFC2A0F2), Color(0xFF8E24AA), Color(0xFFECE4F7), Color(0xFF191420)),
    ROSE("Rose", Color(0xFFA44060), Color(0xFFFFA6BE), Color(0xFFD81B60), Color(0xFFF5E2E8), Color(0xFF1B1417)),
    AMBER("Amber", Color(0xFF89600E), Color(0xFFFFD27C), Color(0xFFEF6C00), Color(0xFFF2EAD7), Color(0xFF1A1811)),
    CRIMSON("Crimson", Color(0xFFB3261E), Color(0xFFFF897D), Color(0xFFD32F2F), Color(0xFFF7E4E4), Color(0xFF1C1212)),
    MONOCHROME("Monochrome", Color(0xFF565E68), Color(0xFFC8CED8), Color(0xFF8E929C), Color(0xFFF2F4F8), Color(0xFF0E1014)),
}

private val ACCENT_PRESETS = listOf(
    Color(0xFF00AFAE), // Morphe Teal
    Color(0xFF1E5AA8), // Morphe Blue
    Color(0xFF66DCC4), // Mint
    Color(0xFF91B9FF), // Sky
    Color(0xFFC2A0F2), // Violet
    Color(0xFFFFA6BE), // Rose
    Color(0xFFFFD27C), // Amber
    Color(0xFFFF897D), // Coral
    Color(0xFF43A047), // Emerald
    Color(0xFF00B8D4), // Cyan
    Color(0xFFD81B60), // Magenta
    Color(0xFFC8CED8), // Silver
)

internal object AppSettings {
    val darkMode = mutableStateOf(true)
    val theme = mutableStateOf(AppTheme.AMOLED)
    val customAccent = mutableStateOf<Color?>(null)
    val liquidGlass = mutableStateOf(true)
    val outlines = mutableStateOf(true)
    val pureBlack = mutableStateOf(false)
    val uiScale = mutableFloatStateOf(1f)
    val randomBackground = mutableStateOf(false)
    val randomInterval = mutableStateOf(RandomInterval.DAILY)
    val background = mutableStateOf(BackgroundType.SPACE)
    val parallax = mutableStateOf(true)
    val refreshRate = mutableIntStateOf(120)
    val refreshRateUserSet = mutableStateOf(false)
    val glassQuality = mutableStateOf(GlassQuality.HEAVY)
    val glassTransparency = mutableFloatStateOf(0.50f)
    val backgroundBlur = mutableFloatStateOf(0f)
    val glassDepth = mutableFloatStateOf(12f)
    val glassReflection = mutableFloatStateOf(0.60f)
    val edgeBrightness = mutableFloatStateOf(0.70f)
    val glassTint = mutableFloatStateOf(0.35f)
}

@Composable
internal fun Modifier.jellyBounce(
    scaleDown: Float = 0.94f,
    squish: Float = 1f,
    haptic: Boolean = false,
    onClick: (() -> Unit)? = null,
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val hapticFeedback = LocalHapticFeedback.current
    val press = animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        // Under-damped on purpose: the release overshoots past rest and springs back,
        // which is what makes the surface read as gel instead of a plain fade.
        animationSpec = spring(dampingRatio = 0.34f, stiffness = 620f),
        label = "jellyPress",
    )
    val amount = (1f - scaleDown) * squish
    val mod = this.graphicsLayer {
        val p = press.value.coerceIn(-0.6f, 1.6f)
        scaleX = 1f + amount * 0.6f * p
        scaleY = 1f - amount * p
    }
    return if (onClick != null) {
        mod.clickable(
            interactionSource = interactionSource,
            indication = null,
        ) {
            if (haptic) hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        }
    } else mod
}

private val IsAmoled: Boolean get() = AppSettings.theme.value == AppTheme.AMOLED
internal val IsDarkAppearance: Boolean get() = AppSettings.darkMode.value || IsAmoled
internal val Ink: Color get() = if (IsDarkAppearance) Color(0xFFE7F0EC) else Color(0xFF18312C)
internal val Muted: Color get() = if (IsDarkAppearance) Color(0xFF9AAFA7) else Color(0xFF657B75)
internal val Green: Color
    get() = AppSettings.customAccent.value ?: if (IsDarkAppearance) AppSettings.theme.value.darkAccent else AppSettings.theme.value.lightAccent
internal val SecondaryAccent: Color get() = AppSettings.theme.value.secondaryAccent
private val Page: Color get() = when {
    IsAmoled -> Color.Black
    AppSettings.darkMode.value && AppSettings.pureBlack.value -> Color.Black
    AppSettings.darkMode.value -> AppSettings.theme.value.darkPage
    else -> AppSettings.theme.value.lightPage
}
private val WhiteGlass: Color get() = when { IsAmoled -> Color(0xCC0A0C10); AppSettings.darkMode.value -> AppSettings.theme.value.darkPage.copy(alpha = 0.78f); else -> Color(0xDDFBFFFF) }
private val Outline: Color get() = if (IsDarkAppearance) Color(0x668EAAA0) else Color(0x99FFFFFF)
internal val ModalBackground: Color get() = when { IsAmoled -> Color(0xF512161E); AppSettings.darkMode.value -> AppSettings.theme.value.darkPage.copy(alpha = 0.96f); else -> Color(0xF5F5FAF8) }
internal val ModalInsetFill: Color get() = if (IsDarkAppearance) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.68f)
internal val ModalInsetBorder: Color get() = if (IsDarkAppearance) Color.White.copy(alpha = 0.12f) else Color(0xFFD5E2DD)

@Composable
internal fun ApplyDialogDim(dimAmount: Float = 0.48f) {
    val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect { dialogWindow?.setDimAmount(dimAmount) }
}
private const val EXTRA_BASIC_RENDERER = "dev.antigem.appmanager.BASIC_RENDERER"
internal const val PREFS_NAME = "app_manager_preferences"
private val LocalLiquidGlassEnabled = staticCompositionLocalOf { true }

internal enum class AppSort(val title: String) {
    NAME("Name · A to Z"), NAME_REVERSE("Name · Z to A"),
    SIZE_LARGE("Size · largest first"), SIZE_SMALL("Size · smallest first"),
    INSTALLED_NEW("Install date · newest"), INSTALLED_OLD("Install date · oldest"),
    UPDATED_NEW("Updated · newest"), LAST_USED("Last used · newest"),
    USAGE("Usage · most time"),
}

internal enum class AppFilter(val title: String) {
    ALL("All apps"), USER("User apps"), SYSTEM("System apps"),
    LARGE("Over 100 MB"), RECENT_INSTALL("Installed in 30 days"),
    RECENT_UPDATE("Updated in 30 days"), NEVER_USED("Not used in available history"),
    SENSITIVE("Sensitive access granted"), DUPLICATES("Duplicates"),
}

internal val SENSITIVE_PERMISSIONS = setOf(
    "android.permission.CAMERA",
    "android.permission.RECORD_AUDIO",
    "android.permission.ACCESS_FINE_LOCATION",
    "android.permission.ACCESS_COARSE_LOCATION",
    "android.permission.ACCESS_BACKGROUND_LOCATION",
    "android.permission.READ_SMS",
    "android.permission.SEND_SMS",
    "android.permission.READ_CONTACTS",
    "android.permission.READ_CALL_LOG",
    "android.permission.READ_PHONE_STATE",
    "android.permission.BODY_SENSORS",
    "android.permission.MANAGE_EXTERNAL_STORAGE",
)

class MainActivity : ComponentActivity() {
    private var hasResumedOnce = false
    private val resumeRevision = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val reportFile = File(filesDir, "last-startup-crash.txt")
        val basicRenderer = intent.getBooleanExtra(EXTRA_BASIC_RENDERER, false)
        val currentVersion = runCatching {
            if (Build.VERSION.SDK_INT >= 28) packageManager.getPackageInfo(packageName, 0).longVersionCode
            else @Suppress("DEPRECATION") packageManager.getPackageInfo(packageName, 0).versionCode.toLong()
        }.getOrDefault(-1L)
        val reportVersion = runCatching {
            reportFile.useLines { lines ->
                lines.firstOrNull { it.startsWith("versionCode=") }?.substringAfter('=')?.toLongOrNull()
            }
        }.getOrNull()
        val reportWasStartup = runCatching {
            reportFile.useLines { lines ->
                lines.firstOrNull { it.startsWith("startupCrash=") }?.substringAfter('=')?.toBoolean()
            }
        }.getOrNull() == true
        if (!basicRenderer && reportFile.isFile && reportVersion == currentVersion && reportWasStartup) {
            showCrashReport(reportFile.readText())
            return
        }
        if (reportFile.exists()) reportFile.delete()
        File(cacheDir, "shared-apks").deleteRecursively()
        val preferences = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        AppSettings.darkMode.value = preferences.getBoolean("dark_mode", true)
        if (!preferences.getBoolean("amoled_black_default_applied", false)) {
            AppSettings.darkMode.value = true
            preferences.edit().putBoolean("dark_mode", true).putBoolean("amoled_black_default_applied", true).apply()
        }
        val amoledThemeMigration = !preferences.getBoolean("amoled_theme_migrated", false)
        AppSettings.theme.value = if (amoledThemeMigration) AppTheme.AMOLED else
            runCatching { AppTheme.valueOf(preferences.getString("theme", AppTheme.AMOLED.name)!!) }.getOrDefault(AppTheme.AMOLED)
        if (amoledThemeMigration) preferences.edit()
            .putString("theme", AppTheme.AMOLED.name)
            .putBoolean("amoled_theme_migrated", true)
            .apply()
        val liquidGlassDefaultApplied = preferences.getBoolean("liquid_glass_v2_default", false)
        if (!liquidGlassDefaultApplied) {
            AppSettings.liquidGlass.value = true
            preferences.edit().putBoolean("liquid_glass", true).putBoolean("liquid_glass_v2_default", true).apply()
        } else {
            AppSettings.liquidGlass.value = preferences.getBoolean("liquid_glass", true)
        }
        AppSettings.customAccent.value = preferences.getString("custom_accent", null)
            ?.takeIf { it.isNotBlank() }
            ?.let { hex -> runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull() }
        AppSettings.outlines.value = preferences.getBoolean("outlines", true)
        AppSettings.background.value = runCatching {
            BackgroundType.valueOf(preferences.getString("background_type", BackgroundType.SPACE.name)!!)
        }.getOrDefault(BackgroundType.SPACE)
        AppSettings.parallax.value = preferences.getBoolean("parallax", true)
        val storedQuality = preferences.getString("glass_quality", null)
        if (storedQuality == null) {
            // First run of the Glass Max build: start from the heavy preset instead of flat defaults.
            GlassQuality.HEAVY.applyToSettings()
            preferences.edit()
                .putFloat("glass_transparency", GlassQuality.HEAVY.transparency)
                .putFloat("background_blur", GlassQuality.HEAVY.blur)
                .putFloat("glass_depth", GlassQuality.HEAVY.depth)
                .putFloat("glass_reflection", GlassQuality.HEAVY.reflection)
                .putFloat("edge_brightness", GlassQuality.HEAVY.edge)
                .putFloat("glass_tint", GlassQuality.HEAVY.tint)
                .putString("glass_quality", GlassQuality.HEAVY.name)
                .apply()
        } else {
            AppSettings.glassQuality.value = runCatching { GlassQuality.valueOf(storedQuality) }
                .getOrDefault(GlassQuality.HEAVY)
            AppSettings.glassTransparency.floatValue = preferences.getFloat("glass_transparency", 0.50f).coerceIn(0.05f, 0.90f)
            AppSettings.backgroundBlur.floatValue = preferences.getFloat("background_blur", 0f).coerceIn(0f, 24f)
            AppSettings.glassDepth.floatValue = preferences.getFloat("glass_depth", 12f).coerceIn(0f, 28f)
            AppSettings.glassReflection.floatValue = preferences.getFloat("glass_reflection", 0.60f).coerceIn(0f, 1f)
            AppSettings.edgeBrightness.floatValue = preferences.getFloat("edge_brightness", 0.70f).coerceIn(0f, 1f)
            AppSettings.glassTint.floatValue = preferences.getFloat("glass_tint", 0.35f).coerceIn(0f, 1f)
        }
        AppSettings.pureBlack.value = preferences.getBoolean("pure_black", false)
        AppSettings.uiScale.floatValue = preferences.getFloat("ui_scale", 1f).coerceIn(0.85f, 1.15f)
        AppSettings.randomBackground.value = preferences.getBoolean("random_background", false)
        AppSettings.randomInterval.value = runCatching {
            RandomInterval.valueOf(preferences.getString("random_interval", RandomInterval.DAILY.name)!!)
        }.getOrDefault(RandomInterval.DAILY)
        val savedRate = preferences.getInt("refresh_rate", 120).coerceIn(60, 120)
        AppSettings.refreshRateUserSet.value = preferences.getBoolean("refresh_rate_user_set", false)
        AppSettings.refreshRate.intValue = if (AppSettings.refreshRateUserSet.value) savedRate else highestSupportedRefreshRate()
        if (basicRenderer) {
            reportFile.delete()
            AppSettings.liquidGlass.value = false
            AppSettings.background.value = BackgroundType.NONE
            preferences.edit().putBoolean("liquid_glass", false).apply()
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        applySystemBarTheme()
        applyPreferredRefreshRate(AppSettings.refreshRate.intValue)
        installCrashRecorder(reportFile)
        setContent {
            val traits = AppearanceTraits(
                dark = IsDarkAppearance,
                amoled = IsAmoled,
                pureBlack = AppSettings.pureBlack.value,
                liquidGlass = AppSettings.liquidGlass.value,
                outlines = AppSettings.outlines.value,
                parallax = AppSettings.parallax.value,
                blur = AppSettings.backgroundBlur.floatValue,
                transparency = AppSettings.glassTransparency.floatValue,
                depth = AppSettings.glassDepth.floatValue,
                reflection = AppSettings.glassReflection.floatValue,
                edgeBrightness = AppSettings.edgeBrightness.floatValue,
                tint = AppSettings.glassTint.floatValue,
                uiScale = AppSettings.uiScale.floatValue,
            )
            val baseDensity = LocalDensity.current
            val scaledDensity = remember(baseDensity, traits.uiScale) {
                Density(baseDensity.density, baseDensity.fontScale * traits.uiScale)
            }
            CompositionLocalProvider(
                LocalAppearanceTraits provides traits,
                LocalLiquidGlassEnabled provides traits.liquidGlass,
                LocalDensity provides scaledDensity,
            ) {
                val scheme = AppSettings.theme.value.toColorScheme(
                    customAccent = AppSettings.customAccent.value,
                    dark = IsDarkAppearance,
                    pureBlack = AppSettings.pureBlack.value,
                )
                MaterialTheme(colorScheme = scheme) { AppManagerScreen(resumeRevision.intValue) }
            }
        }
        window.decorView.postDelayed({ startupPhase = false }, 5_000L)
    }

    override fun onResume() {
        super.onResume()
        applyPreferredRefreshRate(AppSettings.refreshRate.intValue)
        if (hasResumedOnce) resumeRevision.intValue++ else hasResumedOnce = true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyPreferredRefreshRate(AppSettings.refreshRate.intValue)
    }

    internal fun applyPreferredRefreshRate(requested: Int) {
        runCatching {
            val display = if (Build.VERSION.SDK_INT >= 30) this.display else @Suppress("DEPRECATION") windowManager.defaultDisplay
            val currentMode = display?.mode
            val allModes = display?.supportedModes.orEmpty()
            val sameResModes = if (currentMode != null) {
                allModes.filter { it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight }
                    .ifEmpty { allModes.toList() }
            } else allModes.toList()
            val mode = sameResModes.minWithOrNull(
                compareBy<android.view.Display.Mode> { abs(it.refreshRate - requested) }.thenByDescending { it.refreshRate }
            )
            if (mode == null && Build.VERSION.SDK_INT < 34) return@runCatching
            val rate = if (mode != null && abs(mode.refreshRate - requested) <= 1.5f) mode.refreshRate else requested.toFloat()
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = if (mode != null && abs(mode.refreshRate - requested) <= 1.5f) mode.modeId else 0
                preferredRefreshRate = rate
            }
        }
    }

    private fun highestSupportedRefreshRate(): Int = runCatching {
        val display = if (Build.VERSION.SDK_INT >= 30) this.display else @Suppress("DEPRECATION") windowManager.defaultDisplay
        display?.supportedModes.orEmpty().maxOfOrNull { it.refreshRate.roundToInt() }?.coerceIn(60, 120) ?: 60
    }.getOrDefault(60)

    internal fun applySystemBarTheme() {
        runCatching {
            @Suppress("DEPRECATION")
            window.statusBarColor = AndroidColor.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = AndroidColor.TRANSPARENT
            if (Build.VERSION.SDK_INT >= 29) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !IsDarkAppearance
                isAppearanceLightNavigationBars = !IsDarkAppearance
            }
        }
    }

    private fun installCrashRecorder(reportFile: File) {
        if (crashRecorderInstalled) return
        crashRecorderInstalled = true
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
                val versionCode = if (Build.VERSION.SDK_INT >= 28) packageManager.getPackageInfo(packageName, 0).longVersionCode
                else @Suppress("DEPRECATION") packageManager.getPackageInfo(packageName, 0).versionCode.toLong()
                reportFile.writeText(
                    "Pocket App Manager startup failure\nversionCode=$versionCode\nstartupCrash=$startupPhase\n" +
                        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n\n$trace"
                )
            }
            previousHandler?.uncaughtException(thread, error)
        }
    }

    private fun showCrashReport(report: String) {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(20))
            setBackgroundColor(AndroidColor.rgb(230, 242, 239))
        }
        root.addView(TextView(this).apply {
            text = "The previous launch stopped unexpectedly"
            textSize = 21f
            setTextColor(AndroidColor.rgb(24, 49, 44))
        })
        root.addView(TextView(this).apply {
            text = "The crash details are saved here. Copy them, or try opening the app with the glass rendering turned off."
            textSize = 14f
            setTextColor(AndroidColor.rgb(75, 99, 91))
            setPadding(0, dp(10), 0, dp(10))
        })
        val trace = TextView(this).apply {
            text = report
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(AndroidColor.rgb(30, 40, 38))
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        root.addView(ScrollView(this).apply {
            addView(trace)
            setBackgroundColor(AndroidColor.WHITE)
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(Button(this).apply {
            text = "Copy crash details"
            setOnClickListener {
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("App crash details", report))
                text = "Copied — paste the details into chat"
            }
        })
        root.addView(Button(this).apply {
            text = "Try basic rendering mode"
            setOnClickListener {
                startActivity(Intent(this@MainActivity, MainActivity::class.java).putExtra(EXTRA_BASIC_RENDERER, true))
                finish()
            }
        })
        setContentView(root)
    }
}

@Volatile private var crashRecorderInstalled = false
@Volatile private var startupPhase = true

@Composable
private fun AppManagerScreen(resumeRevision: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sky = Unit
    val snackbars = remember { SnackbarHostState() }
    var inventory by remember { mutableStateOf(AppInventory(emptyList(), emptyList(), AppRepository.hasUsageAccess(context))) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var searchActive by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    var filter by remember {
        mutableStateOf(
            prefs.getString("filter", null)?.let { runCatching { AppFilter.valueOf(it) }.getOrNull() } ?: AppFilter.ALL
        )
    }
    var sort by remember {
        mutableStateOf(
            prefs.getString("sort", null)?.let { runCatching { AppSort.valueOf(it) }.getOrNull() } ?: AppSort.NAME
        )
    }
    var homeProfiles by remember {
        mutableStateOf(
            prefs.getStringSet("home_profiles", emptySet()).orEmpty()
                .mapNotNull { runCatching { AnalyticsProfileFilter.valueOf(it) }.getOrNull() }
                .toSet()
        )
    }
    var homeSources by remember {
        mutableStateOf(
            prefs.getStringSet("home_sources", emptySet()).orEmpty().toSet()
        )
    }
    var homePurposes by remember {
        mutableStateOf(
            prefs.getStringSet("home_purposes", emptySet()).orEmpty()
                .mapNotNull { raw ->
                    val mapped = when (raw) {
                        "PRODUCTIVITY" -> "Productivity & Tools"
                        "ENTERTAINMENT" -> "Entertainment"
                        "MUSIC" -> "Music"
                        "GAMES" -> "Games"
                        "AI" -> "AI"
                        "SOCIAL" -> "Social"
                        "PHOTOGRAPHY" -> "Photography & Creativity"
                        "EDUCATION" -> "Education"
                        "OTHER" -> "Other"
                        else -> raw
                    }.trim().lowercase()
                    mapped.takeIf { it.isNotEmpty() }
                }
                .toSet()
        )
    }
    var manualSources by remember { mutableStateOf(readManualSources(prefs)) }
    var manualPurposes by remember { mutableStateOf(readManualPurposes(prefs)) }
    var selectionMode by remember { mutableStateOf(false) }
    val selectedKeys = remember { mutableStateListOf<String>() }
    val appListState = rememberLazyListState()
    var detailsApp by remember { mutableStateOf<ManagedApp?>(null) }
    var reviewSelection by remember { mutableStateOf(false) }
    var compareApps by remember { mutableStateOf<List<ManagedApp>?>(null) }
    var profileMenu by remember { mutableStateOf(false) }
    var sourceMenu by remember { mutableStateOf(false) }
    var purposeMenu by remember { mutableStateOf(false) }
    var filterSortOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var analyticsOpen by remember { mutableStateOf(false) }
    var vtScannerOpen by remember { mutableStateOf(false) }
    var vtReports by remember { mutableStateOf(VtCacheStore.loadReports(context)) }
    val vtScanningKeys = remember { mutableStateListOf<String>() }
    var vtActiveNotes by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var vtBatchJob by remember { mutableStateOf<Job?>(null) }
    var vtBatchProgress by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    val glassEffectsEnabled = LocalLiquidGlassEnabled.current

    LaunchedEffect(Unit) { VtScheduler.sync(context) }

    val runSingleVtScan: (ManagedApp) -> Unit = { target ->
        if (target.key !in vtScanningKeys) {
            vtScanningKeys.add(target.key)
            vtActiveNotes = vtActiveNotes + (target.key to "Hashing APK...")
            scope.launch {
                try {
                    val result = VtEngine.scanApp(context, target) { note ->
                        vtActiveNotes = vtActiveNotes + (target.key to note)
                    }
                    vtReports = VtCacheStore.saveReport(context, result)
                } finally {
                    vtScanningKeys.remove(target.key)
                    vtActiveNotes = vtActiveNotes - target.key
                }
            }
        }
    }

    val runUploadApkVt: (ManagedApp, ApkFingerprint) -> Unit = { target, fp ->
        if (target.key !in vtScanningKeys) {
            vtScanningKeys.add(target.key)
            vtActiveNotes = vtActiveNotes + (target.key to "Preparing APK upload...")
            scope.launch {
                try {
                    val result = VtEngine.uploadBaseApkWithConsent(context, target, fp) { stage ->
                        vtActiveNotes = vtActiveNotes + (target.key to stage)
                    }
                    vtReports = VtCacheStore.saveReport(context, result)
                    result.errorNote?.let { snackbars.showSnackbar(it) }
                } finally {
                    vtScanningKeys.remove(target.key)
                    vtActiveNotes = vtActiveNotes - target.key
                }
            }
        }
    }

    val runBatchVtScan: (List<ManagedApp>) -> Unit = { targets ->
        if (targets.isNotEmpty()) {
            vtBatchJob?.cancel()
            vtBatchJob = scope.launch {
                try {
                    val total = targets.size
                    targets.forEachIndexed { idx, target ->
                        if (!isActive) return@launch
                        vtScanningKeys.add(target.key)
                        vtBatchProgress = "Scanning ${idx + 1}/$total · ${target.label}"
                        try {
                            val result = VtEngine.scanApp(
                                context = context,
                                app = target,
                                enforceRateSpacing = total > 1,
                            ) { waitNote ->
                                vtBatchProgress = "${idx + 1}/$total · $waitNote"
                                vtActiveNotes = vtActiveNotes + (target.key to waitNote)
                            }
                            vtReports = VtCacheStore.saveReport(context, result)
                            if (result.status == VtStatus.UNAVAILABLE && result.errorNote?.contains("Offline") == true) {
                                vtBatchProgress = result.errorNote
                                return@launch
                            }
                        } finally {
                            vtScanningKeys.remove(target.key)
                            vtActiveNotes = vtActiveNotes - target.key
                        }
                    }
                    vtBatchProgress = "Finished checking $total app${if (total == 1) "" else "s"}."
                } catch (_: kotlinx.coroutines.CancellationException) {
                    vtBatchProgress = "Batch scan cancelled."
                } finally {
                    vtBatchJob = null
                }
            }
        }
    }

    BackHandler(enabled = !analyticsOpen && !vtScannerOpen && (searchActive || selectionMode)) {
        if (searchActive) {
            search = ""
            searchActive = false
        } else {
            selectionMode = false
            selectedKeys.clear()
        }
    }

    LaunchedEffect(sort, filter, homeProfiles, homeSources, homePurposes) {
        prefs.edit()
            .putString("sort", sort.name)
            .putString("filter", filter.name)
            .putStringSet("home_profiles", homeProfiles.map { it.name }.toSet())
            .putStringSet("home_sources", homeSources.toSet())
            .putStringSet("home_purposes", homePurposes.toSet())
            .apply()
    }

    LaunchedEffect(sort, filter, homeProfiles, homeSources, homePurposes, search) {
        appListState.scrollToItem(0)
    }

    LaunchedEffect(refreshKey) {
        if (inventory.apps.isEmpty()) loading = true else refreshing = true
        try {
            val freshInventory = withContext(Dispatchers.IO) { AppRepository.load(context) }
            inventory = freshInventory
            manualSources = readManualSources(prefs)
            manualPurposes = readManualPurposes(prefs)
            detailsApp = detailsApp?.let { open -> freshInventory.apps.firstOrNull { it.key == open.key } }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            snackbars.showSnackbar("Could not refresh the app list. Try again.")
        } finally {
            loading = false
            refreshing = false
        }
    }
    LaunchedEffect(resumeRevision) {
        if (resumeRevision > 0) {
            delay(350)
            refreshKey++
        }
    }
    val usagePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refreshKey++
    }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) { writeInventory(context, uri, inventory.apps, "csv") }
            snackbars.showSnackbar(if (result) "CSV inventory saved" else "Could not write the CSV file")
        }
    }
    val jsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) { writeInventory(context, uri, inventory.apps, "json") }
            snackbars.showSnackbar(if (result) "JSON inventory saved" else "Could not write the JSON file")
        }
    }

    val duplicateCounts = remember(inventory.apps) {
        inventory.apps.groupBy { it.packageName }.mapValues { (_, rows) -> rows.map { it.profileId }.distinct().size }
    }
    val personalInstallersByPkg = remember(inventory.apps) {
        buildPersonalInstallerMap(inventory.apps)
    }
    val sourceOptions = remember(inventory.apps, manualSources) {
        resolveSourceOptions(inventory.apps, manualSources)
    }
    val purposeOptions = remember(inventory.apps, manualPurposes) {
        resolvePurposeOptions(inventory.apps, manualPurposes)
    }
    LaunchedEffect(loading, sourceOptions) {
        if (!loading && inventory.apps.isNotEmpty()) {
            val validIds = sourceOptions.mapTo(HashSet()) { it.id }
            if (homeSources.any { it !in validIds }) {
                homeSources = homeSources.intersect(validIds)
            }
        }
    }
    LaunchedEffect(loading, purposeOptions) {
        if (!loading && inventory.apps.isNotEmpty()) {
            val validKeys = purposeOptions.mapTo(HashSet()) { it.key }
            if (homePurposes.any { it !in validKeys }) {
                homePurposes = homePurposes.intersect(validKeys)
            }
        }
    }
    val now = System.currentTimeMillis()
    val filteredApps = remember(
        inventory.apps,
        inventory.usageAccess,
        duplicateCounts,
        homeProfiles,
        homeSources,
        homePurposes,
        manualSources,
        manualPurposes,
        personalInstallersByPkg,
        search,
        filter,
        sort,
    ) {
        inventory.apps.asSequence()
            .filter { app ->
                matchesClassificationFilters(
                    app = app,
                    duplicateCount = duplicateCounts[app.packageName] ?: 1,
                    selectedProfiles = homeProfiles,
                    selectedSourceIds = homeSources,
                    selectedPurposeKeys = homePurposes,
                    manualSources = manualSources,
                    manualPurposes = manualPurposes,
                    personalInstallersByPkg = personalInstallersByPkg,
                )
            }
            .filter { search.isBlank() || it.label.contains(search, true) || it.packageName.contains(search, true) }
            .filter { app ->
                when (filter) {
                    AppFilter.ALL -> true
                    AppFilter.USER -> !app.isSystem
                    AppFilter.SYSTEM -> app.isSystem
                    AppFilter.LARGE -> (app.storage.total ?: -1L) >= 100_000_000L
                    AppFilter.RECENT_INSTALL -> app.installedAt?.let { now - it <= TimeUnit.DAYS.toMillis(30) } == true
                    AppFilter.RECENT_UPDATE -> app.updatedAt?.let { now - it <= TimeUnit.DAYS.toMillis(30) } == true
                    AppFilter.NEVER_USED -> isUnused(app, inventory.usageAccess, now)
                    AppFilter.SENSITIVE -> app.permissions?.any { it.granted && it.name in SENSITIVE_PERMISSIONS } == true
                    AppFilter.DUPLICATES -> (duplicateCounts[app.packageName] ?: 0) > 1
                }
            }
            .toList()
            .sortedWith(sortComparator(sort))
    }
    val headerSummary = remember(filteredApps) { computeStorageSummary(filteredApps) }
    val headerStatsLabel = remember(headerSummary) { formatStatsCapsule(headerSummary) }
    val selectedApps = remember(inventory.apps, selectedKeys.size) { inventory.apps.filter { it.key in selectedKeys } }

    val copyPackages: (List<ManagedApp>) -> Unit = { list ->
        val text = list.joinToString("\n") { it.packageName }
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("Package names", text))
        scope.launch { snackbars.showSnackbar("Copied ${list.size} package name${if (list.size == 1) "" else "s"}") }
    }
    val shareDetails: (List<ManagedApp>) -> Unit = { list ->
        val text = list.joinToString("\n\n") { appSummary(it, duplicateCounts[ it.packageName ] ?: 1) }
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        runCatching { context.startActivity(Intent.createChooser(intent, "Share app details")) }
    }

    val dayKey = remember { java.time.LocalDate.now().toEpochDay() }
    val resolvedBackground = if (AppSettings.randomBackground.value) {
        remember(AppSettings.randomInterval.value, dayKey) {
            val seed = when (AppSettings.randomInterval.value) {
                RandomInterval.ON_LAUNCH -> System.nanoTime()
                RandomInterval.DAILY -> dayKey
                RandomInterval.EVERY_3_DAYS -> dayKey / 3
            }
            randomBackgroundFor(AppSettings.randomInterval.value, seed)
        }
    } else {
        AppSettings.background.value
    }

    Box(Modifier.fillMaxSize().background(Page)) {
        Canvas(Modifier.fillMaxSize()) {
            if (IsAmoled) {
                drawRect(Color.Black, size = Size(size.width, size.height))
            } else if (AppSettings.darkMode.value) {
                drawRect(AppSettings.theme.value.darkPage, size = Size(size.width, size.height))
            } else {
                val backgroundColors = listOf(Page, Color(0xFFE7F0F6), AppSettings.theme.value.lightPage)
                drawRect(Brush.linearGradient(backgroundColors, Offset.Zero, Offset(size.width, size.height)), size = Size(size.width, size.height))
            }
        }
        val blurRadius = AppSettings.backgroundBlur.floatValue
        val bgModifier = if (Build.VERSION.SDK_INT >= 31 && blurRadius > 0.5f) {
            Modifier.blur(blurRadius.dp)
        } else Modifier
        AnimatedBackgroundLayer(
            type = resolvedBackground,
            accent = Green,
            secondaryAccent = SecondaryAccent,
            isDark = IsDarkAppearance,
            isAmoled = IsAmoled,
            enableParallax = AppSettings.parallax.value,
            modifier = bgModifier,
        )

        if (analyticsOpen) {
            StorageAnalyticsScreen(
                inventory = inventory,
                duplicateCounts = duplicateCounts,
                manualSources = manualSources,
                manualPurposes = manualPurposes,
                refreshing = refreshing,
                sky = sky,
                onBack = { analyticsOpen = false },
                onAppClick = { detailsApp = it },
                onRequestUsageAccess = { usagePermissionLauncher.launch(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
            )
        } else if (vtScannerOpen) {
            VtSecurityScreen(
                inventory = inventory,
                duplicateCounts = duplicateCounts,
                manualSources = manualSources,
                manualPurposes = manualPurposes,
                personalInstallersByPkg = personalInstallersByPkg,
                reports = vtReports,
                scanningKeys = vtScanningKeys.toSet(),
                batchRunning = vtBatchJob != null,
                batchProgressText = vtBatchProgress,
                sky = sky,
                onBack = { vtScannerOpen = false },
                onAppClick = { detailsApp = it },
                onScanApps = runBatchVtScan,
                onCancelBatch = { vtBatchJob?.cancel() },
                onOpenSettings = { settingsOpen = true },
            )
        } else {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                val searchFocus = remember { FocusRequester() }
                LaunchedEffect(searchActive) {
                    if (searchActive) runCatching { searchFocus.requestFocus() }
                }
                val headerHeight = 44.dp
                // 3 independent header controls: SEARCH CAPSULE (flex) | STATISTICS CAPSULE (priority width) | SETTINGS BUBBLE
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 1. Search capsule (flexible width; compresses cleanly when needed)
                    GlassSurface(
                        sky = sky,
                        modifier = Modifier
                            .weight(1f)
                            .height(headerHeight)
                            .then(
                                if (!searchActive && search.isEmpty()) Modifier.jellyBounce(scaleDown = 0.97f) { searchActive = true }
                                else Modifier
                            ),
                        shape = RoundedCornerShape(22.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("⌕", color = Green, fontSize = 18.sp)
                            Spacer(Modifier.width(6.dp))
                            if (!searchActive && search.isEmpty()) {
                                Text(
                                    "Search",
                                    color = Muted,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                BasicTextField(
                                    value = search,
                                    onValueChange = { search = it },
                                    modifier = Modifier.weight(1f).focusRequester(searchFocus),
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink, fontSize = 13.sp),
                                    cursorBrush = SolidColor(Green),
                                    decorationBox = { inner ->
                                        Box(contentAlignment = Alignment.CenterStart) {
                                            if (search.isEmpty()) Text("Search", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            inner()
                                        }
                                    },
                                )
                                Box(
                                    Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .jellyBounce(scaleDown = 0.85f) {
                                            if (search.isNotEmpty()) search = "" else searchActive = false
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("×", color = Muted, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    // 2. Statistics capsule (priority width over Search, exact "141 · 12.5 GB" format)
                    GlassSurface(
                        sky = sky,
                        modifier = Modifier
                            .height(headerHeight)
                            .wrapContentWidth(unbounded = false)
                            .jellyBounce(scaleDown = 0.94f) { analyticsOpen = true },
                        shape = RoundedCornerShape(22.dp),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxHeight().padding(horizontal = 13.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = headerStatsLabel,
                                color = Green,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    // 3. Settings bubble (circular icon-only)
                    GlassSurface(
                        sky = sky,
                        modifier = Modifier
                            .size(headerHeight)
                            .jellyBounce(scaleDown = 0.90f) { settingsOpen = true },
                        shape = CircleShapeAsRounded,
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("⚙", color = Green, fontSize = 19.sp)
                        }
                    }
                }

                // Filter & Sort Strip: Profile, Source, Purpose (all matching capsules), unified Filter & Sort, Select, Reset
                val filterHeight = 36.dp
                val filterShape = RoundedCornerShape(14.dp)
                val anyFilterActive = homeProfiles.isNotEmpty() || homeSources.isNotEmpty() || homePurposes.isNotEmpty() || filter != AppFilter.ALL || search.isNotEmpty()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 8.dp, bottom = 6.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // A. Profile
                    Box {
                        CompactFilterChip(
                            icon = "☷",
                            label = if (homeProfiles.isEmpty()) "Profile" else "Profile · ${homeProfiles.size}",
                            active = homeProfiles.isNotEmpty(),
                            sky = sky,
                            height = filterHeight,
                            shape = filterShape,
                        ) { profileMenu = true }
                        GlassDropdownMenu(expanded = profileMenu, onDismissRequest = { profileMenu = false }) {
                            MultiSelectDropdownHeader("PROFILE", homeProfiles.isNotEmpty()) {
                                homeProfiles = emptySet()
                            }
                            AnalyticsProfileFilter.entries.forEach { option ->
                                val checked = option in homeProfiles
                                GlassDropdownItem(label = option.label, selected = checked, multiSelect = true) {
                                    homeProfiles = if (checked) homeProfiles - option else homeProfiles + option
                                }
                            }
                        }
                    }

                    // B. Source (Play Store, Unknown, + dynamic custom domain groups)
                    Box {
                        CompactFilterChip(
                            icon = "⇩",
                            label = if (homeSources.isEmpty()) "Source" else "Source · ${homeSources.size}",
                            active = homeSources.isNotEmpty(),
                            sky = sky,
                            height = filterHeight,
                            shape = filterShape,
                        ) { sourceMenu = true }
                        GlassDropdownMenu(expanded = sourceMenu, onDismissRequest = { sourceMenu = false }) {
                            MultiSelectDropdownHeader("SOURCE", homeSources.isNotEmpty()) {
                                homeSources = emptySet()
                            }
                            sourceOptions.forEach { option ->
                                val checked = option.id in homeSources
                                GlassDropdownItem(label = option.label, selected = checked, multiSelect = true) {
                                    homeSources = if (checked) homeSources - option.id else homeSources + option.id
                                }
                            }
                        }
                    }

                    // C. Purpose (matching Profile & Source capsules identically)
                    Box {
                        CompactFilterChip(
                            icon = "◈",
                            label = if (homePurposes.isEmpty()) "Purpose" else "Purpose · ${homePurposes.size}",
                            active = homePurposes.isNotEmpty(),
                            sky = sky,
                            height = filterHeight,
                            shape = filterShape,
                        ) { purposeMenu = true }
                        GlassDropdownMenu(expanded = purposeMenu, onDismissRequest = { purposeMenu = false }) {
                            MultiSelectDropdownHeader("PURPOSE", homePurposes.isNotEmpty()) {
                                homePurposes = emptySet()
                            }
                            if (purposeOptions.isEmpty()) {
                                Text(
                                    "Assign a purpose in any app's details (ⓘ) to group apps here.",
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    color = Muted,
                                    fontSize = 11.sp,
                                )
                            } else {
                                purposeOptions.forEach { purpose ->
                                    val checked = purpose.key in homePurposes
                                    GlassDropdownItem(label = purpose.label, selected = checked, multiSelect = true) {
                                        homePurposes = if (checked) homePurposes - purpose.key else homePurposes + purpose.key
                                    }
                                }
                            }
                        }
                    }

                    // Unified Filter & Sort button (replaces separate More and Sorting By buttons)
                    CompactFilterChip(
                        icon = "⇅",
                        label = if (filter == AppFilter.ALL && sort == AppSort.NAME) "Filter & Sort" else "Filter & Sort · ●",
                        active = filter != AppFilter.ALL || sort != AppSort.NAME,
                        sky = sky,
                        height = filterHeight,
                        shape = filterShape,
                    ) { filterSortOpen = true }

                    // Select toggle (matching height/radius)
                    CompactFilterChip(
                        icon = if (selectionMode) "✓" else "☐",
                        label = if (selectionMode) "Done" else "Select",
                        active = selectionMode,
                        sky = sky,
                        height = filterHeight,
                        shape = filterShape,
                    ) {
                        selectionMode = !selectionMode
                        if (!selectionMode) selectedKeys.clear()
                    }

                    val flaggedCount = remember(vtReports) {
                        vtReports.values.count { it.status == VtStatus.MALICIOUS || it.status == VtStatus.SUSPICIOUS }
                    }
                    CompactFilterChip(
                        icon = "◈",
                        label = if (flaggedCount > 0) "Security · $flaggedCount" else "Security",
                        active = flaggedCount > 0,
                        sky = sky,
                        height = filterHeight,
                        shape = filterShape,
                    ) {
                        vtScannerOpen = true
                    }

                    if (anyFilterActive) {
                        CompactFilterChip(
                            icon = "×",
                            label = null,
                            active = true,
                            sky = sky,
                            height = filterHeight,
                            shape = filterShape,
                        ) {
                            homeProfiles = emptySet()
                            homeSources = emptySet()
                            homePurposes = emptySet()
                            filter = AppFilter.ALL
                            search = ""
                        }
                    }
                }

            if (refreshing) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    color = Green,
                )
            }

            when {
                loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Green) }
                filteredApps.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (filter == AppFilter.NEVER_USED && !inventory.usageAccess) "Usage access is needed for this filter."
                            else "No apps match these filters.",
                            color = Muted,
                            fontSize = 14.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = {
                            search = ""
                            filter = AppFilter.ALL
                            homeProfiles = emptySet()
                            homeSources = emptySet()
                            homePurposes = emptySet()
                        }) { Text("Clear filters") }
                    }
                }
                else -> {
                    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    LazyColumn(
                        state = appListState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 14.dp + navBottom),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredApps, key = { it.key }, contentType = { "app-row" }) { app ->
                            AppCard(
                                app = app,
                                duplicateCount = duplicateCounts[app.packageName] ?: 1,
                                neverUsed = isUnused(app, inventory.usageAccess, now),
                                selected = app.key in selectedKeys,
                                selectionMode = selectionMode,
                                sky = sky,
                                onClick = {
                                    if (selectionMode) toggleKey(selectedKeys, app.key) else launchApp(context, app)
                                },
                                onInfo = { detailsApp = app },
                                onSelect = { toggleKey(selectedKeys, app.key) },
                            )
                        }
                    }
                }
            }

            if (selectionMode && selectedApps.isNotEmpty()) {
                GlassSurface(sky, Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 6.dp), RoundedCornerShape(23.dp)) {
                    Column(Modifier.padding(10.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, bottom = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${selectedApps.size} selected", color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(
                                if (filteredApps.all { it.key in selectedKeys }) "Clear" else "Select all (${filteredApps.size})",
                                color = Green,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable {
                                    if (filteredApps.all { it.key in selectedKeys }) selectedKeys.clear()
                                    else filteredApps.forEach { if (it.key !in selectedKeys) selectedKeys.add(it.key) }
                                }.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            SelectionAction("Scan", sky) {
                                val targets = selectedApps.toList()
                                selectionMode = false
                                selectedKeys.clear()
                                vtScannerOpen = true
                                runBatchVtScan(targets)
                            }
                            SelectionAction("Review", sky) { reviewSelection = true }
                            SelectionAction("Compare", sky, enabled = selectedApps.size == 2) { compareApps = selectedApps }
                            SelectionAction("Copy", sky) {
                                val text = formatAppListLines(selectedApps, manualSources)
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                clipboard.setPrimaryClip(ClipData.newPlainText("App list", text))
                                scope.launch { snackbars.showSnackbar("Copied ${selectedApps.size} app${if (selectedApps.size == 1) "" else "s"} to clipboard") }
                            }
                        }
                    }
                }
            }
            }
        }

        SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp))
    }

    detailsApp?.let { app ->
        val copies = inventory.apps.filter { it.packageName == app.packageName }
        val currentPurpose = resolveAppPurposeLabel(app, manualPurposes)
        val currentSourceUrl = manualSources[app.key] ?: manualSources[app.packageName]
        val resolvedSource = resolveAppSource(app, manualSources, personalInstallersByPkg)
        val existingPurposes = purposeOptions.map { it.label }
        AppDetailsDialog(
            app = app,
            duplicateCount = duplicateCounts[app.packageName] ?: 1,
            otherCopies = copies.filter { it.key != app.key },
            currentPurpose = currentPurpose,
            currentSourceUrl = currentSourceUrl,
            resolvedSourceLabel = resolvedSource.label,
            existingPurposes = existingPurposes,
            onSavePurpose = { rawPurpose ->
                val trimmed = rawPurpose.trim()
                val editor = prefs.edit().remove("app_purpose_${app.packageName}")
                if (trimmed.isEmpty()) editor.remove("app_purpose_${app.key}")
                else editor.putString("app_purpose_${app.key}", trimmed)
                editor.apply()
                manualPurposes = readManualPurposes(prefs)
            },
            onSaveSourceUrl = { normalizedOrEmpty ->
                val editor = prefs.edit().remove("app_source_${app.packageName}")
                if (normalizedOrEmpty.isEmpty()) editor.remove("app_source_${app.key}")
                else editor.putString("app_source_${app.key}", normalizedOrEmpty)
                editor.apply()
                manualSources = readManualSources(prefs)
            },
            onDismiss = { detailsApp = null },
            onInfo = { openAppInfo(context, app, snackbars, scope) },
            onCopy = { copyPackages(listOf(app)) },
            onShare = { shareDetails(listOf(app)) },
            onStore = { openStore(context, app, currentSourceUrl) },
            onShareApk = { shareApk(context, app, scope, snackbars) },
            onCompareCopies = if (copies.size >= 2) ({ detailsApp = null; compareApps = copies.take(2) }) else null,
            vtReport = vtReports[app.key],
            vtScanning = app.key in vtScanningKeys,
            vtScanNote = vtActiveNotes[app.key],
            onScanVirusTotal = { runSingleVtScan(app) },
            onUploadVirusTotalApk = { fp -> runUploadApkVt(app, fp) },
            onOpenVtSettings = {
                detailsApp = null
                settingsOpen = true
            },
            sky = sky,
        )
    }
    if (filterSortOpen) {
        FilterSortDialog(
            sort = sort,
            filter = filter,
            usageAccess = inventory.usageAccess,
            sky = sky,
            onSortSelected = { sort = it },
            onFilterSelected = { option ->
                if (option == AppFilter.NEVER_USED && !inventory.usageAccess) {
                    scope.launch { snackbars.showSnackbar("Enable Usage access to filter by app activity") }
                } else {
                    filter = option
                }
            },
            onReset = {
                sort = AppSort.NAME
                filter = AppFilter.ALL
            },
            onDismiss = { filterSortOpen = false },
        )
    }
    if (reviewSelection) {
        BatchReviewDialog(
            apps = selectedApps,
            sky = sky,
            onDismiss = { reviewSelection = false },
            onInfo = { openAppInfo(context, it, snackbars, scope) },
            onRemove = { toggleKey(selectedKeys, it.key) },
        )
    }
    compareApps?.let { apps ->
        if (apps.size == 2) CompareDialog(apps[0], apps[1], sky) { compareApps = null }
        else compareApps = null
    }
    if (settingsOpen) {
        SettingsDialog(
            sky = sky,
            inventory = inventory,
            onRefresh = { refreshKey++ },
            onExportCsv = { csvLauncher.launch("pocket-app-inventory.csv") },
            onExportJson = { jsonLauncher.launch("pocket-app-inventory.json") },
            onExportNameList = {
                val lines = formatAppListLines(filteredApps, manualSources)
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard.setPrimaryClip(ClipData.newPlainText("App list", lines))
                val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, lines)
                runCatching { context.startActivity(Intent.createChooser(intent, "Share app list (${filteredApps.size})")) }
                scope.launch { snackbars.showSnackbar("Copied ${filteredApps.size} apps to clipboard") }
            },
            onRequestUsageAccess = { usagePermissionLauncher.launch(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
            onOpenVtScanner = { vtScannerOpen = true },
            onVirusTotalConfigChanged = { VtScheduler.sync(context) },
            onDismiss = { settingsOpen = false },
            onSettingChanged = {
                persistSettings(context)
                (context as? MainActivity)?.applySystemBarTheme()
            },
            onRefreshRateChanged = { rate ->
                AppSettings.refreshRate.intValue = rate
                AppSettings.refreshRateUserSet.value = true
                persistSettings(context)
                (context as? MainActivity)?.applyPreferredRefreshRate(rate)
            },
        )
    }
}

internal fun colorToHex(color: Color): String {
    val argb = android.graphics.Color.argb(
        (color.alpha * 255).roundToInt(),
        (color.red * 255).roundToInt(),
        (color.green * 255).roundToInt(),
        (color.blue * 255).roundToInt(),
    )
    return String.format(Locale.ROOT, "#%08X", argb)
}

private fun persistSettings(context: Context) {
    AppearanceStore.save(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
}

@Composable
private fun SettingsDialog(
    sky: Unit,
    inventory: AppInventory,
    onRefresh: () -> Unit,
    onExportCsv: () -> Unit,
    onExportJson: () -> Unit,
    onExportNameList: () -> Unit,
    onRequestUsageAccess: () -> Unit,
    onOpenVtScanner: () -> Unit,
    onVirusTotalConfigChanged: () -> Unit,
    onDismiss: () -> Unit,
    onSettingChanged: () -> Unit,
    onRefreshRateChanged: (Int) -> Unit,
) {
    val context = LocalContext.current
    var themeMenu by remember { mutableStateOf(false) }
    var bgMenu by remember { mutableStateOf(false) }
    var savePresetOpen by remember { mutableStateOf(false) }
    var aboutOpen by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    val preferences = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    var presets by remember { mutableStateOf(AppearanceStore.loadPresets(preferences)) }
    val display = remember {
        if (Build.VERSION.SDK_INT >= 30) (context as? Activity)?.display
        else @Suppress("DEPRECATION") (context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay
    }
    val supportedRates = remember(display) {
        display?.supportedModes.orEmpty().map { it.refreshRate.roundToInt() }.toSet()
    }
    val activeRate = remember(display, AppSettings.refreshRate.intValue) {
        display?.mode?.refreshRate?.roundToInt()
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ApplyDialogDim()
        GlassSurface(sky, Modifier.fillMaxWidth(0.94f).heightIn(max = 760.dp), RoundedCornerShape(26.dp), surfaceColor = ModalBackground) {
            Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Settings & actions", color = Ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("Pocket App Manager configuration", color = Muted, fontSize = 11.sp)
                    }
                    Text("×", Modifier.clickable(onClick = onDismiss).padding(5.dp), color = Muted, fontSize = 22.sp)
                }
                Spacer(Modifier.height(14.dp))

                // Actions and inventory info
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(ModalInsetFill)
                        .border(0.75.dp, ModalInsetBorder, RoundedCornerShape(18.dp)),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            "${inventory.apps.size} installed launcher apps · ${inventory.profiles.size} profile${if (inventory.profiles.size == 1) "" else "s"}",
                            color = Ink,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                        )
                        Text(
                            "Only launcher apps are listed. Usage history is limited to what Android retains.",
                            color = Muted,
                            fontSize = 10.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onRefresh,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            ) {
                                Text("↻ Refresh", fontSize = 11.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { aboutOpen = true },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            ) {
                                Text("About", fontSize = 11.sp, maxLines = 1)
                            }
                        }
                        if (!inventory.usageAccess) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = onRequestUsageAccess,
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text("Allow Usage access (size & activity stats) ›", fontSize = 11.sp, color = Green)
                            }
                        }
                    }
                }
                VtSettingsSection(
                    sky = sky,
                    onOpenScanner = {
                        onDismiss()
                        onOpenVtScanner()
                    },
                    onConfigChanged = onVirusTotalConfigChanged,
                )
                Spacer(Modifier.height(14.dp))

                SettingsSwitchRow("Dark mode", "Use a darker background and surfaces", AppSettings.darkMode.value) {
                    AppSettings.darkMode.value = it
                    if (!it && AppSettings.theme.value == AppTheme.AMOLED) AppSettings.theme.value = AppTheme.MORPHE
                    onSettingChanged()
                }
                if (IsDarkAppearance) {
                    Spacer(Modifier.height(8.dp))
                    SettingsSwitchRow("Pure black", "Force true black on dark themes (OLED battery saving)", AppSettings.pureBlack.value) {
                        AppSettings.pureBlack.value = it
                        onSettingChanged()
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box {
                    OutlinedButton(onClick = { themeMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Box(Modifier.size(14.dp).background(if (IsDarkAppearance) AppSettings.theme.value.darkAccent else AppSettings.theme.value.lightAccent, CircleShape))
                        Spacer(Modifier.width(8.dp))
                        Text("Color theme · ${AppSettings.theme.value.label}", modifier = Modifier.weight(1f), color = Ink)
                        Text("▾", color = Muted)
                    }
                    GlassDropdownMenu(expanded = themeMenu, onDismissRequest = { themeMenu = false }) {
                        AppTheme.entries.forEach { theme ->
                            GlassDropdownItem(
                                label = theme.label,
                                selected = AppSettings.theme.value == theme,
                                leadingDot = if (IsDarkAppearance) theme.darkAccent else theme.lightAccent,
                            ) {
                                val previousTheme = AppSettings.theme.value
                                AppSettings.theme.value = theme
                                if (theme == AppTheme.AMOLED) AppSettings.darkMode.value = true
                                else if (previousTheme == AppTheme.AMOLED) AppSettings.darkMode.value = false
                                onSettingChanged()
                                themeMenu = false
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Accent color override", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("Optional custom accent on top of any theme (including AMOLED).", color = Muted, fontSize = 10.sp)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val isDefaultAccent = AppSettings.customAccent.value == null
                    Box(
                        Modifier.size(30.dp)
                            .clip(CircleShape)
                            .background(if (isDefaultAccent) Green.copy(alpha = 0.22f) else Color.Transparent)
                            .border(if (isDefaultAccent) 2.dp else 1.dp, if (isDefaultAccent) Green else Muted.copy(alpha = 0.5f), CircleShape)
                            .clickable {
                                AppSettings.customAccent.value = null
                                onSettingChanged()
                            },
                        contentAlignment = Alignment.Center,
                    ) { Text("×", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    ACCENT_PRESETS.forEach { preset ->
                        val isSelected = AppSettings.customAccent.value == preset
                        Box(
                            Modifier.size(30.dp)
                                .clip(CircleShape)
                                .background(preset)
                                .border(if (isSelected) 2.5.dp else 1.dp, if (isSelected) Color.White else Color.White.copy(alpha = 0.25f), CircleShape)
                                .clickable {
                                    AppSettings.customAccent.value = preset
                                    onSettingChanged()
                                }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box {
                    OutlinedButton(onClick = { bgMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Background · ${AppSettings.background.value.label}", modifier = Modifier.weight(1f), color = Ink)
                        Text("▾", color = Muted)
                    }
                    GlassDropdownMenu(expanded = bgMenu, onDismissRequest = { bgMenu = false }) {
                        BackgroundType.entries.forEach { bg ->
                            GlassDropdownItem(label = bg.label, selected = AppSettings.background.value == bg) {
                                AppSettings.background.value = bg
                                onSettingChanged()
                                bgMenu = false
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                SettingsSwitchRow("Shuffle background", "Pick a random animated background automatically", AppSettings.randomBackground.value) {
                    AppSettings.randomBackground.value = it
                    onSettingChanged()
                }
                if (AppSettings.randomBackground.value) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RandomInterval.entries.forEach { interval ->
                            FilterChip(
                                selected = AppSettings.randomInterval.value == interval,
                                onClick = {
                                    AppSettings.randomInterval.value = interval
                                    onSettingChanged()
                                },
                                label = { Text(interval.label, fontSize = 10.sp) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                SettingsSwitchRow("Motion parallax", "Subtle tilt depth on animated backgrounds", AppSettings.parallax.value) {
                    AppSettings.parallax.value = it
                    onSettingChanged()
                }
                Spacer(Modifier.height(8.dp))
                SettingsSwitchRow("Liquid Glass style", "Translucent tinted surfaces and specular edge highlights", AppSettings.liquidGlass.value) {
                    AppSettings.liquidGlass.value = it
                    onSettingChanged()
                }
                if (AppSettings.liquidGlass.value) {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Liquid glass tuning", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(
                            "Reset",
                            color = Muted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable {
                                AppSettings.glassTransparency.floatValue = 0.50f
                                AppSettings.backgroundBlur.floatValue = 0f
                                AppSettings.glassDepth.floatValue = 12f
                                AppSettings.glassReflection.floatValue = 0.60f
                                AppSettings.edgeBrightness.floatValue = 0.70f
                                AppSettings.glassTint.floatValue = 0.35f
                                onSettingChanged()
                            }.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // Live mini preview showing stars/accent backdrop behind a live GlassSurface
                    val previewBlur = AppSettings.backgroundBlur.floatValue
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(92.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Page)
                            .border(0.75.dp, Outline.copy(alpha = 0.35f), RoundedCornerShape(18.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val accentColor = Green
                        val secColor = SecondaryAccent
                        val darkPreview = IsDarkAppearance
                        val previewBackdropMod = if (Build.VERSION.SDK_INT >= 31 && previewBlur > 0.5f) {
                            Modifier.matchParentSize().blur(previewBlur.dp)
                        } else Modifier.matchParentSize()
                        Canvas(previewBackdropMod) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    listOf(accentColor.copy(alpha = 0.45f), Color.Transparent),
                                    center = Offset(size.width * 0.25f, size.height * 0.35f),
                                    radius = size.width * 0.45f,
                                ),
                                radius = size.width * 0.45f,
                                center = Offset(size.width * 0.25f, size.height * 0.35f),
                            )
                            drawCircle(
                                brush = Brush.radialGradient(
                                    listOf(secColor.copy(alpha = 0.38f), Color.Transparent),
                                    center = Offset(size.width * 0.80f, size.height * 0.70f),
                                    radius = size.width * 0.40f,
                                ),
                                radius = size.width * 0.40f,
                                center = Offset(size.width * 0.80f, size.height * 0.70f),
                            )
                            val dotColor = if (darkPreview) Color.White else Color(0xFF1A2530)
                            listOf(
                                Offset(0.12f, 0.22f) to 2.2f,
                                Offset(0.28f, 0.72f) to 1.6f,
                                Offset(0.45f, 0.18f) to 2.0f,
                                Offset(0.64f, 0.80f) to 2.4f,
                                Offset(0.86f, 0.28f) to 1.8f,
                                Offset(0.92f, 0.68f) to 2.1f,
                                Offset(0.18f, 0.52f) to 1.4f,
                                Offset(0.72f, 0.40f) to 1.6f,
                            ).forEach { (pos, r) ->
                                drawCircle(dotColor.copy(alpha = 0.85f), radius = r * density, center = Offset(size.width * pos.x, size.height * pos.y))
                            }
                        }
                        GlassSurface(sky, Modifier.fillMaxWidth(0.84f), RoundedCornerShape(16.dp)) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(Green.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                                    Text("◇", color = Green, fontSize = 14.sp)
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("Liquid Glass Preview", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Live card depth, tint & sheen", color = Muted, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassQuality.entries.forEach { quality ->
                            FilterChip(
                                selected = AppSettings.glassQuality.value == quality,
                                onClick = {
                                    quality.applyToSettings()
                                    onSettingChanged()
                                },
                                label = { Text(quality.label, fontSize = 10.sp) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Text(
                        "Heavy blurs the animated backdrop and thickens the lens rims. Drop to Balanced if scrolling feels warm.",
                        color = Muted,
                        fontSize = 9.sp,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                    )
                    SettingsSliderRow(
                        title = "Transparency",
                        valueLabel = "${(AppSettings.glassTransparency.floatValue * 100).roundToInt()}%",
                        value = AppSettings.glassTransparency.floatValue,
                        range = 0.05f..0.90f,
                    ) {
                        AppSettings.glassTransparency.floatValue = it
                        onSettingChanged()
                    }
                    SettingsSliderRow(
                        title = "Background Blur",
                        valueLabel = "${AppSettings.backgroundBlur.floatValue.roundToInt()} dp",
                        value = AppSettings.backgroundBlur.floatValue,
                        range = 0f..24f,
                    ) {
                        AppSettings.backgroundBlur.floatValue = it
                        onSettingChanged()
                    }
                    SettingsSliderRow(
                        title = "Depth (Float)",
                        valueLabel = "${AppSettings.glassDepth.floatValue.roundToInt()} dp",
                        value = AppSettings.glassDepth.floatValue,
                        range = 0f..28f,
                    ) {
                        AppSettings.glassDepth.floatValue = it
                        onSettingChanged()
                    }
                    SettingsSliderRow(
                        title = "Reflection (Gloss)",
                        valueLabel = "${(AppSettings.glassReflection.floatValue * 100).roundToInt()}%",
                        value = AppSettings.glassReflection.floatValue,
                        range = 0f..1f,
                    ) {
                        AppSettings.glassReflection.floatValue = it
                        onSettingChanged()
                    }
                    SettingsSliderRow(
                        title = "Edge Brightness",
                        valueLabel = "${(AppSettings.edgeBrightness.floatValue * 100).roundToInt()}%",
                        value = AppSettings.edgeBrightness.floatValue,
                        range = 0f..1f,
                    ) {
                        AppSettings.edgeBrightness.floatValue = it
                        onSettingChanged()
                    }
                    SettingsSliderRow(
                        title = "Glass Tint",
                        valueLabel = "${(AppSettings.glassTint.floatValue * 100).roundToInt()}%",
                        value = AppSettings.glassTint.floatValue,
                        range = 0f..1f,
                    ) {
                        AppSettings.glassTint.floatValue = it
                        onSettingChanged()
                    }
                }
                Spacer(Modifier.height(8.dp))
                SettingsSwitchRow("Card & panel outlines", "Crisp hairline borders around glass surfaces", AppSettings.outlines.value) {
                    AppSettings.outlines.value = it
                    onSettingChanged()
                }
                Spacer(Modifier.height(10.dp))
                SettingsSliderRow(
                    title = "Text size",
                    valueLabel = "${(AppSettings.uiScale.floatValue * 100).roundToInt()}%",
                    value = AppSettings.uiScale.floatValue,
                    range = 0.85f..1.15f,
                ) {
                    AppSettings.uiScale.floatValue = it
                    onSettingChanged()
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Saved looks", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("Theme, glass and background captured together.", color = Muted, fontSize = 10.sp)
                    }
                    Text(
                        "Save current",
                        color = Green,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            presetName = ""
                            savePresetOpen = true
                        }.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
                if (presets.isEmpty()) {
                    Text("No saved looks yet.", color = Muted, fontSize = 10.sp)
                } else {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        presets.forEach { (name, preset) ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    AppearanceStore.apply(preferences, preset)
                                    presets = AppearanceStore.loadPresets(preferences)
                                    onSettingChanged()
                                },
                                label = { Text(name, fontSize = 10.sp) },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Display refresh rate", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("Requests a matching display mode at current resolution; Android has final control.", color = Muted, fontSize = 10.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(60, 90, 120).forEach { rate ->
                        FilterChip(
                            selected = AppSettings.refreshRate.intValue == rate,
                            onClick = { onRefreshRateChanged(rate) },
                            label = { Text("${rate} Hz") },
                            modifier = Modifier.weight(1f),
                            enabled = Build.VERSION.SDK_INT >= 34 || supportedRates.any { abs(it - rate) <= 1 },
                        )
                    }
                }
                Text(
                    "Active: ${activeRate?.let { "$it Hz" } ?: "—"} · Modes: ${supportedRates.sorted().joinToString(" · ") { "$it Hz" }.ifBlank { "not reported" }}",
                    Modifier.padding(top = 3.dp), color = Muted, fontSize = 9.sp,
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Done") }
            }
        }
        if (aboutOpen) {
            Dialog(onDismissRequest = { aboutOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                ApplyDialogDim()
                GlassSurface(sky, Modifier.fillMaxWidth(0.90f), RoundedCornerShape(24.dp), surfaceColor = ModalBackground) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("About", color = Ink, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                            Text("×", Modifier.clickable { aboutOpen = false }.padding(5.dp), color = Muted, fontSize = 22.sp)
                        }
                        DetailLine("App name", "Pocket App Manager")
                        DetailLine("Version", "2.1.0 (14)")
                        DetailLine("Package", context.packageName)
                        DetailLine("SDK", "Target 35 · Min 26")
                        DetailLine("Inventory", "${inventory.apps.size} apps · ${inventory.profiles.size} profile${if (inventory.profiles.size == 1) "" else "s"}")
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("GitHub", Modifier.weight(.85f), color = Muted, fontSize = 11.sp)
                            Text(
                                "github.com/Rayet63/Pocket-app-manager-",
                                Modifier.weight(1.15f).clickable {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Rayet63/Pocket-app-manager-")))
                                    }
                                },
                                color = Green,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onExportCsv,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            ) {
                                Text("⇧ CSV", fontSize = 11.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onExportJson,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            ) {
                                Text("⇧ JSON", fontSize = 11.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onExportNameList,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            ) {
                                Text("⇧ List", fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        if (savePresetOpen) {
            AlertDialog(
                onDismissRequest = { savePresetOpen = false },
                title = { Text("Save current look") },
                text = {
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        singleLine = true,
                        label = { Text("Name") },
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = presetName.isNotBlank(),
                        onClick = {
                            presets = AppearanceStore.savePreset(preferences, presetName.trim())
                            savePresetOpen = false
                            onSettingChanged()
                        },
                    ) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { savePresetOpen = false }) { Text("Cancel") }
                },
            )
        }
    }
}

@Composable
private fun SettingsSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(valueLabel, color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Green,
                activeTrackColor = Green,
                inactiveTrackColor = if (IsDarkAppearance) Color(0x33FFFFFF) else Color(0x22000000),
            ),
        )
    }
}

@Composable
private fun SettingsSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Muted, fontSize = 10.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun GlassSurface(
    sky: Unit,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(20.dp),
    surfaceColor: Color = Color.Transparent,
    elevation: Dp = 12.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val traits = LocalAppearanceTraits.current
    val liquidGlassEnabled = traits.liquidGlass
    val outlinesEnabled = traits.outlines
    val isModal = surfaceColor != Color.Transparent

    val opacity = if (liquidGlassEnabled) (1f - traits.transparency).coerceIn(0.08f, 0.96f) else 1.0f
    val tintFactor = if (liquidGlassEnabled) traits.tint.coerceIn(0f, 1f) else 0.20f
    val reflectionFactor = if (liquidGlassEnabled) traits.reflection.coerceIn(0f, 1f) else 0f
    val edgeBrightnessFactor = if (liquidGlassEnabled) traits.edgeBrightness.coerceIn(0f, 1f) else 0.50f
    val depthValue = if (liquidGlassEnabled) traits.depth.coerceIn(0f, 28f) else 0f

    val surfaceBackground = when {
        isModal && IsAmoled -> {
            val base = Color(0xFF10141C)
            Modifier.background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.08f).compositeOver(base).copy(alpha = 0.96f),
                        Green.copy(alpha = 0.10f * tintFactor + 0.02f).compositeOver(base).copy(alpha = 0.96f),
                        Color(0xFF0A0D13).copy(alpha = 0.97f),
                    )
                ),
                shape,
            )
        }
        isModal && IsDarkAppearance -> {
            val base = AppSettings.theme.value.darkPage
            Modifier.background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.09f).compositeOver(base).copy(alpha = 0.96f),
                        Green.copy(alpha = 0.11f * tintFactor + 0.02f).compositeOver(base).copy(alpha = 0.96f),
                        base.copy(alpha = 0.97f),
                    )
                ),
                shape,
            )
        }
        isModal -> {
            val base = AppSettings.theme.value.lightPage
            Modifier.background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.97f),
                        Green.copy(alpha = 0.05f * tintFactor).compositeOver(Color(0xFFF3F8F6)).copy(alpha = 0.96f),
                        Color.White.copy(alpha = 0.45f).compositeOver(base).copy(alpha = 0.97f),
                    )
                ),
                shape,
            )
        }
        IsAmoled && liquidGlassEnabled -> Modifier.background(
            Brush.linearGradient(
                colors = listOf(
                    Color(0xFF2B3544).copy(alpha = opacity * 0.90f),
                    Green.copy(alpha = 0.42f * tintFactor * opacity.coerceAtLeast(0.25f)),
                    Color(0xFF12161E).copy(alpha = opacity * 0.95f),
                ),
                start = Offset.Zero,
                end = Offset(900f, 900f),
            ),
            shape,
        )
        IsAmoled -> Modifier.background(Color(0xFF0A0A0A), shape)
        IsDarkAppearance && liquidGlassEnabled -> Modifier.background(
            Brush.linearGradient(
                colors = listOf(
                    Color(0xFF283442).copy(alpha = opacity * 0.85f),
                    Green.copy(alpha = 0.44f * tintFactor * opacity.coerceAtLeast(0.25f)),
                    AppSettings.theme.value.darkPage.copy(alpha = opacity * 0.90f),
                ),
                start = Offset.Zero,
                end = Offset(900f, 900f),
            ),
            shape,
        )
        IsDarkAppearance -> Modifier.background(AppSettings.theme.value.darkPage.copy(alpha = 0.94f), shape)
        liquidGlassEnabled -> Modifier.background(
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = opacity * 0.92f),
                    Green.copy(alpha = 0.36f * tintFactor * opacity.coerceAtLeast(0.25f)),
                    AppSettings.theme.value.lightPage.copy(alpha = opacity * 0.85f),
                ),
                start = Offset.Zero,
                end = Offset(900f, 900f),
            ),
            shape,
        )
        else -> Modifier.background(Color(0xFFF4F8F6), shape)
    }

    val effectiveEdge = if (isModal) edgeBrightnessFactor.coerceAtLeast(0.30f) else edgeBrightnessFactor.coerceAtLeast(0.04f)
    val borderBrush = if (IsDarkAppearance) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (if (liquidGlassEnabled) 0.90f else 0.16f) * effectiveEdge),
                Green.copy(alpha = if (liquidGlassEnabled) 0.85f * tintFactor else 0.08f),
                Color.White.copy(alpha = (if (liquidGlassEnabled) 0.35f else 0.05f) * effectiveEdge),
            ),
            start = Offset.Zero,
            end = Offset(700f, 700f),
        )
    } else if (liquidGlassEnabled) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.98f * edgeBrightnessFactor.coerceAtLeast(if (isModal) 0.30f else 0.08f)),
                Green.copy(alpha = 0.72f * tintFactor),
                Color.Black.copy(alpha = 0.14f),
            ),
            start = Offset.Zero,
            end = Offset(700f, 700f),
        )
    } else {
        Brush.verticalGradient(listOf(Color(0xFFDDE9E4), Color(0xFFCEDDD7)))
    }

    val effectiveElevation = when {
        liquidGlassEnabled && depthValue > 0.5f && elevation > 0.dp ->
            if (isModal) maxOf((elevation.value * (depthValue / 12f)).dp, elevation) else (elevation.value * (depthValue / 12f)).dp
        isModal && elevation > 0.dp -> elevation
        else -> 0.dp
    }

    val depthRatio = (depthValue / 28f).coerceIn(0f, 1f)
    val liftedModifier = if (effectiveElevation > 0.dp) {
        val spot = if (IsDarkAppearance) Green.copy(alpha = 0.22f + 0.45f * depthRatio) else Color(0xFF0E2A38).copy(alpha = 0.16f + 0.34f * depthRatio)
        val ambient = if (IsDarkAppearance) Color.Black.copy(alpha = 0.45f + 0.50f * depthRatio) else Color(0xFF1A3240).copy(alpha = 0.12f + 0.28f * depthRatio)
        modifier.shadow(elevation = effectiveElevation, shape = shape, clip = false, ambientColor = ambient, spotColor = spot)
    } else {
        modifier
    }

    val borderWidth = if (liquidGlassEnabled) (1.2f + 0.9f * edgeBrightnessFactor).dp else 1.dp
    val borderMod = if (outlinesEnabled || isModal) Modifier.border(borderWidth, borderBrush, shape) else Modifier

    val isDark = IsDarkAppearance
    val glassSheenModifier = if (liquidGlassEnabled && (reflectionFactor > 0.02f || edgeBrightnessFactor > 0.02f || depthRatio > 0.05f)) {
        Modifier.drawBehind {
            if (reflectionFactor > 0.02f) {
                if (isModal) {
                    // Subtle top frost glint on popups so body text stays sharp
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = (if (isDark) 0.10f else 0.35f) * reflectionFactor),
                                Color.Transparent,
                            ),
                            startY = 0f,
                            endY = size.height * 0.22f,
                        )
                    )
                } else {
                    // Soft top vertical gloss + diagonal liquid glass streak
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = (if (isDark) 0.34f else 0.68f) * reflectionFactor),
                                Color.White.copy(alpha = (if (isDark) 0.10f else 0.22f) * reflectionFactor),
                                Color.Transparent,
                            ),
                            start = Offset.Zero,
                            end = Offset(size.width * 0.72f, size.height * 0.85f),
                        )
                    )
                    // Specular hotspot: the wet-lens highlight near the top-left edge
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = (if (isDark) 0.20f else 0.50f) * reflectionFactor),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.24f, size.height * 0.04f),
                            radius = size.minDimension * 0.85f,
                        )
                    )
                    // Inner base thickness: real glass darkens as it gets thicker
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = (if (isDark) 0.30f else 0.12f) * depthRatio.coerceAtLeast(0.15f)),
                            ),
                            startY = size.height * 0.55f,
                            endY = size.height,
                        )
                    )
                }
            }
            if (!isModal && depthRatio > 0.05f) {
                // Subtle bottom inner thickness rim so depth reads clearly on black AMOLED
                val rimY = size.height - 1.5.dp.toPx()
                drawLine(
                    color = Color.Black.copy(alpha = 0.38f * depthRatio),
                    start = Offset(size.width * 0.06f, rimY),
                    end = Offset(size.width * 0.94f, rimY),
                    strokeWidth = 2.dp.toPx(),
                )
            }
            if (edgeBrightnessFactor > 0.02f) {
                val rimWidth = size.width * 0.86f
                val rimStart = (size.width - rimWidth) * 0.5f
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = (if (isDark) 0.90f else 1.0f) * edgeBrightnessFactor),
                            Color.Transparent,
                        ),
                        startX = rimStart,
                        endX = rimStart + rimWidth,
                    ),
                    start = Offset(rimStart, 1.dp.toPx() * 0.75f),
                    end = Offset(rimStart + rimWidth, 1.dp.toPx() * 0.75f),
                    strokeWidth = 1.5.dp.toPx(),
                )
            }
        }
    } else Modifier

    Box(liftedModifier.clip(shape).then(surfaceBackground).then(glassSheenModifier).then(borderMod)) {
        CompositionLocalProvider(LocalContentColor provides Ink) { content() }
    }
}

@Composable
internal fun GlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        shape = RoundedCornerShape(20.dp),
    ) {
        GlassSurface(
            sky = Unit,
            modifier = Modifier.widthIn(min = 190.dp, max = 280.dp),
            shape = RoundedCornerShape(20.dp),
            surfaceColor = ModalBackground,
        ) {
            Column(Modifier.padding(vertical = 6.dp, horizontal = 6.dp), content = content)
        }
    }
}

@Composable
internal fun GlassDropdownItem(
    label: String,
    selected: Boolean,
    leadingDot: Color? = null,
    multiSelect: Boolean = false,
    onClick: () -> Unit,
) {
    val rowBg = if (selected) Green.copy(alpha = if (IsDarkAppearance) 0.18f else 0.14f) else Color.Transparent
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(rowBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingDot != null) {
            Box(Modifier.size(14.dp).background(leadingDot, CircleShape).border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape))
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = if (selected) Green else Ink,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (multiSelect) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(17.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (selected) Green else Color.Transparent)
                    .border(
                        width = 1.25.dp,
                        color = if (selected) Green else Muted.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(5.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Text(
                        "✓",
                        color = if (IsDarkAppearance) Color.Black else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        } else if (selected) {
            Spacer(Modifier.width(8.dp))
            Text("✓", color = Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
internal fun GlassAction(text: String, description: String, sky: Unit, onClick: () -> Unit) {
    GlassSurface(sky, Modifier.size(42.dp).jellyBounce(scaleDown = 0.90f, onClick = onClick), CircleShapeAsRounded) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(text, color = Green, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }
    }
}

private val CircleShapeAsRounded = RoundedCornerShape(50)

@Composable
internal fun ToolChip(
    label: String,
    sky: Unit,
    height: Dp = 36.dp,
    shape: RoundedCornerShape = RoundedCornerShape(14.dp),
    onClick: () -> Unit,
) {
    GlassSurface(sky, Modifier.height(height).jellyBounce(scaleDown = 0.94f, onClick = onClick), shape) {
        Box(Modifier.fillMaxHeight().padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
            Text(label, color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RowScope.SelectionAction(label: String, sky: Unit, enabled: Boolean = true, onClick: () -> Unit) {
    GlassSurface(sky, Modifier.weight(1f).jellyBounce(scaleDown = 0.92f, onClick = if (enabled) onClick else null), RoundedCornerShape(14.dp)) {
        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text(label, color = if (enabled) Green else Muted.copy(alpha = .5f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun AppIconShell(
    icon: Bitmap?,
    label: String,
    size: Dp = 46.dp,
) {
    val dark = IsDarkAppearance
    val accent = Green
    val shellFill = remember(dark, accent) {
        if (dark) {
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = 0.22f),
                    accent.copy(alpha = 0.14f),
                    Color.White.copy(alpha = 0.06f),
                )
            )
        } else {
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = 0.88f),
                    accent.copy(alpha = 0.10f),
                    Color.White.copy(alpha = 0.45f),
                )
            )
        }
    }
    val shellRim = remember(dark) {
        Brush.linearGradient(
            if (dark) listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.26f))
            else listOf(Color.White.copy(alpha = 0.96f), Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.82f))
        )
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(shellFill, CircleShape)
            .border(1.dp, shellRim, CircleShape)
            .padding(3.dp),
        contentAlignment = Alignment.Center,
    ) {
        val imageBitmap = remember(icon) { icon?.asImageBitmap() }
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "$label icon",
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        } else {
            Text("◇", color = Green, fontSize = 18.sp)
        }
    }
}

@Composable
private fun AppCard(
    app: ManagedApp,
    duplicateCount: Int,
    neverUsed: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    sky: Unit,
    onClick: () -> Unit,
    onInfo: () -> Unit,
    onSelect: () -> Unit,
) {
    GlassSurface(sky, Modifier.fillMaxWidth().jellyBounce(scaleDown = 0.96f, onClick = onClick), RoundedCornerShape(21.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selectionMode) {
                Checkbox(checked = selected, onCheckedChange = { onSelect() }, modifier = Modifier.size(38.dp))
                Spacer(Modifier.width(5.dp))
            }
            val pillFill = if (IsDarkAppearance) Color.White.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.58f)
            val pillRim = if (IsDarkAppearance) Color.White.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.85f)
            AppIconShell(app.icon, app.label, size = 46.dp)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(app.label, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (duplicateCount > 1) {
                        Spacer(Modifier.width(6.dp))
                        Text("×$duplicateCount", color = Green, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.background(pillFill, CircleShape).border(0.5.dp, pillRim, CircleShape).padding(horizontal = 6.dp, vertical = 3.dp))
                    }
                }
                Text(app.packageName, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                val storageLine = if (app.storage.total != null) {
                    "${formatBytes(app.storage.total)}  ·  A ${formatBytes(app.storage.app)}  D ${formatBytes(app.storage.data)}  C ${formatBytes(app.storage.cache)}"
                } else "Storage unavailable"
                Text(storageLine, color = Muted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    TinyBadge(app.profileLabel)
                    TinyBadge(if (app.isSystem) "System" else "User")
                    if (neverUsed) TinyBadge("No recorded use")
                }
            }
            if (!selectionMode) {
                Box(Modifier.size(38.dp).clip(CircleShape).jellyBounce(scaleDown = 0.88f, onClick = onInfo).background(pillFill).border(0.75.dp, pillRim, CircleShape), contentAlignment = Alignment.Center) {
                    Text("ⓘ", color = Green, fontSize = 19.sp)
                }
            }
        }
    }
}

@Composable
internal fun TinyBadge(text: String) {
    val badgeFill = if (IsDarkAppearance) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.50f)
    val badgeRim = if (IsDarkAppearance) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.80f)
    Text(text, Modifier.padding(top = 3.dp).background(badgeFill, RoundedCornerShape(7.dp)).border(0.5.dp, badgeRim, RoundedCornerShape(7.dp)).padding(horizontal = 5.dp, vertical = 2.dp), color = Muted, fontSize = 8.sp, maxLines = 1)
}

@Composable
internal fun FilterSortDialog(
    sort: AppSort,
    filter: AppFilter,
    usageAccess: Boolean,
    sky: Unit,
    onSortSelected: (AppSort) -> Unit,
    onFilterSelected: (AppFilter) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ApplyDialogDim()
        GlassSurface(sky, Modifier.fillMaxWidth(.94f).heightIn(max = 760.dp), RoundedCornerShape(26.dp), surfaceColor = ModalBackground) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Filter & Sort", Modifier.weight(1f), color = Ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    if (sort != AppSort.NAME || filter != AppFilter.ALL) {
                        TextButton(onClick = onReset) { Text("Reset", fontSize = 12.sp) }
                    }
                    Text("×", Modifier.clickable(onClick = onDismiss).padding(5.dp), color = Muted, fontSize = 22.sp)
                }
                Spacer(Modifier.height(8.dp))
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(ModalInsetFill)
                            .border(0.75.dp, ModalInsetBorder, RoundedCornerShape(18.dp))
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                    ) {
                        Text(
                            "SORTING",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            color = Green,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                        )
                        AppSort.entries.forEach { option ->
                            GlassDropdownItem(label = option.title, selected = sort == option) {
                                onSortSelected(option)
                            }
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(ModalInsetFill)
                            .border(0.75.dp, ModalInsetBorder, RoundedCornerShape(18.dp))
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                    ) {
                        Text(
                            "ADDITIONAL FILTERS",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            color = Green,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                        )
                        AppFilter.entries.forEach { option ->
                            val label = if (option == AppFilter.NEVER_USED && !usageAccess) "${option.title} · access needed" else option.title
                            GlassDropdownItem(label = label, selected = filter == option) {
                                onFilterSelected(option)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Done") }
            }
        }
    }
}

@Composable
private fun AppDetailsDialog(
    app: ManagedApp,
    duplicateCount: Int,
    otherCopies: List<ManagedApp>,
    currentPurpose: String?,
    currentSourceUrl: String?,
    resolvedSourceLabel: String,
    existingPurposes: List<String>,
    onSavePurpose: (String) -> Unit,
    onSaveSourceUrl: (String) -> Unit,
    onDismiss: () -> Unit,
    onInfo: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onStore: () -> Unit,
    onShareApk: () -> Unit,
    onCompareCopies: (() -> Unit)?,
    vtReport: VtScanReport?,
    vtScanning: Boolean,
    vtScanNote: String?,
    onScanVirusTotal: () -> Unit,
    onUploadVirusTotalApk: (ApkFingerprint) -> Unit,
    onOpenVtSettings: () -> Unit,
    sky: Unit,
) {
    var purposeInput by remember(app.key, currentPurpose) { mutableStateOf(currentPurpose.orEmpty()) }
    var sourceUrlInput by remember(app.key, currentSourceUrl) { mutableStateOf(currentSourceUrl.orEmpty()) }
    var sourceError by remember(app.key) { mutableStateOf<String?>(null) }
    val previewSource = remember(sourceUrlInput) {
        if (sourceUrlInput.isBlank()) null else parseAndNormalizeSourceUrl(sourceUrlInput)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ApplyDialogDim()
        GlassSurface(sky, Modifier.fillMaxWidth(.94f).heightIn(max = 760.dp), RoundedCornerShape(28.dp), surfaceColor = ModalBackground) {
            Column(Modifier.padding(18.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIconShell(app.icon, app.label, size = 46.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(app.label, color = Ink, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Text(app.packageName, color = Muted, fontSize = 10.sp)
                    }
                    Text("×", Modifier.clickable(onClick = onDismiss).padding(5.dp), color = Muted, fontSize = 22.sp)
                }
                Spacer(Modifier.height(13.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedButton(onClick = onInfo, modifier = Modifier.weight(1f)) { Text("Android info", fontSize = 11.sp) }
                    OutlinedButton(onClick = onCopy, modifier = Modifier.weight(1f)) { Text("Copy package", fontSize = 11.sp) }
                }
                Spacer(Modifier.height(5.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedButton(onClick = onShare, modifier = Modifier.weight(1f)) { Text("Share details", fontSize = 11.sp) }
                    OutlinedButton(onClick = onStore, modifier = Modifier.weight(1f)) { Text("Open app source", fontSize = 11.sp) }
                }
                Spacer(Modifier.height(5.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedButton(onClick = onShareApk, modifier = Modifier.weight(1f)) { Text("Share APK if accessible", fontSize = 11.sp) }
                    if (onCompareCopies != null) OutlinedButton(onClick = onCompareCopies, modifier = Modifier.weight(1f)) { Text("Compare copies", fontSize = 11.sp) }
                }
                DetailGroup("PURPOSE & SOURCE URL") {
                    DetailLine("Current purpose", currentPurpose ?: "Uncategorized")
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(ModalInsetFill)
                                .border(0.75.dp, ModalInsetBorder, RoundedCornerShape(11.dp))
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            BasicTextField(
                                value = purposeInput,
                                onValueChange = { purposeInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink, fontSize = 12.sp),
                                cursorBrush = SolidColor(Green),
                                decorationBox = { inner ->
                                    Box(contentAlignment = Alignment.CenterStart) {
                                        if (purposeInput.isEmpty()) Text("Custom purpose (e.g. Games)", color = Muted, fontSize = 11.sp, maxLines = 1)
                                        inner()
                                    }
                                },
                            )
                        }
                        val trimmedPurpose = purposeInput.trim()
                        if (trimmedPurpose != (currentPurpose ?: "")) {
                            TextButton(onClick = { onSavePurpose(trimmedPurpose) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text("Save", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (!currentPurpose.isNullOrBlank() || purposeInput.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    purposeInput = ""
                                    onSavePurpose("")
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) {
                                Text("Clear", fontSize = 11.sp, color = Muted)
                            }
                        }
                    }
                    val suggestions = remember(existingPurposes) {
                        (existingPurposes + PURPOSE_SUGGESTIONS).distinctBy { it.lowercase() }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        suggestions.forEach { label ->
                            val selected = currentPurpose?.equals(label, ignoreCase = true) == true
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) Green.copy(alpha = 0.20f) else ModalInsetFill)
                                    .border(
                                        0.75.dp,
                                        if (selected) Green else ModalInsetBorder,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable {
                                        purposeInput = label
                                        onSavePurpose(label)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(label, color = if (selected) Green else Muted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    DetailLine(
                        "Source group",
                        when {
                            sourceUrlInput.isBlank() && currentSourceUrl.isNullOrBlank() -> resolvedSourceLabel
                            sourceUrlInput != (currentSourceUrl ?: "") && previewSource != null -> "${previewSource.groupLabel} (preview)"
                            else -> resolvedSourceLabel
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(ModalInsetFill)
                                .border(0.75.dp, if (sourceError != null) Color(0xFFE57373) else ModalInsetBorder, RoundedCornerShape(11.dp))
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            BasicTextField(
                                value = sourceUrlInput,
                                onValueChange = {
                                    sourceUrlInput = it
                                    sourceError = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink, fontSize = 12.sp),
                                cursorBrush = SolidColor(Green),
                                decorationBox = { inner ->
                                    Box(contentAlignment = Alignment.CenterStart) {
                                        if (sourceUrlInput.isEmpty()) Text("https://github.com/user/app", color = Muted, fontSize = 11.sp, maxLines = 1)
                                        inner()
                                    }
                                },
                            )
                        }
                        TextButton(
                            onClick = {
                                val trimmedUrl = sourceUrlInput.trim()
                                if (trimmedUrl.isEmpty()) {
                                    sourceError = null
                                    onSaveSourceUrl("")
                                } else {
                                    val parsed = parseAndNormalizeSourceUrl(trimmedUrl)
                                    if (parsed == null) {
                                        sourceError = "Enter a valid web URL (e.g. github.com/user/app)"
                                    } else {
                                        sourceUrlInput = parsed.normalizedUrl
                                        sourceError = null
                                        onSaveSourceUrl(parsed.normalizedUrl)
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text("Save", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        if (!currentSourceUrl.isNullOrBlank() || sourceUrlInput.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    sourceUrlInput = ""
                                    sourceError = null
                                    onSaveSourceUrl("")
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) {
                                Text("Clear", fontSize = 11.sp, color = Muted)
                            }
                        }
                    }
                    sourceError?.let { err ->
                        Text(err, color = Color(0xFFE57373), fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
                    }
                }
                VtAppDetailsSection(
                    app = app,
                    report = vtReport,
                    isScanning = vtScanning,
                    scanStatusNote = vtScanNote,
                    onScanNow = onScanVirusTotal,
                    onUploadConfirm = onUploadVirusTotalApk,
                    onOpenSettings = onOpenVtSettings,
                )
                DetailGroup("PROFILE & STORAGE") {
                    DetailLine("Profile", app.profileLabel)
                    DetailLine("Installation", "Installed in ${app.profileLabel}")
                    if (duplicateCount > 1) {
                        DetailLine("Matching package", "Installed in $duplicateCount profiles")
                        otherCopies.forEach { copy -> DetailLine("Other copy · ${copy.profileLabel}", copy.storage.total?.let(::formatBytes) ?: "Storage unavailable") }
                    }
                    DetailLine("App size", app.storage.app?.let(::formatBytes) ?: "Unavailable")
                    DetailLine("User data", app.storage.data?.let(::formatBytes) ?: "Unavailable")
                    DetailLine("Cache", app.storage.cache?.let(::formatBytes) ?: "Unavailable")
                    DetailLine("Total used", app.storage.total?.let(::formatBytes) ?: "Unavailable")
                }
                DetailGroup("APP INFORMATION") {
                    DetailLine("Version", app.versionName ?: unavailableForProfile(app))
                    DetailLine("Version code", app.versionCode?.toString() ?: unavailableForProfile(app))
                    DetailLine("Installed", app.installedAt?.let(::formatDate) ?: unavailableForProfile(app))
                    DetailLine("Last updated", app.updatedAt?.let(::formatDate) ?: unavailableForProfile(app))
                    DetailLine("Target SDK", app.targetSdk?.toString() ?: "Unavailable")
                    DetailLine("Minimum SDK", app.minSdk?.toString() ?: "Unavailable")
                    DetailLine("App type", if (app.isSystem) "System app" else "User app")
                    DetailLine("Installer source", app.installer ?: unavailableForProfile(app))
                    if (app.foregroundMillis != null) {
                        DetailLine("Last used", app.lastUsedAt?.let(::formatDate) ?: "Never used in available history")
                        DetailLine("Usage time · available history", formatDuration(app.foregroundMillis))
                    } else DetailLine("Usage", "Enable Usage access for activity data")
                }
                DetailGroup("PERMISSIONS") {
                    val permissions = app.permissions
                    if (permissions == null) Text("Detailed permission declarations are unavailable for this profile.", color = Muted, fontSize = 12.sp)
                    else if (permissions.isEmpty()) Text("No permissions declared.", color = Muted, fontSize = 12.sp)
                    else {
                        Text("${permissions.size} requested · ${permissions.count { it.granted }} currently granted", color = Muted, fontSize = 11.sp)
                        permissions.forEach { permission ->
                            DetailLine(permission.name.substringAfterLast('.'), if (permission.granted) "Granted" else "Not granted")
                        }
                    }
                }
                if (app.permissions == null) Text("Android may restrict package details and APK files in another profile. Unavailable fields are shown explicitly.", color = Muted, fontSize = 10.sp)
                Text("Usage access is optional. APK sharing sends the base APK only; split apps may need more files. Android may limit details in managed profiles.", Modifier.padding(top = 8.dp), color = Muted, fontSize = 9.sp)
            }
        }
    }
}

@Composable
internal fun DetailGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 11.dp)) {
        Text(title, color = Green, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        Spacer(Modifier.height(5.dp))
        content()
    }
}

@Composable
internal fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.weight(.85f), color = Muted, fontSize = 11.sp)
        Text(value, Modifier.weight(1.15f), color = Ink, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun BatchReviewDialog(
    apps: List<ManagedApp>,
    sky: Unit,
    onDismiss: () -> Unit,
    onInfo: (ManagedApp) -> Unit,
    onRemove: (ManagedApp) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ApplyDialogDim()
        GlassSurface(sky, Modifier.fillMaxWidth(.94f).heightIn(max = 700.dp), RoundedCornerShape(26.dp), surfaceColor = ModalBackground) {
            Column(Modifier.padding(18.dp)) {
                Text("Selected apps · ${apps.size}", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Open Android’s app-info page for each selected app.", color = Muted, fontSize = 11.sp)
                Spacer(Modifier.height(12.dp))
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    apps.forEach { app ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(ModalInsetFill)
                                .border(0.75.dp, ModalInsetBorder, RoundedCornerShape(14.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(app.label, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${app.profileLabel} · ${app.packageName}", color = Muted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = { onInfo(app) }) { Text("Info", fontSize = 11.sp) }
                            TextButton(onClick = { onRemove(app) }) { Text("Remove", fontSize = 11.sp) }
                        }
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Done") }
            }
        }
    }
}

@Composable
private fun CompareDialog(left: ManagedApp, right: ManagedApp, sky: Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ApplyDialogDim()
        GlassSurface(sky, Modifier.fillMaxWidth(.96f).heightIn(max = 720.dp), RoundedCornerShape(27.dp), surfaceColor = ModalBackground) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("App comparison", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text("Illustrates data Android makes available.", color = Muted, fontSize = 10.sp)
                    }
                    Text("×", Modifier.clickable(onClick = onDismiss).padding(5.dp), color = Muted, fontSize = 22.sp)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompareHeader(left, Modifier.weight(1f))
                    CompareHeader(right, Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                val rows: List<Pair<String, (ManagedApp) -> String>> = listOf(
                    "Package" to { a: ManagedApp -> a.packageName },
                    "Profile" to { a: ManagedApp -> a.profileLabel },
                    "Version" to { a: ManagedApp -> a.versionName ?: unavailableForProfile(a) },
                    "Version code" to { a: ManagedApp -> a.versionCode?.toString() ?: unavailableForProfile(a) },
                    "Storage" to { a: ManagedApp -> a.storage.total?.let(::formatBytes) ?: "Unavailable" },
                    "App / data / cache" to { a: ManagedApp -> "${a.storage.app?.let(::formatBytes) ?: "—"} / ${a.storage.data?.let(::formatBytes) ?: "—"} / ${a.storage.cache?.let(::formatBytes) ?: "—"}" },
                    "Installed" to { a: ManagedApp -> a.installedAt?.let(::formatDate) ?: unavailableForProfile(a) },
                    "Updated" to { a: ManagedApp -> a.updatedAt?.let(::formatDate) ?: unavailableForProfile(a) },
                    "Target / min SDK" to { a: ManagedApp -> "${a.targetSdk ?: "—"} / ${a.minSdk ?: "—"}" },
                    "Permissions" to { a: ManagedApp -> a.permissions?.let { list -> list.joinToString(", ") { it.name.substringAfterLast('.') + if (it.granted) " ✓" else "" }.ifBlank { "None declared" } } ?: "Unavailable" },
                    "Installer" to { a: ManagedApp -> a.installer ?: unavailableForProfile(a) },
                )
                rows.forEach { (title, value) ->
                    Text(title, Modifier.padding(top = 8.dp, bottom = 3.dp), color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompareValue(value(left), Modifier.weight(1f))
                        CompareValue(value(right), Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CompareHeader(app: ManagedApp, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(ModalInsetFill)
            .border(0.75.dp, ModalInsetBorder, RoundedCornerShape(16.dp))
            .padding(10.dp),
    ) {
        Text(app.label, color = Ink, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(app.profileLabel, color = Muted, fontSize = 9.sp)
    }
}

@Composable
private fun CompareValue(value: String, modifier: Modifier = Modifier) {
    Text(
        value,
        modifier
            .clip(RoundedCornerShape(11.dp))
            .background(ModalInsetFill)
            .border(0.5.dp, ModalInsetBorder, RoundedCornerShape(11.dp))
            .padding(8.dp),
        color = Ink,
        fontSize = 10.sp,
    )
}

private fun toggleKey(keys: SnapshotStateList<String>, key: String) {
    if (key in keys) keys.remove(key) else keys.add(key)
}

internal fun sortComparator(sort: AppSort): Comparator<ManagedApp> = when (sort) {
    AppSort.NAME -> compareBy<ManagedApp, String>(String.CASE_INSENSITIVE_ORDER) { it.label }
    AppSort.NAME_REVERSE -> compareByDescending<ManagedApp, String>(String.CASE_INSENSITIVE_ORDER) { it.label }
    AppSort.SIZE_LARGE -> compareByDescending<ManagedApp> { it.storage.total != null }.thenByDescending { it.storage.total ?: 0L }.thenBy { it.label.lowercase() }
    AppSort.SIZE_SMALL -> compareByDescending<ManagedApp> { it.storage.total != null }.thenBy { it.storage.total ?: Long.MAX_VALUE }.thenBy { it.label.lowercase() }
    AppSort.INSTALLED_NEW -> compareByDescending<ManagedApp> { it.installedAt != null }.thenByDescending { it.installedAt ?: 0L }.thenBy { it.label.lowercase() }
    AppSort.INSTALLED_OLD -> compareByDescending<ManagedApp> { it.installedAt != null }.thenBy { it.installedAt ?: Long.MAX_VALUE }.thenBy { it.label.lowercase() }
    AppSort.UPDATED_NEW -> compareByDescending<ManagedApp> { it.updatedAt != null }.thenByDescending { it.updatedAt ?: 0L }.thenBy { it.label.lowercase() }
    AppSort.LAST_USED -> compareByDescending<ManagedApp> { it.lastUsedAt != null }.thenByDescending { it.lastUsedAt ?: 0L }.thenBy { it.label.lowercase() }
    AppSort.USAGE -> compareByDescending<ManagedApp> { it.foregroundMillis != null }.thenByDescending { it.foregroundMillis ?: 0L }.thenBy { it.label.lowercase() }
}

private fun unavailableForProfile(app: ManagedApp): String = if (app.permissions == null) "Unavailable for this profile" else "Unavailable"

internal fun formatBytes(bytes: Long?): String {
    if (bytes == null) return "Unavailable"
    if (bytes < 1_000_000) return "<1 MB"
    val mb = bytes / 1_000_000.0
    return if (mb >= 1_000) "${DecimalFormat("#,##0.0").format(mb / 1_000)} GB" else "${DecimalFormat("#,##0").format(mb)} MB"
}

internal fun formatAppListLines(apps: List<ManagedApp>, manualSources: Map<String, String>): String =
    apps.mapIndexed { idx, app ->
        val manualUrl = manualSources[app.key] ?: manualSources[app.packageName]
        val link = when {
            !manualUrl.isNullOrBlank() -> manualUrl
            app.installer?.contains("Play Store", ignoreCase = true) == true ->
                "https://play.google.com/store/apps/details?id=${app.packageName}"
            else -> null
        }
        val base = "${idx + 1}. ${app.label} (${app.packageName})"
        if (link != null) "$base — $link" else base
    }.joinToString("\n")

internal fun formatDate(time: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))

private fun formatDuration(millis: Long): String {
    val minutes = TimeUnit.MILLISECONDS.toMinutes(millis)
    return if (minutes < 60) "$minutes min" else "${minutes / 60} hr ${minutes % 60} min"
}

private fun appSummary(app: ManagedApp, duplicateCount: Int): String = buildString {
    appendLine(app.label)
    appendLine("Package: ${app.packageName}")
    appendLine("Profile: ${app.profileLabel}")
    appendLine("Version: ${app.versionName ?: "Unavailable"} (${app.versionCode ?: "?"})")
    appendLine("Storage: ${formatBytes(app.storage.total)} (app ${formatBytes(app.storage.app)}, data ${formatBytes(app.storage.data)}, cache ${formatBytes(app.storage.cache)})")
    appendLine("Target SDK / minimum SDK: ${app.targetSdk ?: "Unavailable"} / ${app.minSdk ?: "Unavailable"}")
    appendLine("Installer: ${app.installer ?: "Unavailable"}")
    appendLine("Permissions: ${app.permissions?.let { list -> list.joinToString(", ") { it.name.substringAfterLast('.') + if (it.granted) " (granted)" else "" }.ifBlank { "None declared" } } ?: "Unavailable"}")
    if (duplicateCount > 1) appendLine("Installed in $duplicateCount profiles")
    if (app.foregroundMillis != null) appendLine("Usage: ${formatDuration(app.foregroundMillis)}")
    append("Updated: ${app.updatedAt?.let(::formatDate) ?: "Unavailable"}")
}

private fun openAppInfo(context: Context, app: ManagedApp, snackbar: SnackbarHostState, scope: kotlinx.coroutines.CoroutineScope) {
    val launcherApps = context.getSystemService(android.content.pm.LauncherApps::class.java)
    runCatching {
        launcherApps.startAppDetailsActivity(ComponentName(app.packageName, app.activityName), app.user, null, null)
    }.onFailure { scope.launch { snackbar.showSnackbar("Android could not open app info for this profile") } }
}

private fun launchApp(context: Context, app: ManagedApp) {
    val launcherApps = context.getSystemService(android.content.pm.LauncherApps::class.java)
    runCatching {
        launcherApps.startMainActivity(ComponentName(app.packageName, app.activityName), app.user, null, null)
    }
}

private fun openStore(context: Context, app: ManagedApp, customSourceUrl: String? = null) {
    if (!customSourceUrl.isNullOrBlank()) {
        val openedCustom = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(customSourceUrl)))
        }.isSuccess
        if (openedCustom) return
    }
    val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${Uri.encode(app.packageName)}"))
    app.installer?.let { market.setPackage(it) }
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${Uri.encode(app.packageName)}"))
    try {
        context.startActivity(market)
    } catch (_: Exception) {
        val installerHome = app.installer?.let { context.packageManager.getLaunchIntentForPackage(it) }
        if (installerHome != null) runCatching { context.startActivity(installerHome) }
        else runCatching { context.startActivity(web) }
    }
}

private fun shareApk(context: Context, app: ManagedApp, scope: kotlinx.coroutines.CoroutineScope, snackbar: SnackbarHostState) {
    scope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val launcherApps = context.getSystemService(android.content.pm.LauncherApps::class.java)
                val info = launcherApps.getApplicationInfo(app.packageName, 0, app.user)
                val source = File(info.sourceDir)
                require(source.isFile && source.canRead()) { "APK file is not accessible" }
                val outputDir = File(context.cacheDir, "shared-apks").apply { mkdirs() }
                val output = File(outputDir, "${app.packageName}.apk")
                source.inputStream().use { input -> output.outputStream().use { input.copyTo(it) } }
                FileProvider.getUriForFile(context, "${context.packageName}.files", output)
            }
        }
        result.onSuccess { uri ->
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(Intent.createChooser(share, "Share base APK")) }
                .onFailure { snackbar.showSnackbar("Could not open the share sheet") }
        }.onFailure { snackbar.showSnackbar("Android did not allow access to this app’s APK") }
    }
}

private fun writeInventory(context: Context, uri: Uri, apps: List<ManagedApp>, format: String): Boolean = try {
    val output = context.contentResolver.openOutputStream(uri) ?: return false
    output.bufferedWriter().use { writer ->
        if (format == "json") {
            val root = JSONObject().put("exportedAt", System.currentTimeMillis())
            val rows = JSONArray()
            apps.forEach { app ->
                val row = JSONObject()
                    .put("packageName", app.packageName)
                    .put("label", app.label)
                    .put("profile", app.profileLabel)
                    .put("systemApp", app.isSystem)
                    .put("versionName", app.versionName ?: JSONObject.NULL)
                    .put("versionCode", app.versionCode ?: JSONObject.NULL)
                    .put("installedAt", app.installedAt ?: JSONObject.NULL)
                    .put("updatedAt", app.updatedAt ?: JSONObject.NULL)
                    .put("targetSdk", app.targetSdk ?: JSONObject.NULL)
                    .put("minSdk", app.minSdk ?: JSONObject.NULL)
                    .put("installer", app.installer ?: JSONObject.NULL)
                    .put("appBytes", app.storage.app ?: JSONObject.NULL)
                    .put("dataBytes", app.storage.data ?: JSONObject.NULL)
                    .put("cacheBytes", app.storage.cache ?: JSONObject.NULL)
                    .put("totalBytes", app.storage.total ?: JSONObject.NULL)
                    .put("lastUsedAt", app.lastUsedAt ?: JSONObject.NULL)
                    .put("foregroundMillis", app.foregroundMillis ?: JSONObject.NULL)
                row.put("permissions", app.permissions?.let { list -> JSONArray().apply { list.forEach { put(JSONObject().put("name", it.name).put("granted", it.granted)) } } } ?: JSONObject.NULL)
                rows.put(row)
            }
            root.put("apps", rows)
            writer.write(root.toString(2))
        } else {
            writer.appendLine("packageName,label,profile,systemApp,versionName,versionCode,installedAt,updatedAt,targetSdk,minSdk,installer,appBytes,dataBytes,cacheBytes,totalBytes,lastUsedAt,foregroundMillis,permissions")
            apps.forEach { app ->
                val values = listOf(
                    app.packageName, app.label, app.profileLabel, app.isSystem.toString(), app.versionName.orEmpty(),
                    app.versionCode?.toString().orEmpty(), app.installedAt?.toString().orEmpty(), app.updatedAt?.toString().orEmpty(),
                    app.targetSdk?.toString().orEmpty(), app.minSdk?.toString().orEmpty(), app.installer.orEmpty(),
                    app.storage.app?.toString().orEmpty(), app.storage.data?.toString().orEmpty(), app.storage.cache?.toString().orEmpty(),
                    app.storage.total?.toString().orEmpty(), app.lastUsedAt?.toString().orEmpty(), app.foregroundMillis?.toString().orEmpty(),
                    app.permissions?.joinToString(";") { it.name + if (it.granted) " (granted)" else "" }.orEmpty(),
                )
                writer.appendLine(values.joinToString(",") { csvCell(it) })
            }
        }
    }
    true
} catch (_: Exception) {
    false
}

private fun csvCell(value: String): String = "\"${value.replace("\"", "\"\"")}\""

internal fun isUnused(app: ManagedApp, usageAccess: Boolean, now: Long): Boolean {
    if (!usageAccess || app.user != Process.myUserHandle()) return false
    val cutoff = now - TimeUnit.DAYS.toMillis(365)
    val installedLongAgo = (app.installedAt ?: Long.MAX_VALUE) < cutoff
    val notUsedRecently = app.lastUsedAt == null || app.lastUsedAt < cutoff
    return installedLongAgo && notUsedRecently
}

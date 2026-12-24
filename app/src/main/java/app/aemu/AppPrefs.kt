/* Modified for AEmulator Sunset, 2026-10-03: cross-process display options.
 * Modified for AEmulator Plus, 2026-10-12: Holo navigation bar flag for VM themes (merged from Super Plus). GPL-3.0. */
package app.aemu

import android.content.Context
import android.content.res.Configuration
import app.aemu.core.VmSettings
import java.util.Locale

/** Настройки самого приложения (не отдельной системы): язык, тема, умолчания для новых систем. */
object AppPrefs {
    private const val FILE = "app"

    /** Языки интерфейса: код BCP-47 → самоназвание. Пустой код — как в системе. */
    val LANGUAGES = listOf(
        "" to "",
        "en" to "English",
        // Western Europe
        "de" to "Deutsch",
        "fr" to "Français",
        "es" to "Español",
        "pt-BR" to "Português (Brasil)",
        "pt-PT" to "Português (Portugal)",
        "it" to "Italiano",
        "nl" to "Nederlands",
        "sv" to "Svenska",
        "nb" to "Norsk bokmål",
        "da" to "Dansk",
        "fi" to "Suomi",
        // Baltic
        "et" to "Eesti",
        "lv" to "Latviešu",
        "lt" to "Lietuvių",
        // Eastern Europe
        "pl" to "Polski",
        "cs" to "Čeština",
        "sk" to "Slovenčina",
        "hu" to "Magyar",
        "ro" to "Română",
        "bg" to "Български",
        "el" to "Ελληνικά",
        "hr" to "Hrvatski",
        "sl" to "Slovenščina",
        "mk" to "Македонски",
        "bs" to "Bosanski",
        "sr" to "Српски",
        "sq" to "Shqip",
        "ru" to "Русский",
        "uk" to "Українська",
        "be" to "Беларуская",
        "kk" to "Қазақша",
        // Caucasus
        "hy" to "Հայերեն",
        "ka" to "ქართული",
        // South and Southeast Asia
        "hi" to "हिन्दी",
        "bn" to "বাংলা",
        "ur" to "اردو",
        "id" to "Bahasa Indonesia",
        "ms" to "Bahasa Melayu",
        "fil" to "Filipino",
        "vi" to "Tiếng Việt",
        "th" to "ไทย",
        "my" to "မြန်မာ",
        // East Asia
        "zh-CN" to "简体中文",
        "zh-TW" to "繁體中文",
        "ja" to "日本語",
        "ko" to "한국어",
        // Middle East
        "tr" to "Türkçe",
        "ar" to "العربية",
        "fa" to "فارسی",
        "he" to "עברית",
    )

    const val THEME_SYSTEM = 0
    const val THEME_LIGHT = 1
    const val THEME_DARK = 2
    
    const val STYLE_M3 = 0
    const val STYLE_HONEYCOMB = 1
    // OneAEmu style (One UI / SESL8 look), added 2026-12-24; theme code from chemusqui1/AEmulator (GPL-3.0)
    const val STYLE_ONEAEMU = 2

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun prefs(ctx: Context) = sp(ctx)

    /** [holoNavbar] (Super Plus): the Android 4.x Holo bar - curved back arrow, Holo-blue press glow; implies the flat black bar of [sunsetNavbar]. */
    data class HostUiOptions(val cutoutBarrier: Boolean = false, val sunsetNavbar: Boolean = true,
        val tabletNavbarRotation: Boolean = true, val holoNavbar: Boolean = false)
    // The VM runs in another process: read an atomic file on resume, not cached SharedPreferences.
    fun hostUiOptions(ctx: Context): HostUiOptions = runCatching {
        val file = android.util.AtomicFile(java.io.File(ctx.filesDir, "host-ui.json"))
        val json = org.json.JSONObject(file.openRead().bufferedReader().use { it.readText() })
        HostUiOptions(json.optBoolean("cutoutBarrier", false), json.optBoolean("sunsetNavbar", true),
            json.optBoolean("tabletNavbarRotation", true), json.optBoolean("holoNavbar", false))
    }.getOrDefault(HostUiOptions())

    fun setHostUiOptions(ctx: Context, options: HostUiOptions) {
        val file = android.util.AtomicFile(java.io.File(ctx.filesDir, "host-ui.json"))
        val stream = file.startWrite()
        try {
            stream.write(org.json.JSONObject().put("cutoutBarrier", options.cutoutBarrier)
                .put("sunsetNavbar", options.sunsetNavbar).put("tabletNavbarRotation", options.tabletNavbarRotation).put("holoNavbar", options.holoNavbar)
                .toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: Throwable) { file.failWrite(stream); throw error }
    }

    fun language(ctx: Context): String = sp(ctx).getString("lang", "") ?: ""
    fun setLanguage(ctx: Context, tag: String) = sp(ctx).edit().putString("lang", tag).apply()

    fun theme(ctx: Context): Int = sp(ctx).getInt("theme", THEME_SYSTEM)
    fun setTheme(ctx: Context, v: Int) = sp(ctx).edit().putInt("theme", v).apply()

    fun uiStyle(ctx: Context): Int = sp(ctx).getInt("app_style", STYLE_M3)
    fun setUiStyle(ctx: Context, v: Int) = sp(ctx).edit().putInt("app_style", v).apply()

    /** Custom accent color (ARGB) chosen with the color picker; 0 = use the built-in Sunset palette. */
    fun accentColor(ctx: Context): Int = sp(ctx).getInt("accent_color", 0)
    fun setAccentColor(ctx: Context, argb: Int) = sp(ctx).edit().putInt("accent_color", argb).apply()

    fun dynamicColor(ctx: Context): Boolean = sp(ctx).getBoolean("dynamic", true)
    fun setDynamicColor(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("dynamic", v).apply()

    fun autoCheckUpdates(ctx: Context): Boolean = sp(ctx).getBoolean("auto_check_updates", true)
    fun setAutoCheckUpdates(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("auto_check_updates", v).apply()

    /** Library shown as the 3D phone carousel instead of the card list. Off by default. */
    fun library3d(ctx: Context): Boolean = sp(ctx).getBoolean("library_3d", false)
    fun setLibrary3d(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("library_3d", v).apply()

    /** New grid home screen (default) instead of the classic card list. */
    fun newHome(ctx: Context): Boolean = sp(ctx).getBoolean("new_home", true)
    fun setNewHome(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("new_home", v).apply()

    // Neo 3D, 2026-12-22: one home-layout choice instead of the two toggles above.
    // The old booleans are kept in sync so nothing else has to change, and an
    // existing install migrates from them (grid wins, then 3D, then the list —
    // exactly what the old code showed).
    const val LAYOUT_GRID = 0
    const val LAYOUT_CLASSIC = 1
    const val LAYOUT_3D = 2
    const val LAYOUT_NEO3D = 3

    fun layoutFromLegacy(newHome: Boolean, library3d: Boolean): Int = when {
        newHome -> LAYOUT_GRID
        library3d -> LAYOUT_3D
        else -> LAYOUT_CLASSIC
    }

    fun homeLayout(ctx: Context): Int {
        val p = sp(ctx)
        if (p.contains("home_layout")) return p.getInt("home_layout", LAYOUT_GRID)
            .coerceIn(LAYOUT_GRID, LAYOUT_NEO3D)
        return layoutFromLegacy(newHome(ctx), library3d(ctx))
    }

    fun setHomeLayout(ctx: Context, layout: Int) {
        val v = layout.coerceIn(LAYOUT_GRID, LAYOUT_NEO3D)
        sp(ctx).edit()
            .putInt("home_layout", v)
            .putBoolean("new_home", v == LAYOUT_GRID)
            .putBoolean("library_3d", v == LAYOUT_3D)
            .apply()
    }

    /** Neo 3D: id of the phone model chosen in the model library ("" = first built-in). */
    fun neo3dModel(ctx: Context): String = sp(ctx).getString("neo3d_model", "") ?: ""
    fun setNeo3dModel(ctx: Context, id: String) = sp(ctx).edit().putString("neo3d_model", id).apply()

    /**
     * Neo 3D: per-device model assignments, deviceId -> modelId, as JSON.
     * Only hand-picked assignments are stored; a device without one uses the
     * recognised model for its firmware, then the library default above.
     */
    fun neo3dAssignments(ctx: Context): Map<String, String> =
        app.aemu.neo3d.Neo3dAssignments.decode(sp(ctx).getString("neo3d_assignments", "") ?: "")

    fun setNeo3dAssignment(ctx: Context, deviceId: String, modelId: String?) {
        val next = neo3dAssignments(ctx).toMutableMap()
        if (modelId.isNullOrBlank()) next.remove(deviceId) else next[deviceId] = modelId
        sp(ctx).edit()
            .putString("neo3d_assignments", app.aemu.neo3d.Neo3dAssignments.encode(next))
            .apply()
    }

    /** Forgets every assignment to a model that left the library. */
    fun clearNeo3dAssignmentsFor(ctx: Context, modelId: String) {
        val next = app.aemu.neo3d.Neo3dAssignments.withoutModel(neo3dAssignments(ctx), modelId)
        sp(ctx).edit()
            .putString("neo3d_assignments", app.aemu.neo3d.Neo3dAssignments.encode(next))
            .apply()
    }

    /**
     * Neo 3D "Fix model facing": hand-made orientation corrections, one per
     * device+model pair, as JSON. See Neo3dFacings for the keying rules.
     */
    fun neo3dFacings(ctx: Context): Map<String, app.aemu.neo3d.Neo3dFacing> =
        app.aemu.neo3d.Neo3dFacings.decode(sp(ctx).getString("neo3d_facings", "") ?: "")

    fun setNeo3dFacing(
        ctx: Context,
        deviceId: String,
        modelId: String,
        facing: app.aemu.neo3d.Neo3dFacing,
    ) {
        val next = app.aemu.neo3d.Neo3dFacings.with(neo3dFacings(ctx), deviceId, modelId, facing)
        sp(ctx).edit()
            .putString("neo3d_facings", app.aemu.neo3d.Neo3dFacings.encode(next))
            .apply()
    }

    /** Forgets facing corrections for a model that left the library. */
    fun clearNeo3dFacingsFor(ctx: Context, modelId: String) {
        val next = app.aemu.neo3d.Neo3dFacings.withoutModel(neo3dFacings(ctx), modelId)
        sp(ctx).edit()
            .putString("neo3d_facings", app.aemu.neo3d.Neo3dFacings.encode(next))
            .apply()
    }

    /**
     * Neo 3D "Ustaw obszar ekranu": hand-set screen areas, one per
     * device+model pair, as JSON. See Neo3dScreenAreas for the keying rules.
     */
    fun neo3dScreenAreas(ctx: Context): Map<String, app.aemu.neo3d.Neo3dScreenArea> =
        app.aemu.neo3d.Neo3dScreenAreas.decode(sp(ctx).getString("neo3d_screen_areas", "") ?: "")

    fun setNeo3dScreenArea(
        ctx: Context,
        deviceId: String,
        modelId: String,
        area: app.aemu.neo3d.Neo3dScreenArea?,
    ) {
        val next = app.aemu.neo3d.Neo3dScreenAreas.with(neo3dScreenAreas(ctx), deviceId, modelId, area)
        sp(ctx).edit()
            .putString("neo3d_screen_areas", app.aemu.neo3d.Neo3dScreenAreas.encode(next))
            .apply()
    }

    /** Forgets screen areas for a model that left the library. */
    fun clearNeo3dScreenAreasFor(ctx: Context, modelId: String) {
        val next = app.aemu.neo3d.Neo3dScreenAreas.withoutModel(neo3dScreenAreas(ctx), modelId)
        sp(ctx).edit()
            .putString("neo3d_screen_areas", app.aemu.neo3d.Neo3dScreenAreas.encode(next))
            .apply()
    }

    fun lastUpdateCheck(ctx: Context): Long = sp(ctx).getLong("last_update_check", 0L)
    fun setLastUpdateCheck(ctx: Context, v: Long) = sp(ctx).edit().putLong("last_update_check", v).apply()

    /** Умолчания, которые получает только что импортированная система. */
    fun defaults(ctx: Context): VmSettings {
        val p = sp(ctx)
        val d = VmSettings()
        return d.copy(
            gpu = p.getBoolean("def_gpu", d.gpu),
            jit = p.getBoolean("def_jit", d.jit),
            netProxy = p.getBoolean("def_proxy", d.netProxy),
            showNavBar = p.getBoolean("def_nav", d.showNavBar),
            navButtons = p.getString("def_nav_buttons", d.navButtons) ?: d.navButtons,
            trackball = p.getBoolean("def_trackball", false),
            trackballDpad = p.getBoolean("def_trackball_dpad", false),
            trackballStepDp = p.getInt("def_trackball_step", 18).coerceIn(4, 48),
            keepScreenOn = p.getBoolean("def_awake", d.keepScreenOn),
            showLed = p.getBoolean("def_led", d.showLed),
        )
    }

    fun setDefaults(ctx: Context, s: VmSettings) = sp(ctx).edit()
        .putBoolean("def_gpu", s.gpu).putBoolean("def_jit", s.jit).putBoolean("def_proxy", s.netProxy)
        .putBoolean("def_nav", s.showNavBar).putBoolean("def_awake", s.keepScreenOn).putBoolean("def_led", s.showLed)
        .putString("def_nav_buttons", s.navButtons).putBoolean("def_trackball", s.trackball)
        .putBoolean("def_trackball_dpad", s.trackballDpad).putInt("def_trackball_step", s.trackballStepDp).apply()

    /** Контекст с выбранным языком — для attachBaseContext каждой активности. */
    /**
     * Language and theme of the app applied to an activity's resources. The theme goes into the night bits of
     * uiMode: values-night (window background), isSystemInDarkTheme and enableEdgeToEdge's status bar icons then
     * follow the app's choice — before, a dark app theme on a light system kept a white window background and dark,
     * invisible status bar icons.
     */
    fun wrap(base: Context): Context {
        val tag = language(base)
        val night = when (theme(base)) {
            THEME_LIGHT -> Configuration.UI_MODE_NIGHT_NO
            THEME_DARK -> Configuration.UI_MODE_NIGHT_YES
            else -> -1
        }
        if (tag.isEmpty() && night < 0) return base
        val cfg = Configuration(base.resources.configuration)
        if (tag.isNotEmpty()) {
            val loc = Locale.forLanguageTag(tag)
            Locale.setDefault(loc)
            cfg.setLocale(loc)
            cfg.setLayoutDirection(loc)
        }
        if (night >= 0) cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        return base.createConfigurationContext(cfg)
    }
}

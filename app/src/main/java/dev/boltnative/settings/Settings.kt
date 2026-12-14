package dev.boltnative.settings

import android.content.Context

/** App-wide settings. Per-game choices live in the Library entry. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("bolt", Context.MODE_PRIVATE)

    /** The PS2 button map for every game. */
    var globalButtons: dev.boltnative.input.ButtonMap
        get() = dev.boltnative.input.ButtonMap.decode(prefs.getString("buttons.global", null))
        set(v) = prefs.edit().putString("buttons.global", v.encode()).apply()

    /** A game's own button map, or null when it uses the global one. */
    fun gameButtons(gameId: String): dev.boltnative.input.ButtonMap? =
        prefs.getString("buttons.game.$gameId", null)?.let { dev.boltnative.input.ButtonMap.decode(it) }

    fun setGameButtons(gameId: String, map: dev.boltnative.input.ButtonMap?) {
        prefs.edit().apply { if (map == null) remove("buttons.game.$gameId") else putString("buttons.game.$gameId", map.encode()) }.apply()
    }

    fun buttonsFor(gameId: String): dev.boltnative.input.ButtonMap = gameButtons(gameId) ?: globalButtons

    /** Where an unsupported disc was found (for exporting what a port of it needs). */
    fun unsupportedPath(serial: String): String? = prefs.getString("unsupportedPath.$serial", null)
    fun setUnsupportedPath(serial: String, path: String) = prefs.edit().putString("unsupportedPath.$serial", path).apply()

    /** Discs found in the folder that Bolt recognizes but cannot port: "serial\ttitle\treason" lines. */
    var unsupportedFound: List<Triple<String, String, String>>
        get() = prefs.getString("unsupportedFound", "").orEmpty().lines().filter { it.isNotBlank() }.mapNotNull {
            val p = it.split('\t'); if (p.size == 3) Triple(p[0], p[1], p[2]) else null
        }
        set(v) = prefs.edit().putString("unsupportedFound", v.joinToString("\n") { "${it.first}\t${it.second}\t${it.third}" }).apply()

    /** Heavy setup steps (GOAL compilation, light probes) only while charging. */
    var buildOnlyWhileCharging: Boolean
        get() = prefs.getBoolean("buildOnlyWhileCharging2", false)
        set(v) = prefs.edit().putBoolean("buildOnlyWhileCharging2", v).apply()

    /** Driver package id used when a game has no override; null = system driver. */
    var defaultDriver: String?
        get() = prefs.getString("defaultDriver", null)
        set(v) = prefs.edit().putString("defaultDriver", v).apply()

    /** Thermal threshold the user wants to stay under, shown in the governor and the overlay. */
    var tempLimitC: Int
        get() = prefs.getInt("tempLimitC", 55)
        set(v) = prefs.edit().putInt("tempLimitC", v.coerceIn(45, 75)).apply()

    var showCompanion: Boolean
        get() = prefs.getBoolean("showCompanion", true)
        set(v) = prefs.edit().putBoolean("showCompanion", v).apply()

    var showOverlay: Boolean
        get() = prefs.getBoolean("showOverlay", false)
        set(v) = prefs.edit().putBoolean("showOverlay", v).apply()

    /** PS2-style ambient hum in the menus. */
    var menuAmbience: Boolean
        get() = prefs.getBoolean("menuAmbience", true)
        set(v) = prefs.edit().putBoolean("menuAmbience", v).apply()

    var bootAnimation: Boolean
        get() = prefs.getBoolean("bootAnimation", true)
        set(v) = prefs.edit().putBoolean("bootAnimation", v).apply()

    /** Package of the emulator app the user picked for tier C games (ARMSX2). */
    var emulatorPackage: String?
        get() = prefs.getString("emulatorPackage", null)
        set(v) = prefs.edit().putString("emulatorPackage", v).apply()

    /** The player's PS2 disc folder (a real path), scanned for portable games. */
    var isoFolder: String?
        get() = prefs.getString("isoFolder", null)
        set(v) = prefs.edit().putString("isoFolder", v).apply()
}

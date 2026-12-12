package dev.boltnative.settings

import android.content.Context

/** App-wide settings. Per-game choices live in the Library entry. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("bolt", Context.MODE_PRIVATE)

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

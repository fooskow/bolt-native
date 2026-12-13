package dev.boltnative.input

import android.app.Activity
import android.content.Context
import android.view.InputDevice
import android.view.KeyEvent
import java.io.File

/**
 * Applied in every SDL game activity (SDLActivity.dispatchKeyEvent, patched at build time): Bolt's
 * engines, SafeHouse's Sly games and its launcher. Reads the active map that Bolt writes before each
 * launch (files/bolt-buttons-active.txt), so it works in any of Bolt's processes.
 */
object ButtonRemap {
    const val ACTIVE_FILE = "bolt-buttons-active.txt"

    @Volatile private var table: Map<Int, Int> = emptyMap()
    @Volatile private var stamp = -1L

    private fun load(context: Context): Map<Int, Int> {
        val f = File(context.filesDir, ACTIVE_FILE)
        val m = if (f.exists()) f.lastModified() else 0L
        if (m != stamp) {
            stamp = m
            table = if (m == 0L) emptyMap() else runCatching { ButtonMap.parseTable(f.readText()) }.getOrDefault(emptyMap())
        }
        return table
    }

    /** The event the game should see; null when the key is dropped. */
    @JvmStatic
    fun remap(activity: Activity, event: KeyEvent): KeyEvent? {
        val src = event.source
        val pad = (src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
            (src and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD
        if (!pad) return event
        val t = load(activity)
        val to = t[event.keyCode] ?: return event
        if (to == 0) return null
        return KeyEvent(
            event.downTime, event.eventTime, event.action, to, event.repeatCount, event.metaState,
            event.deviceId, event.scanCode, event.flags, event.source,
        )
    }

    /** Called by Bolt before a launch: the game's own map, else the global one. */
    fun writeActive(context: Context, map: ButtonMap) {
        val f = File(context.filesDir, ACTIVE_FILE)
        if (map.isDefault) { f.delete(); return }
        f.writeText(ButtonMap.tableText(map))
    }
}

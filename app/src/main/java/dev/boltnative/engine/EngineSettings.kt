package dev.boltnative.engine

import java.io.File

/**
 * Bolt's per-game options (frame rate, quality profile) written into each engine's own settings
 * file right before every start, so a change on the game page applies at the next launch, before
 * or after the port: the options are never baked in at install time.
 *
 *  OpenGOAL (Jak 1-3)  <config>/OpenGOAL/<game>/settings/pc-settings.gc   (fps N)
 *  OpenRAC (Ratchet)   <data>/openrac-settings.ini, passed with --settings frame_rate, render_scale
 *  TwinPocket          files/game[/userdata]/ps2r.ini                      video.frame_rate (30|60)
 *  SafeHouse (Sly)     files/config/SafeHouse[/slyN]/Settings.ini           [Display] Frame Rate Limit, [Language] Language
 */
object EngineSettings {

    data class Options(val fps: Int, val profile: String, val renderer: String = "auto", val language: String = "auto")

    /** OpenGOAL's settings form: replaces `(fps N)`; a file not written yet is left to the game. */
    fun openGoal(text: String, o: Options): String =
        Regex("""\(fps\s+\d+\)""").replace(text) { "(fps ${o.fps})" }

    /** A flat `key = value` INI line, replaced in place or appended. */
    fun setFlat(text: String, key: String, value: String): String {
        val re = Regex("""(?m)^\s*""" + Regex.escape(key) + """\s*=.*$""")
        return if (re.containsMatchIn(text)) re.replace(text) { "$key = $value" }
        else text.trimEnd('\n') + (if (text.isBlank()) "" else "\n") + "$key = $value\n"
    }

    /** `key = value` inside `[section]`, replaced in place, inserted after the header, or appended with it. */
    fun setInSection(text: String, section: String, key: String, value: String): String {
        val lines = text.lines().toMutableList()
        if (lines.isNotEmpty() && lines.last().isEmpty()) lines.removeAt(lines.size - 1)
        var current = ""
        var header = -1
        for (i in lines.indices) {
            val t = lines[i].trim()
            if (t.startsWith("[") && t.endsWith("]")) {
                current = t.substring(1, t.length - 1).trim()
                if (current.equals(section, ignoreCase = true)) header = i
                continue
            }
            if (current.equals(section, ignoreCase = true) && !t.startsWith("#") && !t.startsWith(";")) {
                val k = t.substringBefore('=', "").trim()
                if (k.equals(key, ignoreCase = true)) {
                    lines[i] = "$key = $value"
                    return lines.joinToString("\n") + "\n"
                }
            }
        }
        if (header >= 0) lines.add(header + 1, "$key = $value")
        else {
            if (lines.isNotEmpty()) lines.add("")
            lines.add("[$section]")
            lines.add("$key = $value")
        }
        return lines.joinToString("\n") + "\n"
    }

    /** TwinPocket's ps2r.ini: a flat `video.frame_rate`, or `frame_rate` under `[video]` if written so. */
    fun twinPocket(text: String, o: Options): String {
        val fps = if (o.fps <= 30) "30" else "60"
        val flat = Regex("""(?m)^\s*video\.frame_rate\s*=""")
        val sectioned = Regex("""(?im)^\s*\[video]\s*$""")
        return if (!flat.containsMatchIn(text) && sectioned.containsMatchIn(text)) setInSection(text, "video", "frame_rate", fps)
        else setFlat(text, "video.frame_rate", fps)
    }

    fun openRac(text: String, o: Options): String {
        var t = setFlat(text, "frame_rate", o.fps.toString())
        t = setFlat(t, "render_scale", if (o.profile == "eco") "75" else "100")
        return t
    }

    fun safeHouse(text: String, o: Options, rendererChoice: Boolean = false): String {
        var t = setInSection(text, "Display", "Frame Rate Limit", o.fps.coerceAtLeast(30).toString())
        // Sly 2/3 ([Graphics] Renderer, sly2_settings.h): Sly 1 on Android always draws in OpenGL ES.
        if (rendererChoice) t = setInSection(t, "Graphics", "Renderer", when (o.renderer) {
            "vulkan" -> "Vulkan"
            "opengl" -> "OpenGL"
            else -> "Auto"
        })
        // Sly 2/3 ([Language] Language, sly2_settings.h): "Auto" (the console's language, then the title's menu) or
        // a language by its English name; one the disc lacks is ignored by the game.
        if (rendererChoice) t = setInSection(t, "Language", "Language",
            if (o.language == "auto" || o.language.isBlank()) "Auto" else o.language)
        return t
    }

    /**
     * SafeHouse's Vulkan driver choice (platform/android/vulkan_driver.h): files/drivers/selected.txt,
     * "<id>\n<library>\n<name>\n", empty for the system driver. Bolt's driver packages live in the
     * same folder with the same layout (files/drivers/<id>/), so the game's choice is written as is.
     */
    fun safeHouseDriver(filesDir: File, id: String?, library: String?, name: String?) {
        val f = File(filesDir, "drivers/selected.txt")
        f.parentFile?.mkdirs()
        if (id == null || library == null) f.writeText("") else f.writeText("$id\n$library\n${name ?: id}\n")
        // A crash marker from an earlier attempt would make SafeHouse fall back to the system driver.
        File(filesDir, "drivers/starting.txt").delete()
    }

    /** Edits a file in place (creating it when `create`), never failing the launch. */
    fun edit(file: File, create: Boolean, f: (String) -> String): Boolean = runCatching {
        if (!file.exists() && !create) return false
        file.parentFile?.mkdirs()
        val before = if (file.exists()) file.readText() else ""
        val after = f(before)
        if (after != before) file.writeText(after)
        true
    }.getOrDefault(false)
}

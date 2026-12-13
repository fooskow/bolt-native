package dev.boltnative.engine

import android.content.Context
import dev.boltnative.catalog.Game
import dev.boltnative.library.InstalledGame
import org.json.JSONObject
import java.io.File

/**
 * Sly 1-3 installed by Bolt's own setup worker with SafeHouse's extractor (the same command line
 * SafeHouse's launcher uses, launcher/backend.h install()), its progress and log read directly, and
 * SafeHouse's launcher.json updated afterwards the way its launcher does, so `--play` finds the
 * installation.
 */
class SafeHouseSetup(private val context: Context) {

    /** SafeHouse's folders on Android (platform/android/android_app.cpp sets XDG_* under files/). */
    private val installations get() = File(context.filesDir, "share/SafeHouse/installations")
    private val launcherJson get() = File(context.filesDir, "config/SafeHouse/launcher.json")

    /** "NTSC-U" / "PAL" / "NTSC-J" / "NTSC-K" (catalog) -> SafeHouse's region keys. */
    fun regionKey(region: String?): String = when (region?.uppercase()) {
        "PAL" -> "europe"
        "NTSC-J" -> "japan"
        "NTSC-K" -> "korea"
        else -> "usa"
    }

    /** The folder this disc installs into: the game's own folder, or <game>-<region> beside another region's. */
    fun targetDir(key: String, region: String): File {
        val base = File(installations, key)
        val manifest = File(base, "installation.json")
        if (!manifest.isFile) return base
        val existing = runCatching { JSONObject(manifest.readText()).optString("region") }.getOrDefault("")
        return if (existing.isEmpty() || regionKey(normalize(existing)) == region) base else File(installations, "$key-$region")
    }

    private fun normalize(r: String) = when {
        r.startsWith("Europe", true) || r.equals("PAL", true) -> "PAL"
        r.startsWith("Japan", true) || r.equals("NTSC-J", true) -> "NTSC-J"
        r.startsWith("Korea", true) || r.equals("NTSC-K", true) -> "NTSC-K"
        else -> "NTSC-U"
    }

    fun arguments(game: Game, inst: InstalledGame, iso: String, region: String): Pair<Array<String>, File> {
        val key = game.engineGame ?: game.id
        val target = targetDir(key, region)
        val args = mutableListOf<String>()
        if (key != "sly1") args += listOf("--game", key)
        args += listOf("--iso", iso, "--output", target.path, "--non-interactive", "--progress=jsonl")
        if (key == "sly2") args += listOf("--languages-dir", File(installations, "sly2-languages").path)
        target.parentFile?.mkdirs()
        return args.toTypedArray() to target
    }

    /** What SafeHouse's launcher records after an install (backend.h install()). */
    fun recordInstall(key: String, region: String, target: File, iso: String) {
        val f = launcherJson
        f.parentFile?.mkdirs()
        val cfg = runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
        if (target == File(installations, key)) {
            cfg.put(when (key) { "sly1" -> "iso_path"; "sly3" -> "sly3_iso_path"; else -> "sly2_iso_path" }, iso)
        }
        val isos = cfg.optJSONObject("region_isos") ?: JSONObject()
        val per = isos.optJSONObject(key) ?: JSONObject()
        per.put(region, iso)
        isos.put(key, per)
        cfg.put("region_isos", isos)
        val regions = cfg.optJSONObject("regions") ?: JSONObject()
        regions.put(key, region)
        cfg.put("regions", regions)
        val tmp = File(f.path + ".bolt")
        tmp.writeText(cfg.toString(2))
        tmp.renameTo(f)
    }

    fun installed(target: File) = File(target, "installation.json").isFile
}

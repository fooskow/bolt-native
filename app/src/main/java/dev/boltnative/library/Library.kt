package dev.boltnative.library

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class InstallState { NOT_SET_UP, QUEUED, SETTING_UP, READY, FAILED }

/** A disc the user imported, and what Bolt has done with it. */
data class InstalledGame(
    val gameId: String,
    val discPath: String,
    val serial: String,
    /** Engine disc version key (OpenRAC "ntsc"/"pal"/...), null when the engine has none. */
    val version: String?,
    val elfCrc32: String,
    val state: InstallState = InstallState.NOT_SET_UP,
    val failure: String? = null,
    /** Driver package id for this game; null = the app default. "system" = force system driver. */
    val driverOverride: String? = null,
    val profile: String = "balanced",
    val targetFps: Int = 60,
    val lastPlayedMs: Long = 0,
    val playMinutes: Long = 0,
    /** Porting progress while SETTING_UP: 0..1, or -1 when the current step gives no measure. */
    val progress: Float = 0f,
    /** What the porting is doing now ("Passo 2/3 · Conversione livelli"). */
    val progressLabel: String? = null,
    /** Sly 2/3 (SafeHouse): "auto", "vulkan" or "opengl". */
    val renderer: String = "auto",
    /** Sly 2/3 (SafeHouse): "auto" or a language of the disc ("Italian", "English", ...: Settings.ini [Language]). */
    val language: String = "auto",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("gameId", gameId).put("discPath", discPath).put("serial", serial)
        .put("version", version ?: JSONObject.NULL).put("elfCrc32", elfCrc32)
        .put("state", state.name).put("failure", failure ?: JSONObject.NULL)
        .put("driverOverride", driverOverride ?: JSONObject.NULL)
        .put("profile", profile).put("targetFps", targetFps)
        .put("lastPlayedMs", lastPlayedMs).put("playMinutes", playMinutes)
        .put("progress", progress.toDouble()).put("progressLabel", progressLabel ?: JSONObject.NULL)
        .put("renderer", renderer)
        .put("language", language)

    companion object {
        fun fromJson(o: JSONObject) = InstalledGame(
            gameId = o.getString("gameId"),
            discPath = o.getString("discPath"),
            serial = o.optString("serial"),
            version = if (o.isNull("version")) null else o.optString("version"),
            elfCrc32 = o.optString("elfCrc32"),
            state = runCatching { InstallState.valueOf(o.optString("state")) }.getOrDefault(InstallState.NOT_SET_UP),
            failure = if (o.isNull("failure")) null else o.optString("failure"),
            driverOverride = if (o.isNull("driverOverride")) null else o.optString("driverOverride"),
            profile = o.optString("profile", "balanced"),
            targetFps = o.optInt("targetFps", 60),
            lastPlayedMs = o.optLong("lastPlayedMs"),
            playMinutes = o.optLong("playMinutes"),
            progress = o.optDouble("progress", 0.0).toFloat(),
            progressLabel = if (o.isNull("progressLabel")) null else o.optString("progressLabel"),
            renderer = o.optString("renderer", "auto"),
            language = o.optString("language", "auto"),
        )
    }
}

/**
 * The user's library, persisted as files/library.json. Small (tens of entries), so it is read and
 * written whole; writes go to a temp file and are renamed so a crash never leaves it half-written.
 * Listeners let the UI observe changes without a database.
 */
class Library(context: Context) {
    private val file = File(context.filesDir, "library.json")
    private val lock = Any()
    private var games: MutableMap<String, InstalledGame> = load()
    private var manualSerials: MutableMap<String, String> = loadManual()
    private val listeners = mutableListOf<() -> Unit>()

    val root: File = context.filesDir
    val discsDir: File get() = File(root, "discs").apply { mkdirs() }
    fun engineDir(engine: String, gameId: String) = File(root, "engines/$engine/$gameId").apply { mkdirs() }
    fun dataDir(gameId: String) = File(root, "data/$gameId").apply { mkdirs() }
    fun configDir(gameId: String) = File(root, "config/$gameId").apply { mkdirs() }
    fun logFile(gameId: String) = File(root, "logs/$gameId-setup.log").apply { parentFile?.mkdirs() }
    fun telemetryFile(gameId: String) = File(root, "companion/$gameId.bin").apply { parentFile?.mkdirs() }

    fun all(): List<InstalledGame> = synchronized(lock) { games.values.sortedByDescending { it.lastPlayedMs } }
    fun get(gameId: String): InstalledGame? = synchronized(lock) { games[gameId] }

    /**
     * Re-reads the file. The launcher and the ":game" process each hold a Library; every write
     * re-reads first (read-modify-write) and the launcher reloads when it comes back to the front.
     */
    fun reload() {
        synchronized(lock) {
            games = load()
            manualSerials = loadManual()
        }
        notifyChanged()
    }

    fun put(g: InstalledGame) {
        synchronized(lock) {
            games = load()
            games[g.gameId] = g
            save()
        }
        notifyChanged()
    }

    fun update(gameId: String, f: (InstalledGame) -> InstalledGame) {
        synchronized(lock) {
            games = load()
            val cur = games[gameId] ?: return
            games[gameId] = f(cur)
            save()
        }
        notifyChanged()
    }

    fun remove(gameId: String) {
        synchronized(lock) {
            games = load()
            games.remove(gameId)
            save()
        }
        notifyChanged()
    }

    /** A disc whose serial is not in the catalog, associated by hand: remembered per serial. */
    fun rememberManualSerial(serial: String, gameId: String) {
        synchronized(lock) {
            manualSerials[serial] = gameId
            save()
        }
    }

    fun manualGameFor(serial: String): String? = synchronized(lock) { manualSerials[serial] }

    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners += l }
    fun removeListener(l: () -> Unit) = synchronized(listeners) { listeners -= l }
    private fun notifyChanged() = synchronized(listeners) { listeners.toList() }.forEach { it() }

    private fun load(): MutableMap<String, InstalledGame> {
        if (!file.exists()) return linkedMapOf()
        return runCatching {
            val arr = JSONObject(file.readText()).getJSONArray("games")
            (0 until arr.length()).map { InstalledGame.fromJson(arr.getJSONObject(it)) }
                .associateBy { it.gameId }.toMutableMap()
        }.getOrElse { linkedMapOf() }
    }

    private fun loadManual(): MutableMap<String, String> {
        if (!file.exists()) return linkedMapOf()
        return runCatching {
            val o = JSONObject(file.readText()).optJSONObject("manualSerials") ?: JSONObject()
            o.keys().asSequence().associateWith { o.getString(it) }.toMutableMap()
        }.getOrElse { linkedMapOf() }
    }

    private fun save() {
        val arr = JSONArray()
        games.values.forEach { arr.put(it.toJson()) }
        val manual = JSONObject()
        manualSerials.forEach { (k, v) -> manual.put(k, v) }
        val tmp = File(file.parentFile, "library.json.tmp")
        tmp.writeText(JSONObject().put("format", 1).put("games", arr).put("manualSerials", manual).toString(2))
        tmp.renameTo(file)
    }
}

package dev.boltnative.library

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import dev.boltnative.Bolt
import dev.boltnative.catalog.Catalog
import dev.boltnative.catalog.Game
import dev.boltnative.core.NativeCore
import org.json.JSONObject
import java.io.File

/**
 * The player's PS2 disc folder: Bolt looks inside it and shows which games it can port, as Peanuts
 * Native does with a dumps folder. Disc images are read in place (All files access), never copied:
 * a PS2 disc is 4-8 GB and the engines read it by path. Only an engine that needs a plain ISO gets
 * a converted copy, in Bolt's own folder, during setup.
 */
class FolderScanner(private val context: Context) {

    data class Found(
        val file: File,
        val serial: String,
        /** The catalog game this disc is, or null for a PS2 disc Bolt has no port for. */
        val game: Game?,
        val version: String?,
        val elfCrc32: String,
        /** Already in the library with this very disc. */
        val alreadyAdded: Boolean,
    )

    sealed interface Result {
        data class Ok(val found: List<Found>, val skipped: Int) : Result
        data class NeedsAccess(val reason: String) : Result
        data class Failed(val reason: String) : Result
    }

    /** All files access: the engines open the disc by path in their own processes. */
    fun hasAccess(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    /**
     * The real path behind a folder picked with Android's folder picker (primary storage or an SD
     * card), when Bolt has All files access to read it directly.
     */
    fun pathOf(tree: Uri): File? {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return null
        val volume = docId.substringBefore(':')
        val rel = docId.substringAfter(':', "")
        val base = if (volume.equals("primary", ignoreCase = true)) {
            Environment.getExternalStorageDirectory()
        } else {
            File("/storage/$volume")
        }
        return if (rel.isEmpty()) base else File(base, rel)
    }

    fun scan(folder: File, onProgress: (Int, Int, String) -> Unit = { _, _, _ -> }): Result {
        if (!hasAccess()) {
            return Result.NeedsAccess("Per leggere i dischi dalla cartella senza copiarli (4-8 GB l'uno), Bolt ha bisogno dell'accesso a tutti i file.")
        }
        if (!folder.isDirectory) return Result.Failed("Cartella non trovata: ${folder.path}")
        val candidates = folder.walkTopDown().maxDepth(4)
            .filter { it.isFile && it.extension.lowercase() in DISC_EXTENSIONS }
            // A .bin described by a .cue is read through the .bin; a lone .cue is skipped.
            .filterNot { it.extension.equals("cue", ignoreCase = true) }
            .toList()
        val out = mutableListOf<Found>()
        var skipped = 0
        candidates.forEachIndexed { i, f ->
            onProgress(i, candidates.size, f.name)
            val json = runCatching { JSONObject(NativeCore.identifyDisc(f.path)) }.getOrNull()
            if (json == null || json.has("error") || !json.optBoolean("ps2")) {
                skipped++
                return@forEachIndexed
            }
            val serial = Catalog.normalizeSerial(json.getString("serial"))
            val match = Bolt.catalog.match(serial)
            val game = match?.game ?: Bolt.library.manualGameFor(serial)?.let { Bolt.catalog.game(it) }
            out += Found(
                file = f,
                serial = serial,
                game = game,
                version = match?.serial?.version,
                elfCrc32 = json.optString("elfCrc32"),
                alreadyAdded = game != null && Bolt.library.get(game.id)?.discPath == f.path,
            )
        }
        onProgress(candidates.size, candidates.size, "")
        // Several discs of one game (regions, revisions): keep the first, in a stable order.
        val byGame = out.filter { it.game != null }.groupBy { it.game!!.id }.map { it.value.first() }
        return Result.Ok(byGame + out.filter { it.game == null }, skipped)
    }

    /** Adds every portable game found (not yet in the library) with its disc read in place. */
    fun addAll(found: List<Found>): Int {
        var n = 0
        for (f in found) {
            val game = f.game ?: continue
            // Only games Bolt can port today: a port still in development is not offered.
            if (game.tier == dev.boltnative.catalog.Tier.SOON) continue
            if (f.alreadyAdded) continue
            if (Bolt.library.get(game.id)?.discPath?.let { File(it).exists() } == true) continue
            val old = Bolt.library.get(game.id)
            Bolt.library.put(
                InstalledGame(
                    gameId = game.id,
                    discPath = f.file.path,
                    serial = f.serial,
                    version = f.version,
                    elfCrc32 = f.elfCrc32,
                    profile = old?.profile ?: game.defaults.profile,
                    targetFps = old?.targetFps ?: game.defaults.fps,
                    driverOverride = old?.driverOverride,
                    playMinutes = old?.playMinutes ?: 0,
                )
            )
            n++
        }
        return n
    }

    companion object {
        val DISC_EXTENSIONS = setOf("iso", "bin", "cso", "chd", "cue")
    }
}

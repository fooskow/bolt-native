package dev.boltnative.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dev.boltnative.catalog.Catalog
import dev.boltnative.catalog.Game
import dev.boltnative.core.NativeCore
import org.json.JSONObject
import java.io.File

/**
 * Brings a disc image picked with the system file picker into the app's storage and identifies it.
 *
 * Android's picker gives a stream, not a path, and engines read the disc for as long as they run,
 * so the image is copied once into files/discs/ (after a free-space check). The copy keeps its
 * format: Bolt's reader handles ISO, BIN/CUE, CSO and CHD; engines that need a plain ISO get one
 * converted at setup time (EngineInstaller).
 */
class DiscImporter(private val context: Context, private val library: Library, private val catalog: Catalog) {

    data class Identity(
        val serial: String,
        val boot: String,
        val volume: String,
        val format: String,
        val ps2: Boolean,
        val elfCrc32: String,
        val fileSize: Long,
    )

    sealed interface Result {
        data class Matched(val game: Game, val version: String?, val identity: Identity, val disc: File) : Result
        /** Readable PS2 disc, serial not in the catalog: the UI asks which game it is. */
        data class Unknown(val identity: Identity, val disc: File) : Result
        data class Failed(val reason: String) : Result
    }

    fun import(uri: Uri, onProgress: (Long, Long) -> Boolean): Result {
        val name = displayName(uri) ?: "disc-${System.currentTimeMillis()}.iso"
        val size = sizeOf(uri)
        val free = library.discsDir.usableSpace
        if (size > 0 && size + 256L * 1024 * 1024 > free) {
            return Result.Failed("Spazio insufficiente: servono ${mb(size)} MB, liberi ${mb(free)} MB")
        }
        val dest = File(library.discsDir, sanitize(name))
        val part = File(dest.path + ".part")
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "impossibile aprire il file" }
                part.outputStream().buffered(1 shl 20).use { out ->
                    val buf = ByteArray(1 shl 20)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (!onProgress(done, size)) {
                            part.delete()
                            return Result.Failed("Importazione annullata")
                        }
                    }
                }
            }
            if (!part.renameTo(dest)) return Result.Failed("Impossibile salvare il disco")
        } catch (e: Exception) {
            part.delete()
            return Result.Failed("Copia fallita: ${e.message}")
        }
        // A .cue alone is useless without its .bin: tell the user instead of failing later.
        if (dest.extension.equals("cue", ignoreCase = true)) {
            return Result.Failed("Hai scelto un .cue: importa il file .bin (o converti il disco in CHD/ISO)")
        }
        return identify(dest)
    }

    fun identify(disc: File): Result {
        val json = JSONObject(NativeCore.identifyDisc(disc.path))
        if (json.has("error")) return Result.Failed("Disco non riconosciuto: ${json.getString("error")}")
        val id = Identity(
            serial = json.getString("serial"),
            boot = json.optString("boot"),
            volume = json.optString("volume"),
            format = json.optString("format"),
            ps2 = json.optBoolean("ps2"),
            elfCrc32 = json.optString("elfCrc32"),
            fileSize = json.optLong("fileSize"),
        )
        if (!id.ps2) return Result.Failed("È un disco PS1 (${id.serial}): Bolt Native è per la PS2")
        catalog.match(id.serial)?.let { return Result.Matched(it.game, it.serial.version, id, disc) }
        library.manualGameFor(Catalog.normalizeSerial(id.serial))?.let { gid ->
            catalog.game(gid)?.let { return Result.Matched(it, null, id, disc) }
        }
        return Result.Unknown(id, disc)
    }

    /** Adds (or replaces) the library entry for an identified disc. */
    fun register(game: Game, version: String?, identity: Identity, disc: File) {
        val old = library.get(game.id)
        // Only Bolt's own copies are deleted: a disc read in place from the player's folder is theirs.
        if (old != null && old.discPath != disc.path) {
            File(old.discPath).takeIf { it.exists() && it.parentFile?.canonicalPath == library.discsDir.canonicalPath }?.delete()
        }
        library.put(
            InstalledGame(
                gameId = game.id,
                discPath = disc.path,
                serial = Catalog.normalizeSerial(identity.serial),
                version = version,
                elfCrc32 = identity.elfCrc32,
                profile = old?.profile ?: game.defaults.profile,
                targetFps = old?.targetFps ?: game.defaults.fps,
                driverOverride = old?.driverOverride,
                playMinutes = old?.playMinutes ?: 0,
            )
        )
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun sizeOf(uri: Uri): Long =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L

    private fun sanitize(name: String): String =
        name.map { if (it.isLetterOrDigit() || it in "._-() ") it else '_' }.joinToString("").take(120)

    private fun mb(b: Long) = b / (1024 * 1024)
}

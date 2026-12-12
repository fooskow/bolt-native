package dev.boltnative.drivers

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dev.boltnative.settings.Settings
import java.io.File
import java.util.zip.ZipInputStream

/**
 * GPU driver packages in app-private storage (files/drivers/<id>/). Never on shared storage:
 * dlopen refuses libraries that other apps could write, which is also the safe thing to do.
 *
 * Import accepts what people actually download for the Thor:
 *  - AdrenoTools packages (.zip with meta.json + the driver .so), e.g. StevenMXZ's
 *    Adreno-Tools-Drivers releases or K11MCH1's Turnip builds;
 *  - a bare Turnip library (.so), wrapped with a generated meta.json.
 *
 * Per-game choice with automatic fallback: CrashGuard records the last driver that started a
 * game cleanly; a crash during startup with a new driver makes the next launch use that one.
 */
class DriverManager(private val context: Context, private val settings: Settings) {

    val root: File = File(context.filesDir, "drivers").apply { mkdirs() }

    data class Installed(val meta: DriverMeta, val dir: File) {
        val libraryFile: File get() = File(dir, meta.libraryName)
    }

    fun list(): List<Installed> =
        root.listFiles { f -> f.isDirectory }.orEmpty().mapNotNull { dir ->
            val meta = File(dir, "meta.json")
            if (!meta.exists()) return@mapNotNull null
            runCatching { Installed(DriverMeta.parse(dir.name, meta.readText()), dir) }.getOrNull()
                ?.takeIf { it.libraryFile.exists() }
        }.sortedBy { it.meta.name.lowercase() }

    fun get(id: String?): Installed? = if (id == null || id == SYSTEM) null else list().firstOrNull { it.meta.id == id }

    /** The driver a game should start with: override > default; SYSTEM or missing -> null. */
    fun resolveFor(override: String?): Installed? = when (override) {
        SYSTEM -> null
        null -> get(settings.defaultDriver)
        else -> get(override) ?: get(settings.defaultDriver)
    }

    fun delete(id: String) {
        File(root, id).takeIf { it.parentFile == root }?.deleteRecursively()
        if (settings.defaultDriver == id) settings.defaultDriver = null
    }

    /** @return the installed package, or throws IllegalArgumentException with a readable reason. */
    fun import(uri: Uri): Installed {
        val name = displayName(uri) ?: "driver"
        return when {
            name.endsWith(".zip", ignoreCase = true) -> importZip(uri, name)
            name.endsWith(".so", ignoreCase = true) -> importBare(uri, name)
            else -> throw IllegalArgumentException("Formato non supportato: scegli uno .zip AdrenoTools o un file .so")
        }
    }

    private fun importZip(uri: Uri, name: String): Installed {
        val staging = File(root, ".staging-${System.nanoTime()}").apply { mkdirs() }
        try {
            var metaText: String? = null
            val libs = mutableListOf<String>()
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Impossibile aprire il file" }
                ZipInputStream(input.buffered()).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        if (e.isDirectory) continue
                        // Packages are flat; take the file name only (no zip-slip).
                        val fileName = e.name.substringAfterLast('/')
                        when {
                            fileName == "meta.json" -> metaText = zip.readBytes().toString(Charsets.UTF_8)
                            fileName.endsWith(".so") && DriverMeta.isSafeLibraryName(fileName) -> {
                                File(staging, fileName).outputStream().use { zip.copyTo(it) }
                                libs += fileName
                            }
                        }
                    }
                }
            }
            require(libs.isNotEmpty()) { "Lo zip non contiene una libreria driver (.so)" }
            val provisional = metaText?.let { DriverMeta.parse("tmp", it) }
                ?: DriverMeta.forBareLibrary("tmp", libs.first())
            require(provisional.libraryName in libs) { "meta.json indica ${provisional.libraryName}, che non è nello zip" }
            val id = uniqueId(DriverMeta.slug(provisional.name.ifBlank { name.removeSuffix(".zip") }))
            val meta = provisional.copy(id = id)
            File(staging, "meta.json").writeText(meta.toJson())
            val dest = File(root, id)
            require(staging.renameTo(dest)) { "Impossibile installare il driver" }
            return Installed(meta, dest)
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    private fun importBare(uri: Uri, name: String): Installed {
        require(DriverMeta.isSafeLibraryName(name)) { "Nome file non valido: $name" }
        val id = uniqueId(DriverMeta.slug(name.removeSuffix(".so")))
        val dir = File(root, id).apply { mkdirs() }
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Impossibile aprire il file" }
            File(dir, name).outputStream().use { input.copyTo(it) }
        }
        val meta = DriverMeta.forBareLibrary(id, name)
        File(dir, "meta.json").writeText(meta.toJson())
        return Installed(meta, dir)
    }

    private fun uniqueId(base: String): String {
        var id = base
        var n = 2
        while (File(root, id).exists()) id = "$base-${n++}"
        return id
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    companion object {
        /** Per-game override meaning "always the system driver". */
        const val SYSTEM = "system"
    }
}

package dev.boltnative.drivers

import org.json.JSONObject

/**
 * A GPU driver package as installed in files/drivers/<id>/: the driver library plus a meta.json in
 * AdrenoTools' format (the same packages Yuzu-derived emulators, Winlator and OpenRAC load).
 * A bare .so dropped in is wrapped with a generated meta.json.
 */
data class DriverMeta(
    val id: String,
    val name: String,
    val description: String,
    val author: String,
    val vendor: String,
    val driverVersion: String,
    val packageVersion: String,
    val libraryName: String,
    val minApi: Int,
) {
    fun toJson(): String = JSONObject()
        .put("schemaVersion", 1)
        .put("name", name)
        .put("description", description)
        .put("author", author)
        .put("vendor", vendor)
        .put("driverVersion", driverVersion)
        .put("packageVersion", packageVersion)
        .put("libraryName", libraryName)
        .put("minApi", minApi)
        .toString(2)

    companion object {
        /** Parses an AdrenoTools meta.json. Throws IllegalArgumentException with a readable reason. */
        fun parse(id: String, json: String): DriverMeta {
            val o = try {
                JSONObject(json)
            } catch (e: Exception) {
                throw IllegalArgumentException("meta.json non valido: ${e.message}")
            }
            val lib = o.optString("libraryName")
            require(lib.isNotBlank()) { "meta.json senza libraryName" }
            require(isSafeLibraryName(lib)) { "nome libreria non valido: $lib" }
            return DriverMeta(
                id = id,
                name = o.optString("name", lib),
                description = o.optString("description"),
                author = o.optString("author"),
                vendor = o.optString("vendor"),
                driverVersion = o.optString("driverVersion"),
                packageVersion = o.optString("packageVersion"),
                libraryName = lib,
                minApi = o.optInt("minApi", 28),
            )
        }

        /** meta for a bare driver library, e.g. "libvulkan_freedreno.so" from a Turnip build. */
        fun forBareLibrary(id: String, fileName: String): DriverMeta {
            require(isSafeLibraryName(fileName)) { "nome libreria non valido: $fileName" }
            val pretty = fileName.removePrefix("lib").removeSuffix(".so").replace('_', ' ')
            return DriverMeta(id, pretty, "Importato come libreria singola", "", "", "", "", fileName, 28)
        }

        /**
         * Only a plain file name ending in .so: the name is passed to dlopen through
         * libadrenotools, and a package must never point outside its own folder.
         */
        fun isSafeLibraryName(name: String): Boolean =
            name.endsWith(".so") && name.length in 4..128 &&
                name.none { it == '/' || it == '\\' || it.isWhitespace() } && name != ".." && !name.startsWith(".")

        /** Folder id from a display name: "Turnip v39 (StevenMXZ)" -> "turnip-v39-stevenmxz". */
        fun slug(name: String): String {
            val s = name.lowercase().map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
                .replace(Regex("-+"), "-").trim('-')
            return s.ifEmpty { "driver" }.take(48)
        }
    }
}

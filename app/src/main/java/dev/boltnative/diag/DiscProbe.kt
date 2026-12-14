package dev.boltnative.diag

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * What porting a disc release that no engine knows yet needs from the user's own disc, packed in one
 * zip in Download/Bolt Native: the boot executable (its addresses are what a port maps), SYSTEM.CNF
 * and the ISO 9660 root directory (each file's sector and size: where the game data starts).
 * No game data beyond the executable: the data files stay on the disc.
 */
object DiscProbe {
    private const val SECTOR = 2048L

    data class RootFile(val name: String, val lba: Long, val size: Long)

    class Result(val zipName: String, val boot: String, val files: Int)

    fun export(context: Context, iso: File, label: String): Result {
        require(iso.extension.equals("iso", true)) { "Serve il disco in formato .iso (questo è .${iso.extension})" }
        RandomAccessFile(iso, "r").use { f ->
            val pvd = read(f, 16 * SECTOR, SECTOR.toInt())
            require(String(pvd, 1, 5, Charsets.US_ASCII) == "CD001") { "Non è un'immagine ISO 9660" }
            val volumeBlocks = le32(pvd, 80)
            val rootLba = le32(pvd, 156 + 2)
            val rootSize = le32(pvd, 156 + 10)
            val root = rootFiles(read(f, rootLba * SECTOR, rootSize.toInt().coerceAtMost(64 * SECTOR.toInt())))
            val cnf = root.firstOrNull { it.name == "SYSTEM.CNF" } ?: error("SYSTEM.CNF non trovato")
            val cnfText = String(read(f, cnf.lba * SECTOR, cnf.size.toInt()), Charsets.US_ASCII)
            val bootName = Regex("""cdrom0:\\([^;\r\n]+)""").find(cnfText)?.groupValues?.get(1)
                ?: error("BOOT2 non trovato in SYSTEM.CNF")
            val boot = root.firstOrNull { it.name == bootName } ?: error("$bootName non trovato")
            require(boot.size in 0x1000..0x800000) { "Eseguibile di dimensione inattesa" }
            val elf = read(f, boot.lba * SECTOR, boot.size.toInt())
            val crc = CRC32().apply { update(elf) }.value
            val info = JSONObject()
                .put("label", label)
                .put("image", iso.name)
                .put("image_size", iso.length())
                .put("volume_blocks", volumeBlocks)
                .put("boot", JSONObject().put("name", bootName).put("size", elf.size)
                    .put("crc32", "%08x".format(crc)).put("sha1", hex("SHA-1", elf)))
                .put("system_cnf", cnfText)
                .put("root", JSONArray().apply {
                    root.forEach { put(JSONObject().put("name", it.name).put("lba", it.lba).put("size", it.size)) }
                })
            val zipName = "bolt-probe-${bootName.replace('.', '_')}.zip"
            writeZip(context, zipName) { zip ->
                zip.entry("disc.json", info.toString(2).toByteArray())
                zip.entry(bootName, elf)
                zip.entry("SYSTEM.CNF", cnfText.toByteArray(Charsets.US_ASCII))
            }
            return Result(zipName, bootName, root.size)
        }
    }

    private fun rootFiles(dir: ByteArray): List<RootFile> {
        val out = ArrayList<RootFile>()
        var o = 0
        while (o < dir.size) {
            val len = dir[o].toInt() and 0xFF
            if (len == 0) { o = ((o / SECTOR.toInt()) + 1) * SECTOR.toInt(); continue }
            if (o + len > dir.size || len < 34) break
            val nameLen = dir[o + 32].toInt() and 0xFF
            var name = String(dir, o + 33, nameLen, Charsets.US_ASCII)
            name = name.substringBefore(';')
            val flags = dir[o + 25].toInt()
            if (nameLen > 1 && (flags and 2) == 0) out += RootFile(name, le32(dir, o + 2), le32(dir, o + 10))
            o += len
        }
        return out
    }

    private fun read(f: RandomAccessFile, at: Long, n: Int): ByteArray {
        val b = ByteArray(n)
        f.seek(at)
        f.readFully(b)
        return b
    }

    private fun le32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)

    private fun hex(alg: String, b: ByteArray) =
        MessageDigest.getInstance(alg).digest(b).joinToString("") { "%02x".format(it) }

    private fun ZipOutputStream.entry(name: String, data: ByteArray) {
        putNextEntry(ZipEntry(name)); write(data); closeEntry()
    }

    private fun writeZip(context: Context, name: String, body: (ZipOutputStream) -> Unit) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Bolt Native")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Impossibile creare il file in Download")
        context.contentResolver.openOutputStream(uri)!!.use { ZipOutputStream(it).use(body) }
    }
}

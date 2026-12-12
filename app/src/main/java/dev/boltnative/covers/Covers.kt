package dev.boltnative.covers

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import dev.boltnative.Bolt
import dev.boltnative.catalog.Catalog
import dev.boltnative.catalog.Game
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Game covers, as PCSX2's cover downloader gets them: by disc serial from the public
 * xlenore/ps2-covers collection. Nothing is shipped in the APK: a cover is downloaded once, on the
 * device, into files/covers/<SERIAL>.jpg. A serial with no cover is remembered for a week so the
 * library does not ask again on every start.
 */
object Covers {
    private const val BASE = "https://raw.githubusercontent.com/xlenore/ps2-covers/main/covers/default/"
    private const val MISSING_RETRY_MS = 7L * 24 * 3600 * 1000
    private val memory = LruCache<String, ImageBitmap>(64)

    /** The disc the player imported, else the first serial in the catalog. */
    fun serialFor(game: Game): String? =
        Bolt.library.get(game.id)?.serial ?: game.serials.firstOrNull()?.serial?.let { Catalog.normalizeSerial(it) }

    suspend fun load(context: Context, serial: String): ImageBitmap? = withContext(Dispatchers.IO) {
        memory.get(serial)?.let { return@withContext it }
        val dir = File(context.filesDir, "covers").apply { mkdirs() }
        val file = File(dir, "$serial.jpg")
        val missing = File(dir, "$serial.missing")
        if (!file.exists()) {
            if (missing.exists() && System.currentTimeMillis() - missing.lastModified() < MISSING_RETRY_MS) {
                return@withContext null
            }
            if (!download(BASE + serial + ".jpg", file)) {
                missing.writeText("")
                return@withContext null
            }
            missing.delete()
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
        val bmp = runCatching { BitmapFactory.decodeFile(file.path, opts) }.getOrNull()
        if (bmp == null) {
            file.delete()
            return@withContext null
        }
        bmp.asImageBitmap().also { memory.put(serial, it) }
    }

    private fun download(url: String, dest: File): Boolean {
        val part = File(dest.path + ".part")
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 15000
            c.setRequestProperty("User-Agent", "BoltNative")
            if (c.responseCode != 200) {
                c.disconnect()
                return false
            }
            c.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
            c.disconnect()
            part.length() > 1024 && part.renameTo(dest)
        } catch (_: Exception) {
            part.delete()
            false
        }
    }
}

/** The game's cover, cropped to the box; `fallback` while it loads or when there is none. */
@Composable
fun GameCover(game: Game, modifier: Modifier = Modifier, fallback: @Composable () -> Unit) {
    val context = LocalContext.current
    val serial = remember(game.id, Bolt.library.get(game.id)?.serial) { Covers.serialFor(game) }
    val image by produceState<ImageBitmap?>(null, serial) {
        value = serial?.let { Covers.load(context, it) }
    }
    val img = image
    if (img != null) {
        Image(bitmap = img, contentDescription = game.title, contentScale = ContentScale.Crop, modifier = modifier)
    } else {
        Box(modifier, contentAlignment = Alignment.Center) { fallback() }
    }
}

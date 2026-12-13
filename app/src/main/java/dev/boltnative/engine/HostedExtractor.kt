package dev.boltnative.engine

import android.content.Context
import java.io.InputStream

/**
 * A hosted engine's installer run by Bolt itself (SafeHouse's cane-extractor in its own service
 * process), with its output read by Bolt: no foreign launcher window in between. Implemented next to
 * SafeHouse's Java layer (org.safehouse.android.BoltExtractorHost), found by name so Bolt builds
 * without it too.
 */
interface HostedExtractor {
    /** Starts the extractor with these arguments (without the program name). */
    fun start(context: Context, arguments: Array<String>): Session

    interface Session {
        /** The extractor's standard output and error, line by line. */
        val output: InputStream
        /** Waits for the end: the exit code, or null when the process died without one (with why in [deathReason]). */
        fun waitFor(timeoutMs: Long): Int?
        fun isAlive(): Boolean
        val deathReason: String?
        fun cancel()
    }

    companion object {
        fun load(): HostedExtractor? = runCatching {
            Class.forName("org.safehouse.android.BoltExtractorHost").getDeclaredConstructor().newInstance() as HostedExtractor
        }.getOrNull()
    }
}

package dev.boltnative.companion

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads the telemetry block an engine publishes (layout: app/src/main/cpp/include/bolt/telemetry.h).
 * The writer uses a seqlock: an odd sequence means "being written". A reader copies the block and
 * accepts it only if the sequence was even and unchanged across the copy.
 */
object Telemetry {
    const val MAGIC = 0x544C4F42 // "BOLT"
    const val VERSION = 1
    const val MAX_COUNTERS = 24
    const val KEY_LEN = 24
    const val TEXT_LEN = 48
    const val SIZE = 24 + 16 + TEXT_LEN + TEXT_LEN + 32 * MAX_COUNTERS // 904

    private const val OFF_MAGIC = 0
    private const val OFF_VERSION = 4
    private const val OFF_SEQ = 8
    private const val OFF_COUNT = 12
    private const val OFF_UPDATED = 16
    private const val OFF_GAME = 24
    private const val OFF_AREA = 40
    private const val OFF_STATE = 88
    private const val OFF_COUNTERS = 136

    data class Counter(val key: String, val value: Int, val max: Int)

    data class Snapshot(
        val game: String,
        val area: String,
        val state: String,
        val updatedNs: Long,
        val sequence: Int,
        val counters: List<Counter>,
    ) {
        fun counter(key: String): Counter? = counters.firstOrNull { it.key == key }
    }

    /** Returns null when the block is not (yet) valid or was mid-write after `retries` attempts. */
    fun read(buf: ByteBuffer, retries: Int = 3): Snapshot? {
        if (buf.capacity() < SIZE) return null
        val b = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        repeat(retries) {
            val seq1 = b.getInt(OFF_SEQ)
            if (seq1 and 1 != 0) return@repeat
            if (b.getInt(OFF_MAGIC) != MAGIC || b.getInt(OFF_VERSION) != VERSION) return null
            val count = b.getInt(OFF_COUNT).coerceIn(0, MAX_COUNTERS)
            val counters = (0 until count).map { i ->
                val off = OFF_COUNTERS + i * 32
                Counter(text(b, off, KEY_LEN), b.getInt(off + KEY_LEN), b.getInt(off + KEY_LEN + 4))
            }
            val snap = Snapshot(
                game = text(b, OFF_GAME, 16),
                area = text(b, OFF_AREA, TEXT_LEN),
                state = text(b, OFF_STATE, TEXT_LEN),
                updatedNs = b.getLong(OFF_UPDATED),
                sequence = seq1,
                counters = counters,
            )
            if (b.getInt(OFF_SEQ) == seq1) return snap
        }
        return null
    }

    private fun text(b: ByteBuffer, off: Int, len: Int): String {
        val bytes = ByteArray(len)
        for (i in 0 until len) bytes[i] = b.get(off + i)
        val end = bytes.indexOf(0).let { if (it < 0) len else it }
        return String(bytes, 0, end, Charsets.UTF_8)
    }
}

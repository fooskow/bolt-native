package dev.boltnative.build

/** Progress an engine prints on a line: "42%", "42.5 %", "[12/80]", "12 / 80". */
internal object ProgressParser {
    private val percent = Regex("""(\d{1,3}(?:\.\d+)?)\s*%""")
    private val ratio = Regex("""(?:^|\s|\[|\()(\d+)\s*/\s*(\d+)(?:]|\)|\s|:|$)""")

    fun fraction(line: String): Float? {
        percent.findAll(line).lastOrNull()?.let { m ->
            val v = m.groupValues[1].toFloatOrNull() ?: return null
            if (v in 0f..100f) return v / 100f
        }
        ratio.findAll(line).lastOrNull()?.let { m ->
            val a = m.groupValues[1].toLongOrNull() ?: return null
            val b = m.groupValues[2].toLongOrNull() ?: return null
            if (b in 2..1_000_000 && a in 0..b) return a.toFloat() / b
        }
        return null
    }
}

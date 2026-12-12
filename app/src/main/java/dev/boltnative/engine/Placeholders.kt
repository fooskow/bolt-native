package dev.boltnative.engine

/**
 * Expands `${NAME}` placeholders in engine specs. Unknown names are an error rather than an empty
 * string: a missing driver folder silently becoming "" would launch an engine with the wrong
 * arguments, which is much harder to diagnose than a clear message in the setup log.
 *
 * A value may be empty on purpose (no custom driver: DRIVER_DIR = ""); that is allowed.
 */
class Placeholders(private val values: Map<String, String>) {

    class UnknownPlaceholder(val name: String, val template: String) :
        IllegalArgumentException("unknown placeholder \${$name} in \"$template\"")

    fun expand(template: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < template.length) {
            val start = template.indexOf("\${", i)
            if (start < 0) {
                out.append(template, i, template.length)
                break
            }
            out.append(template, i, start)
            val end = template.indexOf('}', start + 2)
            require(end > start) { "unterminated placeholder in \"$template\"" }
            val name = template.substring(start + 2, end)
            val value = values[name] ?: throw UnknownPlaceholder(name, template)
            out.append(value)
            i = end + 1
        }
        return out.toString()
    }

    fun expandAll(templates: List<String>): List<String> = templates.map(::expand)

    /** Environment maps: an entry whose value expands to "" is dropped (engine sees it unset). */
    fun expandEnv(env: Map<String, String>): Map<String, String> =
        env.mapValues { expand(it.value) }.filterValues { it.isNotEmpty() }

    fun with(extra: Map<String, String>): Placeholders = Placeholders(values + extra)

    companion object {
        /** Keys every engine can rely on. Bolt fills them from the game, its install and settings. */
        val STANDARD = listOf(
            "DISC", "ENGINE_DIR", "DATA", "CONFIG", "NATIVE_LIB_DIR", "DRIVER_DIR", "DRIVER_LIB",
            "TELEMETRY", "GAME", "VERSION", "FPS",
        )
    }
}

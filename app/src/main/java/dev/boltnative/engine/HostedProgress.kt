package dev.boltnative.engine

import org.json.JSONObject

/**
 * Progress of a hosted engine's headless install (SafeHouse), from the JSON events its installer
 * prints: {"stage": "levels", "completed": 12, "total": 80, "item": "..."}; "complete" ends it,
 * "error" fails it (its item says why).
 */
data class HostedProgress(val stage: String, val fraction: Float, val done: Boolean, val error: String?) {
    val label: String get() = STAGES[stage] ?: stage.replaceFirstChar { it.uppercase() }

    companion object {
        private val STAGES = mapOf(
            "validate" to "Controllo del disco", "verify" to "Verifica", "inventory" to "Inventario del disco",
            "extract" to "Estrazione", "decompress" to "Decompressione", "copy" to "Copia dei file",
            "convert" to "Conversione", "levels" to "Conversione dei livelli", "textures" to "Texture",
            "music" to "Musica", "sound-banks" to "Effetti sonori", "dialogue" to "Dialoghi",
            "ambient" to "Suoni d'ambiente", "commentary" to "Commento", "cutscenes" to "Filmati",
            "languages" to "Lingue", "worlds" to "Mondi", "complete" to "Completato",
        )

        /** The latest event in the installer's output, or null when there is none yet. */
        fun parse(text: String): HostedProgress? {
            var last: HostedProgress? = null
            for (line in text.lineSequence()) {
                val t = line.trim()
                if (!t.startsWith("{")) continue
                val o = runCatching { JSONObject(t) }.getOrNull() ?: continue
                val stage = o.optString("stage")
                if (stage.isEmpty()) continue
                val total = o.optLong("total")
                val completed = o.optLong("completed")
                val f = if (total > 0) (completed.toFloat() / total).coerceIn(0f, 1f) else -1f
                last = when (stage) {
                    "complete" -> HostedProgress(stage, 1f, true, null)
                    "error" -> HostedProgress(stage, f, true, o.optString("item").ifEmpty { "errore dell'installer" })
                    else -> HostedProgress(stage, f, false, null)
                }
                if (last.done) break
            }
            return last
        }
    }
}

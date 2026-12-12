package dev.boltnative.companion

/**
 * What the companion screen shows for each game: which telemetry keys, in which order, with
 * which Italian label and colour. Keys come from the engine hooks (docs/COMPANION.md):
 *   jak1  engines/opengoal/apply_bolt_hooks.py   power_cells, precursor_orbs, scout_flies, deaths
 *   rac*  engines/openrac/mods/bolt-companion    bolts, gold_bolts
 */
object CompanionLayouts {

    data class Row(val key: String, val label: String, val color: Long, val big: Boolean = false)

    data class Layout(val title: String, val rows: List<Row>, val areaLabel: String)

    private val JAK = Layout(
        title = "Jak and Daxter",
        areaLabel = "Zona",
        rows = listOf(
            Row("power_cells", "Celle energetiche", 0xFFF2C14EL, big = true),
            Row("precursor_orbs", "Orb Precursor", 0xFF5BD1E8L),
            Row("scout_flies", "Scout fly", 0xFFB7E35AL),
            Row("deaths", "Morti", 0xFFE86A5BL),
        ),
    )

    private val RAC = Layout(
        title = "Ratchet & Clank",
        areaLabel = "Pianeta",
        rows = listOf(
            Row("bolts", "Bulloni", 0xFFE8A317L, big = true),
            Row("gold_bolts", "Bulloni d'oro", 0xFFFFD34DL),
        ),
    )

    private val SLY = Layout(
        title = "Sly Cooper",
        areaLabel = "Episodio",
        rows = listOf(
            Row("clue_bottles", "Bottiglie indizio", 0xFF7FD3FFL, big = true),
            Row("coins", "Monete", 0xFFFFD34DL),
        ),
    )

    fun forGame(companionId: String?): Layout? = when (companionId) {
        "jak1", "jak2", "jak3" -> JAK
        "rac1", "rac2", "rac3" -> RAC
        "sly1", "sly2" -> SLY
        else -> null
    }

    /** "1337 / 2000" or just "1337" when the total is unknown. */
    fun format(c: Telemetry.Counter): String = if (c.max > 0) "${c.value} / ${c.max}" else c.value.toString()

    /** 0..1 completion, or null when the total is unknown. */
    fun progress(c: Telemetry.Counter): Float? =
        if (c.max > 0) (c.value.toFloat() / c.max).coerceIn(0f, 1f) else null
}

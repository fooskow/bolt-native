package dev.boltnative.input

/**
 * The PS2 pad and which of the Thor's buttons plays each PS2 button. The engines read an Xbox-style
 * Android gamepad (SDL): each PS2 button has the Android key code the engines expect for it
 * ([Ps2Button.engineCode]); the map says which physical Thor key code should produce it.
 */
enum class Ps2Button(val label: String, val symbol: String, val engineCode: Int) {
    CROSS("Croce", "✕", 96),         // KEYCODE_BUTTON_A
    CIRCLE("Cerchio", "○", 97),      // KEYCODE_BUTTON_B
    SQUARE("Quadrato", "□", 99),     // KEYCODE_BUTTON_X
    TRIANGLE("Triangolo", "△", 100), // KEYCODE_BUTTON_Y
    L1("L1", "L1", 102),
    R1("R1", "R1", 103),
    L2("L2", "L2", 104),
    R2("R2", "R2", 105),
    L3("L3", "L3", 106),             // KEYCODE_BUTTON_THUMBL
    R3("R3", "R3", 107),             // KEYCODE_BUTTON_THUMBR
    START("Start", "START", 108),
    SELECT("Select", "SELECT", 109),
    UP("Su", "▲", 19),               // KEYCODE_DPAD_UP
    DOWN("Giù", "▼", 20),
    LEFT("Sinistra", "◀", 21),
    RIGHT("Destra", "▶", 22),
}

data class ButtonMap(val assigned: Map<Ps2Button, Int>) {

    /** The Thor key that plays this PS2 button. */
    fun keyFor(b: Ps2Button): Int = assigned[b] ?: b.engineCode

    val isDefault: Boolean get() = Ps2Button.values().all { keyFor(it) == it.engineCode }

    /**
     * Physical key code -> the code the engines get. A key that is a PS2 button's usual code but no
     * longer plays any button is dropped (0), so a moved button does not also stay where it was.
     */
    fun table(): Map<Int, Int> {
        val t = HashMap<Int, Int>()
        for (b in Ps2Button.values()) {
            if (b.engineCode !in t) t[b.engineCode] = 0
        }
        // Buttons left on their own key first, then the moved ones: a moved button wins its new key.
        val (moved, kept) = Ps2Button.values().partition { keyFor(it) != it.engineCode }
        for (b in kept) t[keyFor(b)] = b.engineCode
        for (b in moved) t[keyFor(b)] = b.engineCode
        return t.filter { it.key != it.value }
    }

    fun with(b: Ps2Button, key: Int) = copy(assigned = assigned + (b to key))

    fun encode(): String = Ps2Button.values().filter { keyFor(it) != it.engineCode }
        .joinToString(",") { "${it.name}=${keyFor(it)}" }

    companion object {
        val DEFAULT = ButtonMap(emptyMap())

        fun decode(s: String?): ButtonMap {
            if (s.isNullOrBlank()) return DEFAULT
            val m = s.split(',').mapNotNull { part ->
                val (k, v) = part.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
                val b = runCatching { Ps2Button.valueOf(k.trim()) }.getOrNull() ?: return@mapNotNull null
                v.trim().toIntOrNull()?.let { b to it }
            }.toMap()
            return ButtonMap(m)
        }

        /** "from=to" lines for the game processes (files/bolt-buttons-active.txt). */
        fun tableText(map: ButtonMap): String = map.table().entries.joinToString("\n") { "${it.key}=${it.value}" }

        fun parseTable(text: String): Map<Int, Int> = text.lines().mapNotNull {
            val p = it.split('='); if (p.size == 2) p[0].trim().toIntOrNull()?.let { a -> p[1].trim().toIntOrNull()?.let { b -> a to b } } else null
        }.toMap()
    }
}

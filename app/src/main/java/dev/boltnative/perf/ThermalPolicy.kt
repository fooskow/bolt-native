package dev.boltnative.perf

/**
 * Bolt's thermal policy: turns Android's thermal signals into what the game should do.
 *
 * Inputs (from ThermalGovernor, Android side):
 *  - thermal headroom (PowerManager.getThermalHeadroom, API 30): 1.0 means "at the throttling
 *    threshold in the forecast window"; the most useful early signal.
 *  - thermal status (PowerManager.THERMAL_STATUS_*, API 29): the coarse system state.
 *
 * Output: a level 0..3 and the frame-rate cap / resolution scale to apply. Hysteresis keeps it
 * from flapping: stepping up is immediate past a threshold, stepping down needs the headroom to
 * stay below a lower threshold for `coolDownSamples` consecutive samples.
 *
 * The user's goal on the Thor is "no fan, no hot hands, long battery": the default thresholds
 * act before the system itself starts throttling, which avoids the stutter of sudden throttling.
 */
class ThermalPolicy(
    private val profile: Profile,
    private val warmHeadroom: Float = 0.70f,
    private val hotHeadroom: Float = 0.85f,
    private val criticalHeadroom: Float = 0.95f,
    private val hysteresis: Float = 0.08f,
    private val coolDownSamples: Int = 6,
) {
    enum class Profile { ECO, BALANCED, PERFORMANCE }

    data class Decision(val level: Int, val fpsCap: Int, val resolutionScale: Float, val reason: String)

    var level: Int = 0
        private set
    private var calmSamples = 0

    /**
     * @param headroom NaN when unknown; @param status THERMAL_STATUS_* (0 none .. 6 shutdown).
     * @param tempC battery temperature (how warm the Thor feels), NaN when unknown.
     * @param limitC the user's comfort threshold (Settings.tempLimitC).
     */
    fun update(headroom: Float, status: Int, targetFps: Int, tempC: Float = Float.NaN, limitC: Int = 55): Decision {
        val fromHeadroom = when {
            headroom.isNaN() -> 0
            headroom >= criticalHeadroom -> 3
            headroom >= hotHeadroom -> 2
            headroom >= warmHeadroom -> 1
            else -> 0
        }
        val fromStatus = when {
            status >= 4 -> 3 // CRITICAL and above
            status == 3 -> 2 // SEVERE
            status == 2 -> 1 // MODERATE
            else -> 0
        }
        val fromTemp = when {
            tempC.isNaN() -> 0
            tempC >= limitC + 6 -> 2
            tempC >= limitC -> 1
            else -> 0
        }
        val wanted = maxOf(fromHeadroom, fromStatus, fromTemp)

        if (wanted > level) {
            level = wanted
            calmSamples = 0
        } else if (wanted < level) {
            // Only cool down once the headroom is clearly below the current level's threshold.
            val threshold = when (level) {
                3 -> criticalHeadroom
                2 -> hotHeadroom
                else -> warmHeadroom
            } - hysteresis
            val calm = (headroom.isNaN() || headroom < threshold) && (tempC.isNaN() || tempC < limitC - 2)
            calmSamples = if (calm && fromStatus < level && fromTemp < level) calmSamples + 1 else 0
            if (calmSamples >= coolDownSamples) {
                level -= 1
                calmSamples = 0
            }
        } else {
            calmSamples = 0
        }
        return decide(targetFps, headroom, status)
    }

    private fun decide(targetFps: Int, headroom: Float, status: Int): Decision {
        val base = when (profile) {
            Profile.ECO -> minOf(targetFps, 30)
            else -> targetFps
        }
        // PERFORMANCE only reacts from "hot": the player asked for it, but never past critical.
        val effective = if (profile == Profile.PERFORMANCE) maxOf(0, level - 1) else level
        val (cap, scale) = when (effective) {
            0 -> base to (if (profile == Profile.ECO) 1.0f else 1.0f)
            1 -> base to 0.85f
            2 -> minOf(base, 30) to 0.75f
            else -> minOf(base, 30) to 0.5f
        }
        val reason = "level=$level profile=$profile headroom=${if (headroom.isNaN()) "n/a" else "%.2f".format(headroom)} status=$status"
        return Decision(level, cap, scale, reason)
    }

    companion object {
        fun profileOf(name: String): Profile = when (name.lowercase()) {
            "eco" -> Profile.ECO
            "performance", "prestazioni" -> Profile.PERFORMANCE
            else -> Profile.BALANCED
        }
    }
}

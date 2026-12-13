package dev.boltnative.catalog

import org.json.JSONArray
import org.json.JSONObject

/** Tier of a game in Bolt: how it runs today on the AYN Thor. */
enum class Tier(val label: String, val description: String) {
    A("A", "Motore nativo pronto"),
    A_MINUS("A−", "Motore nativo quasi pronto"),
    B("B", "Motore nativo con problemi noti"),
    C("C", "Nessun motore nativo: emulazione ARMSX2"),
    SOON("PRESTO", "Port nativo in sviluppo: non ancora avviabile");

    /** A native engine runs the game in this build (SOON and C do not). */
    val isNative: Boolean get() = this != C && this != SOON

    companion object {
        fun parse(s: String): Tier = when (s.trim()) {
            "A" -> A
            "A-", "A−" -> A_MINUS
            "B" -> B
            "soon", "SOON" -> SOON
            else -> C
        }
    }
}

data class SerialInfo(
    val serial: String,
    val region: String,
    val verified: Boolean,
    /** Engine-specific disc version key (OpenRAC: "ntsc", "pal", "pal1", "jp", "ntsc2"). */
    val version: String?,
    val source: String?,
)

data class Defaults(val fps: Int, val profile: String)

data class NativeWatch(val engine: String, val engineGame: String)

data class Game(
    val id: String,
    val series: String,
    val title: String,
    val year: Int,
    val tier: Tier,
    val engine: String,
    val engineGame: String?,
    val companion: String?,
    val serials: List<SerialInfo>,
    val status: String,
    val why: String?,
    val boost: List<String>,
    val defaults: Defaults,
    val fallback: String?,
    val nativeWatch: NativeWatch?,
)

data class Series(val id: String, val title: String, val accent: Long)

data class Match(val game: Game, val serial: SerialInfo)

/** A PS2 disc Bolt recognizes but cannot port, with the honest reason (e.g. a region the engine lacks). */
data class UnsupportedDisc(val serial: String, val title: String, val reason: String)

class Catalog(
    val series: List<Series>,
    val games: List<Game>,
    val unsupported: List<UnsupportedDisc> = emptyList(),
) {
    private val unsupportedBySerial = unsupported.associateBy { normalizeSerial(it.serial) }

    /** Why a recognized disc cannot be ported, or null. */
    fun unsupportedReason(serial: String): UnsupportedDisc? = unsupportedBySerial[normalizeSerial(serial)]

    private val byId = games.associateBy { it.id }
    private val bySerial: Map<String, Match> = buildMap {
        for (g in games) for (s in g.serials) put(normalizeSerial(s.serial), Match(g, s))
    }

    fun game(id: String): Game? = byId[id]

    fun gamesIn(seriesId: String): List<Game> = games.filter { it.series == seriesId }

    /** Exact serial match, tolerant of "SCUS_971.99" / "scus-97199" spellings. */
    fun match(serial: String): Match? = bySerial[normalizeSerial(serial)]

    companion object {
        fun parse(json: String): Catalog {
            val root = JSONObject(json)
            require(root.optInt("format") == 1) { "unsupported catalog format" }
            val series = root.getJSONArray("series").objects().map {
                Series(it.getString("id"), it.getString("title"), parseColor(it.optString("accent", "#FFFFFF")))
            }
            val games = root.getJSONArray("games").objects().map { g ->
                val d = g.optJSONObject("defaults")
                val w = g.optJSONObject("nativeWatch")
                Game(
                    id = g.getString("id"),
                    series = g.getString("series"),
                    title = g.getString("title"),
                    year = g.optInt("year"),
                    tier = Tier.parse(g.getString("tier")),
                    engine = g.getString("engine"),
                    engineGame = g.optStringOrNull("engineGame"),
                    companion = g.optStringOrNull("companion"),
                    serials = g.optJSONArray("serials").objects().map { s ->
                        SerialInfo(
                            serial = s.getString("serial"),
                            region = s.optString("region"),
                            verified = s.optBoolean("verified", false),
                            version = s.optStringOrNull("version"),
                            source = s.optStringOrNull("source"),
                        )
                    },
                    status = g.optString("status"),
                    why = g.optStringOrNull("why"),
                    boost = g.optJSONArray("boost").strings(),
                    defaults = Defaults(d?.optInt("fps", 60) ?: 60, d?.optString("profile", "balanced") ?: "balanced"),
                    fallback = g.optStringOrNull("fallback"),
                    nativeWatch = w?.let { NativeWatch(it.getString("engine"), it.getString("engineGame")) },
                )
            }
            val ids = games.map { it.id }
            require(ids.size == ids.toSet().size) { "duplicate game ids in catalog" }
            val unsupported = root.optJSONArray("unsupportedDiscs").objects().map {
                UnsupportedDisc(it.getString("serial"), it.getString("title"), it.getString("reason"))
            }
            return Catalog(series, games, unsupported)
        }

        /** "SCUS_971.99", "scus-97199", "SCUS 97199" -> "SCUS-97199". */
        fun normalizeSerial(s: String): String {
            val letters = s.takeWhile { it.isLetter() }.uppercase()
            val digits = s.filter { it.isDigit() }
            return if (letters.length == 4 && digits.length == 5) "$letters-$digits" else s.trim().uppercase()
        }

        fun parseColor(hex: String): Long {
            val h = hex.removePrefix("#")
            return when (h.length) {
                6 -> 0xFF000000L or h.toLong(16)
                8 -> h.toLong(16)
                else -> 0xFFFFFFFFL
            }
        }
    }
}

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

internal fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { getString(it) }

internal fun JSONObject.optStringOrNull(key: String): String? =
    if (!has(key) || isNull(key)) null else getString(key)

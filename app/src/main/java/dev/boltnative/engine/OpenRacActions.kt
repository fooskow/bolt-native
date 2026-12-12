package dev.boltnative.engine

import dev.boltnative.catalog.objects
import dev.boltnative.catalog.strings
import org.json.JSONObject

/**
 * Reads OpenRAC's own launcher/actions.json (shipped inside the OpenRAC bundle in the APK) and
 * turns the steps for one game/version into Bolt setup steps and launch arguments. Following
 * upstream's file instead of copying its steps means a new OpenRAC release with a new setup step
 * just works after the engine bundle is updated.
 *
 * Upstream placeholders: {python} OpenRAC's bundled CPython, {artifact} the game program,
 * {disc} the disc image, {data} saves/settings, {root} the unpacked OpenRAC bundle.
 */
class OpenRacActions(json: String) {

    data class Action(
        val id: String,
        val label: String,
        val kind: String,
        val state: String,
        val program: String?,
        val args: List<String>,
        val platforms: List<String>?,
    ) {
        /** An action without a platform list runs everywhere; with one, it must name android. */
        val onAndroid: Boolean get() = platforms == null || "android" in platforms
    }

    private val versions: Map<String, List<Action>>

    init {
        val root = JSONObject(json)
        val v = root.getJSONObject("versions")
        versions = v.keys().asSequence().associateWith { key ->
            v.getJSONArray(key).objects().map { a ->
                Action(
                    id = a.getString("id"),
                    label = a.optString("label", a.getString("id")),
                    kind = a.optString("kind"),
                    state = a.optString("state"),
                    program = if (a.has("program")) a.getString("program") else null,
                    args = a.optJSONArray("args").strings(),
                    platforms = if (a.has("platforms")) a.optJSONArray("platforms").strings() else null,
                )
            }
        }
    }

    fun versionKeys(): Set<String> = versions.keys

    fun actions(game: String, version: String): List<Action> =
        versions["$game/$version"] ?: emptyList()

    /**
     * The setup steps, in Bolt's order (the engine spec's setupActions), that exist upstream for
     * this version and run on Android. Steps that upstream lacks for a version are skipped (e.g.
     * rac1/pal1 has no separate disc-files action in some releases).
     */
    fun setupSteps(
        game: String,
        version: String,
        wanted: List<String>,
        root: String,
        python: String,
        artifactProgram: String,
        heavyIds: Set<String> = setOf("probe-bake"),
    ): List<SetupStep> {
        val byId = actions(game, version).associateBy { it.id }
        return wanted.mapNotNull { id ->
            val a = byId[id] ?: return@mapNotNull null
            if (!a.onAndroid || a.program == null) return@mapNotNull null
            SetupStep(
                id = a.id,
                label = a.label,
                program = translateProgram(a.program, python, artifactProgram),
                args = a.args.map { translate(it, root) },
                heavy = a.id in heavyIds,
                cwd = root,
            )
        }
    }

    /** The play action's arguments (without the program), translated to Bolt placeholders. */
    fun playArgs(game: String, version: String, root: String, action: String = "play"): List<String>? =
        actions(game, version).firstOrNull { it.id == action }?.args?.map { translate(it, root) }

    private fun translateProgram(program: String, python: String, artifact: String): String = when (program) {
        "{python}" -> python
        "{artifact}" -> artifact
        else -> program
    }

    /** {disc} -> ${DISC}, {data} -> ${DATA}, {root} -> the bundle path. Unknown braces stay. */
    private fun translate(arg: String, root: String): String =
        arg.replace("{disc}", "\${DISC}")
            .replace("{data}", "\${DATA}")
            .replace("{root}", root)
}

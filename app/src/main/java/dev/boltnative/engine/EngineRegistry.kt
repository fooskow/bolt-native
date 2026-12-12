package dev.boltnative.engine

import dev.boltnative.catalog.objects
import dev.boltnative.catalog.optStringOrNull
import dev.boltnative.catalog.strings
import org.json.JSONObject

/** One program run while setting a game up (extraction, compilation, level conversion...). */
data class SetupStep(
    val id: String,
    val label: String,
    /** "lib:<name>" (the APK's lib<name>.so run as a program) or a resolved absolute path. */
    val program: String,
    val args: List<String>,
    val env: Map<String, String> = emptyMap(),
    /** Heavy steps only run while charging (and never while a game is being played). */
    val heavy: Boolean = false,
    val estimateMinutes: Int = 0,
    /** Working directory, relative placeholders allowed. */
    val cwd: String? = null,
)

data class LaunchSpec(
    /** Engine library without lib/.so, may contain placeholders: "openrac-${GAME}-${VERSION}". */
    val library: String,
    val args: List<String>,
    val env: Map<String, String>,
    /** OpenRAC: name of the upstream action that holds the play arguments. */
    val action: String? = null,
    val mods: List<String> = emptyList(),
)

/**
 * An engine that brings its own program and activities into Bolt's APK (SafeHouse): Bolt starts its
 * activity headless with the install or play arguments instead of running setup steps itself.
 */
data class HostedSpec(
    /** Activity class, in Bolt's APK, that runs the engine's launcher program without its window. */
    val activity: String,
    /** Activity with the engine's own settings (renderer, controls), opened from the game page. */
    val settingsActivity: String?,
    /** The engine's main library (without lib/.so): present in the APK when the engine was built. */
    val library: String,
    val install: List<String>,
    val play: List<String>,
    /** Where the engine puts a finished installation, relative to filesDir, with ${GAME}. */
    val installedDir: String,
)

data class EngineSpec(
    val id: String,
    val name: String,
    val kind: String,
    val license: String,
    val upstream: String?,
    val renderer: String,
    /** True when the engine's renderer can use a custom Vulkan driver package (Turnip). */
    val customDriver: Boolean,
    /** "engine" when the engine sends its own ADPF hints, "bolt" when Bolt's runtime does. */
    val adpf: String,
    val external: Boolean,
    val setup: List<SetupStep>,
    val launch: LaunchSpec?,
    /** OpenRAC: setup steps come from upstream launcher/actions.json. */
    val actionsFile: String?,
    val setupActions: List<String>,
    val status: String?,
    /** The engine's extractor only reads plain ISO: CSO/CHD/BIN are converted first. */
    val needsIso: Boolean = false,
    /** APK asset zip unpacked into ${ENGINE_DIR} before setup (engine reads its own tree). */
    val projectBundle: String? = null,
    val hosted: HostedSpec? = null,
)

class EngineRegistry(val engines: Map<String, EngineSpec>) {
    operator fun get(id: String): EngineSpec? = engines[id]

    companion object {
        fun parse(json: String): EngineRegistry {
            val root = JSONObject(json).getJSONObject("engines")
            val out = linkedMapOf<String, EngineSpec>()
            for (id in root.keys()) {
                val e = root.getJSONObject(id)
                val launch = e.optJSONObject("launch")?.let { l ->
                    LaunchSpec(
                        library = l.optString("library"),
                        args = l.optJSONArray("args").strings(),
                        env = l.optJSONObject("env").toStringMap(),
                        action = l.optStringOrNull("action"),
                        mods = l.optJSONArray("mods").strings(),
                    )
                }
                out[id] = EngineSpec(
                    id = id,
                    name = e.getString("name"),
                    kind = e.optString("kind"),
                    license = e.optString("license"),
                    upstream = e.optStringOrNull("upstream"),
                    renderer = e.optString("renderer", "gles"),
                    customDriver = e.optBoolean("customDriver", false),
                    adpf = e.optString("adpf", "bolt"),
                    external = e.optBoolean("external", false),
                    setup = e.optJSONArray("setup").objects().map { s ->
                        SetupStep(
                            id = s.getString("id"),
                            label = s.optString("label", s.getString("id")),
                            program = s.getString("program"),
                            args = s.optJSONArray("args").strings(),
                            env = s.optJSONObject("env").toStringMap(),
                            heavy = s.optBoolean("heavy", false),
                            estimateMinutes = s.optInt("estimateMinutes", 0),
                            cwd = s.optStringOrNull("cwd"),
                        )
                    },
                    launch = launch,
                    actionsFile = e.optStringOrNull("actionsFile"),
                    setupActions = e.optJSONArray("setupActions").strings(),
                    status = e.optStringOrNull("status"),
                    needsIso = e.optBoolean("needsIso", false),
                    projectBundle = e.optStringOrNull("projectBundle"),
                    hosted = e.optJSONObject("hosted")?.let { h ->
                        HostedSpec(
                            activity = h.getString("activity"),
                            settingsActivity = h.optStringOrNull("settingsActivity"),
                            library = h.getString("library"),
                            install = h.optJSONArray("install").strings(),
                            play = h.optJSONArray("play").strings(),
                            installedDir = h.getString("installedDir"),
                        )
                    },
                )
            }
            return EngineRegistry(out)
        }
    }
}

internal fun JSONObject?.toStringMap(): Map<String, String> {
    if (this == null) return emptyMap()
    val m = linkedMapOf<String, String>()
    for (k in keys()) m[k] = getString(k)
    return m
}

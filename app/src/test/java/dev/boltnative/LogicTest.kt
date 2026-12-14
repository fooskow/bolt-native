package dev.boltnative

import dev.boltnative.catalog.Catalog
import dev.boltnative.catalog.Tier
import dev.boltnative.companion.CompanionLayouts
import dev.boltnative.companion.Telemetry
import dev.boltnative.drivers.DriverMeta
import dev.boltnative.engine.EngineRegistry
import dev.boltnative.engine.OpenRacActions
import dev.boltnative.engine.Placeholders
import dev.boltnative.input.Ps2Button as P
import dev.boltnative.perf.ThermalPolicy
import dev.boltnative.update.UpdateInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LogicTest {
    private fun asset(path: String): String {
        // Unit tests run from app/; the catalog lives in the main assets.
        val candidates = listOf(File("src/main/assets/$path"), File("app/src/main/assets/$path"))
        return candidates.first { it.exists() }.readText()
    }

    private val catalog by lazy { Catalog.parse(asset("catalog/games.json")) }
    private val engines by lazy { EngineRegistry.parse(asset("catalog/engines.json")) }

    @Test
    fun catalogCoversTheRequestedSeries() {
        val jak = catalog.gamesIn("jak").map { it.id }
        val rac = catalog.gamesIn("rac").map { it.id }
        val sly = catalog.gamesIn("sly").map { it.id }
        assertEquals(listOf("jak1", "jak2", "jak3"), jak)
        assertEquals(listOf("rac1", "rac2", "rac3", "rac4", "rac5", "rac6"), rac)
        assertEquals(listOf("sly1", "sly2", "sly3"), sly)
        assertTrue(catalog.gamesIn("picks").size >= 4)
        // No emulator-only game in the library: every game has a native engine or a native port on the way.
        assertTrue(catalog.games.none { it.engine == "armsx2" })
    }

    @Test
    fun everyGameUsesAKnownEngine() {
        for (g in catalog.games) {
            assertNotNull("engine ${g.engine} of ${g.id}", engines[g.engine])
            if (g.tier.isNative) assertNotNull("native game ${g.id} needs engineGame", g.engineGame)
            g.fallback?.let { assertNotNull("fallback of ${g.id}", engines[it]) }
            g.nativeWatch?.let { assertNotNull("nativeWatch of ${g.id}", engines[it.engine]) }
        }
    }

    @Test
    fun serialsAreUniqueVerifiedAndMatchTolerantly() {
        val all = catalog.games.flatMap { g -> g.serials.map { it.serial } }
        assertEquals("duplicate serials", all.size, all.toSet().size)
        assertTrue(catalog.games.flatMap { it.serials }.all { it.verified })
        assertEquals("rac1", catalog.match("SCUS_971.99")?.game?.id)
        assertEquals("ntsc", catalog.match("scus-97199")?.serial?.version)
        assertEquals("jak2", catalog.match("SCKA-20010")?.game?.id)
        assertEquals("jak3", catalog.match("SCKA_200.40")?.game?.id)
        assertNull(catalog.match("SLUS-99999"))
        assertEquals(Tier.B, catalog.game("jak1")?.tier)  // sperimentale su Android finché non è provato
        assertEquals(Tier.A, catalog.game("sly1")?.tier)
        assertEquals(Tier.SOON, catalog.game("rac3")?.tier)
    }

    @Test
    fun openRacVersionsInCatalogExistUpstreamShape() {
        // Every OpenRAC disc version named in the catalog uses the engine's library pattern.
        val spec = engines["openrac"]!!
        assertEquals("openrac-\${GAME}-\${VERSION}", spec.launch!!.library)
        for (g in catalog.games.filter { it.engine == "openrac" }) {
            for (s in g.serials) assertNotNull("OpenRAC serial ${s.serial} needs a version", s.version)
        }
    }

    @Test
    fun placeholdersExpandAndRejectUnknown() {
        val p = Placeholders(mapOf("GAME" to "rac1", "VERSION" to "ntsc", "DRIVER_DIR" to ""))
        assertEquals("openrac-rac1-ntsc", p.expand("openrac-\${GAME}-\${VERSION}"))
        assertEquals("no placeholders", p.expand("no placeholders"))
        assertTrue(p.expandEnv(mapOf("OPENRAC_GPU_DRIVER_DIR" to "\${DRIVER_DIR}")).isEmpty())
        try {
            p.expand("\${NOPE}")
            fail("unknown placeholder accepted")
        } catch (e: Placeholders.UnknownPlaceholder) {
            assertEquals("NOPE", e.name)
        }
    }

    @Test
    fun engineSpecsOnlyUseStandardPlaceholders() {
        val known = Placeholders.STANDARD.associateWith { "x" }
        val p = Placeholders(known)
        for (e in engines.engines.values) {
            for (s in e.setup) {
                p.expandAll(s.args)
                p.expandEnv(s.env)
            }
            e.launch?.let {
                p.expand(it.library)
                p.expandAll(it.args)
                p.expandEnv(it.env)
            }
        }
    }

    @Test
    fun openRacActionsTranslateUpstreamSteps() {
        val json = """
        {"format":1,"repository":[],"versions":{"rac1/ntsc":[
          {"id":"disc-files","label":"Unpack","kind":"setup","state":"connected","program":"{python}",
           "args":["tools/extractor.py","{disc}","--game","rac1","--proj-path","{data}"],
           "platforms":["linux","android"]},
          {"id":"setup-asm","label":"asm","kind":"setup","state":"unverified","program":"bash","args":[],
           "platforms":["linux"]},
          {"id":"port-levels","label":"Levels","kind":"setup","state":"connected","program":"{python}",
           "args":["extractor/extract.py","port","{disc}","assets/port/rac1/ntsc","--replace"],
           "platforms":["linux","android"]},
          {"id":"port-levels-check","label":"Check","kind":"check","state":"connected","program":"{artifact}",
           "args":["--data","{data}","--levels","{root}/assets/port/rac1/ntsc","--check-levels"],
           "platforms":["android"]},
          {"id":"play","label":"Play","kind":"play","state":"connected","program":"{artifact}",
           "args":["--data","{data}","--window","--levels","{root}/assets/port/rac1/ntsc"]}
        ]}}"""
        val a = OpenRacActions(json)
        val steps = a.setupSteps("rac1", "ntsc", listOf("disc-files", "setup-asm", "port-levels", "port-levels-check"),
            root = "/r", python = "lib:openrac-python", artifactProgram = "lib:openrac-rac1-ntsc-cli")
        assertEquals(listOf("disc-files", "port-levels", "port-levels-check"), steps.map { it.id })
        assertEquals("lib:openrac-python", steps[0].program)
        assertEquals(listOf("tools/extractor.py", "\${DISC}", "--game", "rac1", "--proj-path", "\${DATA}"), steps[0].args)
        assertEquals("lib:openrac-rac1-ntsc-cli", steps[2].program)
        assertTrue(steps[2].args.contains("/r/assets/port/rac1/ntsc"))
        assertEquals(listOf("--data", "\${DATA}", "--window", "--levels", "/r/assets/port/rac1/ntsc"),
            a.playArgs("rac1", "ntsc", "/r"))
        assertNull(a.playArgs("rac9", "ntsc", "/r"))
    }

    @Test
    fun openRacRealActionsFileGivesSetupAndPlayForEveryCatalogDisc() {
        // The real upstream file, when available (CI fetches OpenRAC; locally pass -Dbolt.openracActions).
        val f = File(System.getProperty("bolt.openracActions") ?: "../external/openrac/launcher/actions.json")
        if (!f.exists()) return
        val a = OpenRacActions(f.readText())
        val spec = engines["openrac"]!!
        for (g in catalog.games.filter { it.engine == "openrac" && it.tier.isNative }) {
            for (s in g.serials) {
                val steps = a.setupSteps(g.engineGame!!, s.version!!, spec.setupActions, "/r", "py", "art")
                assertTrue("${g.id}/${s.version}: no setup steps", steps.isNotEmpty())
                assertNotNull("${g.id}/${s.version}: no play action", a.playArgs(g.engineGame!!, s.version!!, "/r"))
            }
        }
    }

    @Test
    fun driverMetaParsingAndSafety() {
        val m = DriverMeta.parse("turnip", """{"schemaVersion":1,"name":"Turnip v39","libraryName":"vulkan.ad07XX.so","driverVersion":"Vulkan 1.4"}""")
        assertEquals("vulkan.ad07XX.so", m.libraryName)
        assertEquals("Turnip v39", DriverMeta.parse("x", m.toJson()).name)
        for (bad in listOf("../evil.so", "a/b.so", "lib.so.txt", ".hidden.so", "with space.so")) {
            assertFalse(bad, DriverMeta.isSafeLibraryName(bad))
        }
        try {
            DriverMeta.parse("x", """{"libraryName":"../../system/lib64/libc.so"}""")
            fail("path traversal accepted")
        } catch (_: IllegalArgumentException) {
        }
        assertEquals("turnip-v39-stevenmxz", DriverMeta.slug("Turnip v39 (StevenMXZ)"))
        assertEquals("vulkan freedreno", DriverMeta.forBareLibrary("t", "libvulkan_freedreno.so").name)
    }

    @Test
    fun thermalPolicyStepsUpFastAndDownSlowly() {
        val p = ThermalPolicy(ThermalPolicy.Profile.BALANCED)
        assertEquals(60, p.update(0.40f, 0, 60).fpsCap)
        val hot = p.update(0.90f, 0, 60)
        assertEquals(2, hot.level)
        assertEquals(30, hot.fpsCap)
        // A brief dip does not release the cap...
        repeat(3) { assertEquals(2, p.update(0.50f, 0, 60).level) }
        // ...a sustained one steps down one level at a time.
        repeat(3) { p.update(0.50f, 0, 60) }
        assertEquals(1, p.level)
        // Severe system status forces level 2 even with good headroom.
        assertEquals(2, p.update(0.10f, 3, 60).level)

        // The user's comfort threshold acts even when Android still reports good headroom.
        val warm = ThermalPolicy(ThermalPolicy.Profile.BALANCED)
        assertEquals(1, warm.update(0.30f, 0, 60, tempC = 56f, limitC = 55).level)
        assertEquals(2, warm.update(0.30f, 0, 60, tempC = 62f, limitC = 55).level)
        repeat(10) { warm.update(0.30f, 0, 60, tempC = 54f, limitC = 55) } // not 2° below: stays
        assertEquals(2, warm.level)
        repeat(6) { warm.update(0.30f, 0, 60, tempC = 50f, limitC = 55) }
        assertEquals(1, warm.level)

        val eco = ThermalPolicy(ThermalPolicy.Profile.ECO)
        assertEquals(30, eco.update(0.10f, 0, 60).fpsCap)
        val perf = ThermalPolicy(ThermalPolicy.Profile.PERFORMANCE)
        val d = perf.update(0.90f, 0, 60) // level 2, but performance only reacts one level later
        assertEquals(60, d.fpsCap)
        assertEquals(0.85f, d.resolutionScale)
    }

    @Test
    fun telemetryDecodesTheCLayout() {
        val b = ByteBuffer.allocate(Telemetry.SIZE).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0, Telemetry.MAGIC); b.putInt(4, 1); b.putInt(8, 4); b.putInt(12, 2); b.putLong(16, 123L)
        "jak1".toByteArray().forEachIndexed { i, c -> b.put(24 + i, c) }
        "Sentinel Beach".toByteArray().forEachIndexed { i, c -> b.put(40 + i, c) }
        "playing".toByteArray().forEachIndexed { i, c -> b.put(88 + i, c) }
        "power_cells".toByteArray().forEachIndexed { i, c -> b.put(136 + i, c) }
        b.putInt(136 + 24, 43); b.putInt(136 + 28, 101)
        "precursor_orbs".toByteArray().forEachIndexed { i, c -> b.put(168 + i, c) }
        b.putInt(168 + 24, 1337); b.putInt(168 + 28, 2000)
        val s = Telemetry.read(b)!!
        assertEquals("jak1", s.game)
        assertEquals("Sentinel Beach", s.area)
        assertEquals(43, s.counter("power_cells")!!.value)
        assertEquals("1337 / 2000", CompanionLayouts.format(s.counter("precursor_orbs")!!))
        // Mid-write (odd sequence) is never returned.
        b.putInt(8, 5)
        assertNull(Telemetry.read(b))
        // Wrong magic is rejected.
        b.putInt(8, 6); b.putInt(0, 0)
        assertNull(Telemetry.read(b))
    }

    @Test
    fun telemetryReadsFileWrittenByTheCWriter() {
        // Produced by tests/host/run.sh (C writer). Skipped when the host test has not run.
        val f = File(System.getProperty("bolt.telemetryFile") ?: "/tmp/bolt-host-tests/discs/telemetry.bin")
        if (!f.exists()) return
        val s = Telemetry.read(ByteBuffer.wrap(f.readBytes()))!!
        assertEquals("jak1", s.game)
        assertEquals(43, s.counter("power_cells")!!.value)
        assertEquals(101, s.counter("power_cells")!!.max)
        assertEquals(1337, s.counter("precursor_orbs")!!.value)
        assertEquals("Sentinel Beach", s.area)
    }

    @Test
    fun companionLayoutsCoverEveryCompanionInTheCatalog() {
        for (g in catalog.games) {
            g.companion?.let { assertNotNull("layout for ${g.id}", CompanionLayouts.forGame(it)) }
        }
    }

    @Test
    fun updateManifestFromGitHubRelease() {
        val release = """{"tag_name":"v0.1.42","html_url":"https://github.com/fooskow/bolt-native/releases/tag/v0.1.42",
          "published_at":"2026-12-12T13:00:00Z","body":"## Novità\n- Companion per Jak 2\n- **Driver**: fallback più rapido\n<!-- versionCode: 42 -->\nGrazie!",
          "assets":[{"name":"bolt-native-0.1.42.apk","browser_download_url":"https://github.com/x/apk","size":104857600},
                    {"name":"update.json","browser_download_url":"https://github.com/x/update.json","size":200}]}"""
        val sha = "a".repeat(64)
        val manifest = """{"format":1,"versionCode":42,"versionName":"0.1.42","apk":"bolt-native-0.1.42.apk","sha256":"$sha","minSdk":28}"""
        val u = UpdateInfo.parse(release, manifest)
        assertEquals(42, u.versionCode)
        assertEquals("https://github.com/x/apk", u.apkUrl)
        assertEquals(104857600L, u.apkSize)
        assertTrue(u.isNewerThan(41))
        assertFalse(u.isNewerThan(42))
        assertEquals("https://github.com/x/update.json", UpdateInfo.assets(release)[UpdateInfo.MANIFEST_ASSET]?.first)
        val blocks = UpdateInfo.changelogBlocks(u.changelog)
        assertEquals(UpdateInfo.Block.Heading("Novità"), blocks[0])
        assertEquals(UpdateInfo.Block.Bullet("Driver: fallback più rapido"), blocks[2])
        assertEquals(4, blocks.size) // the HTML comment is dropped
        // A manifest naming an asset the release lacks, or a bad hash, is refused.
        for (bad in listOf(manifest.replace("bolt-native-0.1.42.apk", "missing.apk"), manifest.replace(sha, "xyz"))) {
            try {
                UpdateInfo.parse(release, bad)
                fail("accepted: $bad")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun hostedAndNewEnginesAreWired() {
        val sh = engines["safehouse"]!!.hosted!!
        assertEquals("org.safehouse.android.DirectActivity", sh.activity)
        assertEquals(listOf("--install", "\${DISC}"), sh.install)
        assertEquals(listOf("--play", "\${GAME}"), sh.play)
        assertTrue(engines["safehouse"]!!.needsIso)
        for (g in catalog.games.filter { it.engine == "safehouse" }) assertNotNull("${g.id} engineGame", g.engineGame)
        val tp = engines["twinpocket"]!!.launch!!
        assertEquals("bolt-twinsanity", tp.library)
        assertEquals(listOf("--te-iso", "\${DISC}"), tp.args)
        for (g in catalog.games.filter { it.tier == Tier.SOON }) assertEquals("pending", g.engine)
    }

    @Test
    fun progressParserReadsEngineOutput() {
        val p = dev.boltnative.build.ProgressParser
        fun near(a: Float, b: Float?) = assertTrue("$a vs $b", b != null && kotlin.math.abs(a - b) < 0.001f)
        near(0.42f, p.fraction("converting levels 42%"))
        near(0.15f, p.fraction("[12/80] veldin.wad"))
        near(0.5f, p.fraction("level 3 / 6: done"))
        assertNull(p.fraction("reading /data/user/0/files/a/b"))
        assertNull(p.fraction("no numbers here"))
    }

    @Test
    fun hostedProgressFollowsSafeHouseEvents() {
        val out = """
            Disc: Sly 2 (USA) -> /x/installations/sly2
            {"stage":"validate","completed":1,"total":1,"item":""}
            {"stage":"levels","completed":20,"total":80,"item":"jb_intro"}
        """.trimIndent()
        val p = dev.boltnative.engine.HostedProgress.parse(out)!!
        assertEquals("Conversione dei livelli", p.label)
        assertTrue(kotlin.math.abs(p.fraction - 0.25f) < 0.001f)
        assertFalse(p.done)
        val done = dev.boltnative.engine.HostedProgress.parse(out + "\n{\"stage\":\"complete\",\"completed\":1,\"total\":1,\"item\":\"\"}")!!
        assertTrue(done.done)
        assertNull(done.error)
        val err = dev.boltnative.engine.HostedProgress.parse("{\"stage\":\"error\",\"completed\":0,\"total\":0,\"item\":\"disco non valido\"}")!!
        assertEquals("disco non valido", err.error)
        assertNull(dev.boltnative.engine.HostedProgress.parse("niente"))
    }

    @Test
    fun engineSettingsFollowTheGamePage() {
        val es = dev.boltnative.engine.EngineSettings
        val o30 = dev.boltnative.engine.EngineSettings.Options(30, "eco")
        assertEquals("(settings\n  (fps 30)\n  (vsync #t))", es.openGoal("(settings\n  (fps 60)\n  (vsync #t))", o30))
        val rac = es.openRac("frame_rate = display\nvsync = on\n", o30)
        assertTrue(rac.contains("frame_rate = 30") && rac.contains("render_scale = 75") && rac.contains("vsync = on"))
        assertEquals("video.frame_rate = 30\n", es.twinPocket("", o30))
        assertTrue(es.twinPocket("[video]\nframe_rate = 60\nscale = 2\n", o30).contains("frame_rate = 30"))
        val sly = es.safeHouse("[Display]\nAspect Ratio = 16:9\nFrame Rate Limit = 60\n\n[Audio]\nVolume = 1\n", dev.boltnative.engine.EngineSettings.Options(120, "balanced"))
        assertTrue(sly.contains("Frame Rate Limit = 120") && sly.contains("[Audio]") && sly.contains("Aspect Ratio = 16:9"))
        assertTrue(es.safeHouse("", o30).contains("[Display]\nFrame Rate Limit = 30"))
        val lang = es.safeHouse("[Language]\nLanguage = Auto\n", dev.boltnative.engine.EngineSettings.Options(30, "eco", language = "Italian"), rendererChoice = true)
        assertTrue(lang.contains("Language = Italian") && !lang.contains("Language = Auto"))
        assertTrue(es.safeHouse("", o30, rendererChoice = true).contains("Language = Auto"))
    }

    @Test
    fun palSlyDiscsAreRecognized() {
        assertEquals("sly2", catalog.match("SCES_525.29")?.game?.id)
        assertEquals("sly2", catalog.match("SCUS-97316")?.game?.id)
        assertEquals("sly3", catalog.match("SCUS_974.64")?.game?.id)
        // Sly 3's European disc: supported through Bolt's USA->PAL address map (PAL region).
        assertEquals("sly3", catalog.match("SCES_534.09")?.game?.id)
        assertEquals("PAL", catalog.match("SCES-53409")?.serial?.region)
        assertNull(catalog.unsupportedReason("SCES_534.09"))
    }

    @Test
    fun buttonMapSwapsAndDropsMovedButtons() {
        val swap = dev.boltnative.input.ButtonMap.DEFAULT
            .with(P.CROSS, P.CIRCLE.engineCode).with(P.CIRCLE, P.CROSS.engineCode)
        assertEquals(mapOf(97 to 96, 96 to 97), swap.table())
        // Cross moved to R1's key: the A key no longer plays anything, R1's key plays Cross, R1 is off.
        val moved = dev.boltnative.input.ButtonMap.DEFAULT.with(P.CROSS, P.R1.engineCode)
        assertEquals(0, moved.table()[96])
        assertEquals(96, moved.table()[103])
        val back = dev.boltnative.input.ButtonMap.decode(swap.encode())
        assertEquals(swap.table(), back.table())
        assertTrue(dev.boltnative.input.ButtonMap.DEFAULT.table().isEmpty())
        assertEquals(swap.table(), dev.boltnative.input.ButtonMap.parseTable(dev.boltnative.input.ButtonMap.tableText(swap)))
    }
}

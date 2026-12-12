package dev.boltnative.engine

import android.content.Context
import android.system.Os
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Runs an engine's setup program (extractor, compiler, level converter).
 *
 * Android only executes programs from an app's native library folder (W^X on app data since
 * Android 10), so engine tools ship in the APK as lib<name>.so and run from there. A "lib:<name>"
 * program is linked into files/bin/<name> (a symlink to nativeLibraryDir/lib<name>.so), so tools
 * that re-exec themselves or look at argv[0] see a normal name. This is the same scheme OpenRAC
 * uses for its bundled CPython and Clang.
 */
class ProcessRunner(private val context: Context) {

    class StepFailed(val step: String, val exitCode: Int, val tail: String) :
        Exception("«$step» terminato con codice $exitCode")

    private val binDir = File(context.filesDir, "bin").apply { mkdirs() }

    fun resolve(program: String): String {
        if (!program.startsWith("lib:")) return program
        val name = program.removePrefix("lib:")
        val lib = File(context.applicationInfo.nativeLibraryDir, "lib$name.so")
        require(lib.exists()) { "Componente mancante nell'APK: lib$name.so (motore non incluso in questa build)" }
        val link = File(binDir, name)
        if (link.exists() || isSymlink(link)) link.delete()
        Os.symlink(lib.path, link.path)
        return link.path
    }

    /**
     * Runs one step, appending its output to `log` and passing each line to `onLine`.
     * `isCancelled` is polled; a cancelled step is killed (SIGTERM, then SIGKILL after 5 s).
     */
    fun run(
        step: SetupStep,
        args: List<String>,
        env: Map<String, String>,
        cwd: File?,
        log: File,
        onLine: (String) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        val cmd = listOf(resolve(step.program)) + args
        val pb = ProcessBuilder(cmd).redirectErrorStream(true)
        cwd?.let { pb.directory(it.apply { mkdirs() }) }
        pb.environment().apply {
            put("HOME", context.filesDir.path)
            put("TMPDIR", context.cacheDir.path)
            put("LD_LIBRARY_PATH", context.applicationInfo.nativeLibraryDir)
            putAll(env)
        }
        val writer = java.io.FileWriter(log, true).buffered()
        writer.write("\n$ ${cmd.joinToString(" ") { if (' ' in it) "\"$it\"" else it }}\n")
        writer.flush()
        val proc = pb.start()
        val tail = ArrayDeque<String>()
        val reader = Thread {
            proc.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    writer.write(line)
                    writer.newLine()
                    synchronized(tail) {
                        tail.addLast(line)
                        while (tail.size > 40) tail.removeFirst()
                    }
                    onLine(line)
                }
            }
            writer.flush()
        }.apply { start() }

        while (!proc.waitFor(500, TimeUnit.MILLISECONDS)) {
            if (isCancelled()) {
                proc.destroy()
                if (!proc.waitFor(5, TimeUnit.SECONDS)) proc.destroyForcibly()
                reader.join(2000)
                writer.close()
                throw InterruptedException("annullato")
            }
        }
        reader.join(5000)
        writer.close()
        val code = proc.exitValue()
        if (code != 0) throw StepFailed(step.label, code, synchronized(tail) { tail.joinToString("\n") })
    }

    private fun isSymlink(f: File) = runCatching { f.canonicalPath != f.absolutePath }.getOrDefault(false)
}

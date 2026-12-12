package dev.boltnative.core

/** Progress callback for long native operations. Called from the calling thread. */
fun interface ProgressListener {
    /** @return false to cancel. */
    fun onProgress(done: Long, total: Long): Boolean
}

/** JNI bridge to libboltcore.so (app/src/main/cpp/jni/bolt_jni.cpp). */
object NativeCore {
    @Volatile
    private var loaded = false

    fun load() {
        if (loaded) return
        synchronized(this) {
            if (!loaded) {
                System.loadLibrary("boltcore")
                loaded = true
            }
        }
    }

    /** Identity JSON (see disc.h to_json) or {"error": "..."}. */
    external fun identifyDisc(path: String): String

    /** Converts a CSO/CHD/BIN image to a plain ISO. Returns null on success, else the error. */
    external fun convertToIso(src: String, dst: String, listener: ProgressListener?): String?

    /** Probes a driver package; empty library = system driver. JSON (see gpu_driver.h). */
    external fun probeDriver(driverDir: String, library: String, nativeLibDir: String): String

    /** CPU cores and clusters JSON. */
    external fun cpuTopology(): String

    /** Pins the calling thread to the fastest clusters. 0 on success. */
    external fun pinToFastCores(clusters: Int): Int

    /** Publishes the thermal governor's decision to engines (bolt/runtime.h). */
    external fun publishPolicy(level: Int, fpsCap: Int, resolutionScale: Float)
}

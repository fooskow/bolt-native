package dev.boltnative.drivers

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import dev.boltnative.core.NativeCore
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Loads a driver package and creates a Vulkan instance on it, in its own throw-away process
 * (":probe" in the manifest). A broken driver may crash, and a loaded driver can never be
 * unloaded: neither may happen in the launcher's process. The process exits after each probe.
 */
class DriverProbeService : Service() {

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            val dir = msg.data.getString(KEY_DIR).orEmpty()
            val lib = msg.data.getString(KEY_LIB).orEmpty()
            val replyTo = msg.replyTo
            Thread {
                val json = runCatching {
                    NativeCore.load()
                    NativeCore.probeDriver(dir, lib, applicationInfo.nativeLibraryDir)
                }.getOrElse { """{"loaded":false,"instance":false,"detail":"${it.message}"}""" }
                runCatching {
                    replyTo?.send(Message.obtain(null, MSG_RESULT).apply { data = Bundle().apply { putString(KEY_JSON, json) } })
                }
                // Leave nothing loaded behind: the next probe gets a fresh process.
                Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 200)
            }.start()
        }
    }

    override fun onBind(intent: Intent?): IBinder = Messenger(handler).binder

    companion object {
        private const val MSG_PROBE = 1
        private const val MSG_RESULT = 2
        private const val KEY_DIR = "dir"
        private const val KEY_LIB = "lib"
        private const val KEY_JSON = "json"

        /** Probes `pkg` (null = the system driver). Returns the probe JSON, or null on timeout/crash. */
        suspend fun probe(context: Context, pkg: DriverManager.Installed?): String? = withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine { cont ->
                val replies = Messenger(object : Handler(Looper.getMainLooper()) {
                    override fun handleMessage(msg: Message) {
                        if (msg.what == MSG_RESULT && cont.isActive) cont.resume(msg.data.getString(KEY_JSON))
                    }
                })
                val conn = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                        val m = Message.obtain(null, MSG_PROBE).apply {
                            data = Bundle().apply {
                                putString(KEY_DIR, pkg?.dir?.path.orEmpty())
                                putString(KEY_LIB, pkg?.meta?.libraryName.orEmpty())
                            }
                            replyTo = replies
                        }
                        runCatching { Messenger(binder).send(m) }
                    }

                    // The probe process died (driver crashed, or our own exit after replying).
                    override fun onServiceDisconnected(name: ComponentName?) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
                val intent = Intent(context, DriverProbeService::class.java)
                context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
                cont.invokeOnCancellation { runCatching { context.unbindService(conn) } }
            }
        }
    }
}

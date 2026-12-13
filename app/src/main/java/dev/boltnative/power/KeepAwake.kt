package dev.boltnative.power

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/**
 * Keeps the CPU running while a port is being built, so it goes on with the screens off (power
 * button, or Bolt's own "spegni schermi"). One partial wake lock per job, released when the job
 * ends; a timeout guards against a job that never reports back.
 */
object KeepAwake {
    private val locks = mutableMapOf<String, PowerManager.WakeLock>()

    @SuppressLint("WakelockTimeout")
    @Synchronized
    fun acquire(context: Context, tag: String, timeoutMs: Long = 8 * 60 * 60 * 1000L) {
        if (locks[tag]?.isHeld == true) return
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BoltNative:$tag").apply {
            setReferenceCounted(false)
            acquire(timeoutMs)
        }
        locks[tag] = lock
    }

    @Synchronized
    fun release(tag: String) {
        locks.remove(tag)?.let { if (it.isHeld) it.release() }
    }

    @Synchronized
    fun anyHeld(): Boolean = locks.values.any { it.isHeld }

    /** Android's battery optimization can still pause a long job in deep sleep: Bolt asks to be exempt. */
    fun isExempt(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(context.packageName)

    @SuppressLint("BatteryLife")
    fun requestExemption(context: Context) {
        val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(i) }.onFailure {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}

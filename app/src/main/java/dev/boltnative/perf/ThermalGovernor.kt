package dev.boltnative.perf

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import dev.boltnative.core.NativeCore

/**
 * Runs in the game process: samples Android's thermal state every 2 s, feeds [ThermalPolicy], and
 * publishes the decision to the engine through libboltcore (bolt_runtime_publish_policy), where
 * Bolt-hooked engines read the fps cap / resolution scale and ADPF retargets the CPU.
 *
 * getThermalHeadroom is rate-limited by the system (about once per second) and costs a binder
 * call; 2 s is plenty for something that changes over tens of seconds.
 */
class ThermalGovernor(private val context: Context, profile: String, private val targetFps: Int) {

    data class Status(val level: Int, val fpsCap: Int, val scale: Float, val headroom: Float, val batteryTempC: Float)

    private val pm = context.getSystemService(PowerManager::class.java)
    private val policy = ThermalPolicy(ThermalPolicy.profileOf(profile))
    private val handler = Handler(Looper.getMainLooper())
    private var thermalStatus = 0
    @Volatile
    private var last = Status(0, targetFps, 1f, Float.NaN, Float.NaN)
    private var listener: PowerManager.OnThermalStatusChangedListener? = null
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            sample()
            handler.postDelayed(this, 2000)
        }
    }

    fun start() {
        running = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            thermalStatus = pm.currentThermalStatus
            listener = PowerManager.OnThermalStatusChangedListener { s ->
                thermalStatus = s
                sample()
            }.also { pm.addThermalStatusListener(it) }
        }
        handler.post(tick)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tick)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) listener?.let { pm.removeThermalStatusListener(it) }
    }

    fun status(): Status = last

    private fun sample() {
        val headroom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) pm.getThermalHeadroom(10) else Float.NaN
        val temp = batteryTemp()
        val d = policy.update(headroom, thermalStatus, targetFps, temp, dev.boltnative.Bolt.settings.tempLimitC)
        if (d.level != last.level || d.fpsCap != last.fpsCap) Log.i("BoltThermal", d.reason)
        NativeCore.publishPolicy(d.level, d.fpsCap, d.resolutionScale)
        last = Status(d.level, d.fpsCap, d.resolutionScale, headroom, temp)
    }

    /** Battery temperature, a decent proxy for "how warm the Thor feels in the hands". */
    private fun batteryTemp(): Float {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return Float.NaN
        val t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        return if (t == Int.MIN_VALUE) Float.NaN else t / 10f
    }
}

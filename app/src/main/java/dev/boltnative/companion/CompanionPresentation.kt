package dev.boltnative.companion

import android.app.Presentation
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import dev.boltnative.perf.ThermalGovernor
import java.io.File
import java.io.RandomAccessFile
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * The AYN Thor's bottom screen while a game runs: live collectibles from the engine's telemetry
 * (Telemetry.kt) plus the thermal governor's state, drawn in Bolt's PS2 style.
 *
 * Deliberately a plain View with a Canvas, not Compose: it lives in the game process next to the
 * engine, redraws 4 times a second, and must cost close to nothing.
 */
class CompanionPresentation(
    context: Context,
    display: Display,
    private val companionId: String,
    private val telemetryPath: String,
    private val thermal: () -> ThermalGovernor.Status?,
) : Presentation(context, display) {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var view: CompanionView
    private var map: MappedByteBuffer? = null

    private val poll = object : Runnable {
        override fun run() {
            val buf = map ?: openMap()
            view.snapshot = buf?.let { Telemetry.read(it) }
            view.thermal = thermal()
            view.invalidate()
            handler.postDelayed(this, 250)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = CompanionView(context, CompanionLayouts.forGame(companionId))
        setContentView(view)
    }

    override fun onStart() {
        super.onStart()
        handler.post(poll)
    }

    override fun onStop() {
        handler.removeCallbacks(poll)
        super.onStop()
    }

    private fun openMap(): MappedByteBuffer? {
        val f = File(telemetryPath)
        if (!f.exists() || f.length() < Telemetry.SIZE) return null
        return runCatching {
            RandomAccessFile(f, "r").use { raf -> raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, Telemetry.SIZE.toLong()) }
        }.getOrNull()?.also { map = it }
    }
}

/** Draws the companion panel. Colours follow the launcher's PS2 theme (ui/theme/Theme.kt). */
class CompanionView(context: Context, private val layout: CompanionLayouts.Layout?) : View(context) {
    var snapshot: Telemetry.Snapshot? = null
    var thermal: ThermalGovernor.Status? = null

    private val dp = resources.displayMetrics.density
    private val bg = Paint()
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE8ECFF.toInt(); textSize = 22 * dp; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9AA6D8.toInt(); textSize = 15 * dp; letterSpacing = 0.05f }
    private val value = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); textSize = 26 * dp; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val bigValue = Paint(value).apply { textSize = 40 * dp }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7F8AC0.toInt(); textSize = 12 * dp }
    private val rect = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        bg.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF02041A.toInt(), 0xFF0B1450.toInt(), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        canvas.drawRect(0f, 0f, w, height.toFloat(), bg)
        val pad = 20 * dp
        var y = pad + title.textSize
        val s = snapshot
        canvas.drawText((layout?.title ?: "Bolt Native").uppercase(), pad, y, title)
        y += 8 * dp
        val area = s?.area?.takeIf { it.isNotBlank() }
        if (area != null) {
            y += label.textSize + 4 * dp
            canvas.drawText("${layout?.areaLabel ?: "Zona"}: $area", pad, y, label)
        }
        y += 18 * dp
        if (layout == null || s == null) {
            canvas.drawText(if (layout == null) "Companion non disponibile" else "In attesa del gioco…", pad, y + label.textSize, label)
        } else {
            for (row in layout.rows) {
                val c = s.counter(row.key) ?: continue
                val vp = if (row.big) bigValue else value
                y += label.textSize
                canvas.drawText(row.label, pad, y, label)
                y += vp.textSize + 2 * dp
                fill.color = row.color.toInt()
                vp.color = row.color.toInt()
                canvas.drawText(CompanionLayouts.format(c), pad, y, vp)
                CompanionLayouts.progress(c)?.let { p ->
                    y += 8 * dp
                    rect.set(pad, y, w - pad, y + 6 * dp)
                    canvas.drawRoundRect(rect, 3 * dp, 3 * dp, track)
                    rect.right = pad + (w - 2 * pad) * p
                    canvas.drawRoundRect(rect, 3 * dp, 3 * dp, fill)
                    y += 6 * dp
                }
                y += 16 * dp
            }
        }
        thermal?.let { t ->
            val temp = if (t.batteryTempC.isNaN()) "—" else "%.0f°C".format(t.batteryTempC)
            val state = when (t.level) { 0 -> "fresco"; 1 -> "tiepido"; 2 -> "caldo"; else -> "critico" }
            canvas.drawText("Batteria $temp · $state · limite ${t.fpsCap} fps", pad, height - pad, small)
        }
    }
}

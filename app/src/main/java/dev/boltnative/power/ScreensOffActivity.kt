package dev.boltnative.power

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import dev.boltnative.Bolt
import dev.boltnative.library.InstallState

/**
 * "Spegni schermi", as in Peanuts Native: both of the Thor's screens go black with the backlight at
 * its minimum (on AMOLED black pixels are off), the porting keeps running, and a double tap or any
 * button brings them back. One copy of this activity covers each display.
 */
class ScreensOffActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var hint: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        open += this
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = 0f }
        hint = TextView(this).apply {
            setTextColor(Color.rgb(70, 90, 140))
            textSize = 14f
            gravity = Gravity.CENTER
            text = "Schermi spenti, il porting continua.\nTocca due volte o premi un tasto per riaccendere."
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(hint, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        }
        setContentView(root)
        hideBars()
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onDoubleTap(e: MotionEvent): Boolean { wakeAll(); return true }
        })
        root.setOnTouchListener { v, e -> taps.onTouchEvent(e).also { if (e.action == MotionEvent.ACTION_UP) v.performClick() } }
        handler.postDelayed({ hint.visibility = View.GONE }, 4000)
        watchForEnd()
    }

    /** When no port is running any more the screens come back by themselves, so the result is seen. */
    private fun watchForEnd() {
        handler.postDelayed({
            val busy = Bolt.library.all().any { it.state == InstallState.QUEUED || it.state == InstallState.SETTING_UP } ||
                KeepAwake.anyHeld()
            if (!busy && autoWake) wakeAll() else watchForEnd()
        }, 5000)
    }

    private fun hideBars() {
        if (android.os.Build.VERSION.SDK_INT < 30) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            return
        }
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Volume keys keep their normal job; every other button wakes the screens.
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_UP) wakeAll()
        return true
    }

    override fun onDestroy() {
        open -= this
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private val open = mutableSetOf<ScreensOffActivity>()
        private var autoWake = true

        fun wakeAll() {
            open.toList().forEach { it.finish() }
        }

        /** Blacks out every screen of the device (the Thor has two). */
        fun start(context: Context, wakeWhenDone: Boolean = true) {
            autoWake = wakeWhenDone
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val displays = dm.displays.filter { it.state != Display.STATE_OFF }.ifEmpty { listOf(dm.getDisplay(Display.DEFAULT_DISPLAY)) }
            for (d in displays) {
                val intent = Intent(context, ScreensOffActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                val opts = ActivityOptions.makeBasic().setLaunchDisplayId(d.displayId)
                runCatching { context.startActivity(intent, opts.toBundle()) }
            }
        }
    }
}

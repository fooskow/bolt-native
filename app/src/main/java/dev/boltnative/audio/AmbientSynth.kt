package dev.boltnative.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * The menus' ambience: a slow, airy drone generated in real time (no audio files), in the mood of
 * the PS2 system screens: two detuned low voices, a soft fifth that breathes in and out, and a
 * faint filtered-noise shimmer. Original sound; very quiet; mono 22 kHz to cost almost nothing.
 */
class AmbientSynth {
    @Volatile
    private var running = false
    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "BoltAmbience").apply {
            priority = Thread.MIN_PRIORITY
            start()
        }
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
    }

    private fun loop() {
        val rate = 22050
        val frames = 1024
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(minBuf, frames * 4 * 4))
            .build()
        val buf = FloatArray(frames)
        val rnd = Random(3)
        var t = 0.0
        var noiseLp = 0.0
        var fade = 0.0
        track.play()
        try {
            while (running || fade > 0.001) {
                fade = if (running) minOf(1.0, fade + 0.002) else fade * 0.995
                for (i in 0 until frames) {
                    val breathe = 0.5 + 0.5 * sin(2 * PI * t / 11.0)
                    val v1 = sin(2 * PI * 55.0 * t)
                    val v2 = sin(2 * PI * 55.4 * t + 0.3)
                    val fifth = sin(2 * PI * 82.4 * t) * breathe
                    val air = sin(2 * PI * 220.0 * t + sin(2 * PI * 0.07 * t) * 2.0) * 0.15 * breathe
                    noiseLp += 0.02 * ((rnd.nextDouble() * 2 - 1) - noiseLp)
                    val s = (v1 + v2) * 0.35 + fifth * 0.25 + air + noiseLp * 0.6
                    buf[i] = (s * 0.045 * fade).toFloat()
                    t += 1.0 / rate
                }
                track.write(buf, 0, frames, AudioTrack.WRITE_BLOCKING)
            }
        } finally {
            track.stop()
            track.release()
        }
    }
}

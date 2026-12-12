package dev.boltnative.ui.ps2

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import dev.boltnative.ui.theme.Ps2
import kotlin.math.sin
import kotlin.random.Random

/**
 * The launcher's backdrop: a dark blue void with fields of translucent crystal "towers" (columns
 * of stacked blocks) receding into fog, drifting slowly, and motes of light rising, the mood of
 * the PS2's system screens drawn from scratch.
 *
 * Cheap by design: ~60 rectangles and ~40 dots per frame, no shaders, no bitmaps. `rise` (0..1)
 * lets the boot intro grow the towers out of the floor.
 */
@Composable
fun Ps2Background(modifier: Modifier = Modifier, rise: Float = 1f, accent: Color = Ps2.Glow) {
    val towers = remember { makeTowers(Random(7)) }
    val motes = remember { makeMotes(Random(11)) }
    val t by rememberInfiniteTransition(label = "bg").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Restart),
        label = "drift",
    )
    Canvas(modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Ps2.Void, Ps2.Deep, Ps2.Navy, Ps2.Deep)))
        // Floor glow
        drawRect(
            Brush.radialGradient(
                listOf(accent.copy(alpha = 0.28f), Color.Transparent),
                center = Offset(size.width * 0.5f, size.height * 1.05f), radius = size.width * 0.75f,
            )
        )
        for (tw in towers) drawTower(tw, t, rise, accent)
        for (m in motes) drawMote(m, t)
        // Fog band over the horizon
        drawRect(
            Brush.verticalGradient(
                0.45f to Color.Transparent, 0.62f to Ps2.Navy.copy(alpha = 0.55f), 0.80f to Color.Transparent,
            )
        )
    }
}

private class Tower(val x: Float, val depth: Float, val blocks: Int, val phase: Float, val width: Float)
private class Mote(val x: Float, val speed: Float, val phase: Float, val size: Float)

private fun makeTowers(r: Random) = List(26) {
    Tower(x = r.nextFloat() * 1.4f - 0.2f, depth = 0.25f + r.nextFloat() * 0.75f, blocks = 3 + r.nextInt(9),
        phase = r.nextFloat(), width = 0.018f + r.nextFloat() * 0.02f)
}.sortedBy { it.depth } // far first

private fun makeMotes(r: Random) = List(40) {
    Mote(x = r.nextFloat(), speed = 0.3f + r.nextFloat(), phase = r.nextFloat(), size = 1f + r.nextFloat() * 2.5f)
}

private fun DrawScope.drawTower(tw: Tower, t: Float, rise: Float, accent: Color) {
    val near = 1f - tw.depth // 0 far .. 1 near
    val horizon = size.height * 0.62f
    val floorY = horizon + (size.height - horizon) * (0.15f + near * 0.85f)
    val drift = ((tw.x + t * (0.02f + near * 0.05f)) % 1.4f) - 0.2f
    val cx = size.width * drift
    val w = size.width * tw.width * (0.4f + near)
    val blockH = w * 0.9f
    val shown = (tw.blocks * rise).toInt().coerceAtMost(tw.blocks)
    val alpha = 0.10f + near * 0.35f
    for (i in 0 until shown) {
        val bob = sin((t * 6.283f * 3f) + tw.phase * 6.283f + i * 0.4f) * blockH * 0.04f
        val y = floorY - (i + 1) * (blockH * 1.08f) + bob
        val a = alpha * (1f - i / (tw.blocks + 2f))
        drawRect(
            Brush.verticalGradient(listOf(Ps2.Crystal.copy(alpha = a), accent.copy(alpha = a * 0.5f)), startY = y, endY = y + blockH),
            topLeft = Offset(cx - w / 2, y), size = Size(w, blockH),
        )
        // bright top edge, like light catching glass
        drawRect(Ps2.Ice.copy(alpha = a * 0.9f), topLeft = Offset(cx - w / 2, y), size = Size(w, blockH * 0.06f))
    }
}

private fun DrawScope.drawMote(m: Mote, t: Float) {
    val y = size.height * (1f - ((t * m.speed * 8f + m.phase) % 1f))
    val x = size.width * (m.x + sin((t * 20f + m.phase) * 6.283f) * 0.01f)
    val a = 0.15f + 0.35f * (y / size.height)
    drawCircle(Ps2.Crystal.copy(alpha = a), radius = m.size, center = Offset(x, y))
}

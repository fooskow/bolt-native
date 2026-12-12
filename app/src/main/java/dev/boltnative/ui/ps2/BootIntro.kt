package dev.boltnative.ui.ps2

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import dev.boltnative.ui.theme.Ps2
import kotlinx.coroutines.launch

/**
 * Boot sequence (about 3 s, tap to skip): darkness, a bloom of blue light, towers rising out of
 * the floor, then the Bolt mark and the name. Plays once per app start.
 */
@Composable
fun BootIntro(onDone: () -> Unit) {
    val bloom = remember { Animatable(0f) }
    val rise = remember { Animatable(0f) }
    val title = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { bloom.animateTo(1f, tween(1200, easing = FastOutSlowInEasing)) }
        launch { rise.animateTo(1f, tween(1800, delayMillis = 500, easing = FastOutSlowInEasing)) }
        title.animateTo(1f, tween(900, delayMillis = 1500))
        kotlinx.coroutines.delay(700)
        onDone()
    }
    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) { onDone() },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().alpha(bloom.value)) { Ps2Background(rise = rise.value) }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.alpha(title.value)) {
            BoltMark(Modifier.size(72.dp))
            Spacer(Modifier.height(16.dp))
            Text("BOLT NATIVE", style = MaterialTheme.typography.displaySmall, color = Ps2.Ice)
            Spacer(Modifier.height(6.dp))
            Text("PLAYSTATION 2 · NATIVO SU AYN THOR", style = MaterialTheme.typography.labelSmall, color = Ps2.Dim)
        }
    }
}

/** Bolt's mark: a hex nut with a lightning cut, drawn as paths (no bitmap). */
@Composable
fun BoltMark(modifier: Modifier = Modifier, color: Color = Ps2.Crystal) {
    Canvas(modifier) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.minDimension / 2
        val hex = Path().apply {
            for (i in 0 until 6) {
                val a = Math.toRadians((60.0 * i) - 30.0)
                val p = Offset(c.x + r * Math.cos(a).toFloat(), c.y + r * Math.sin(a).toFloat())
                if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
            }
            close()
        }
        drawPath(hex, Brush.linearGradient(listOf(color, Ps2.Glow), start = Offset.Zero, end = Offset(size.width, size.height)))
        drawCircle(Ps2.Void, radius = r * 0.42f, center = c)
        val bolt = Path().apply {
            moveTo(c.x + r * 0.10f, c.y - r * 0.38f)
            lineTo(c.x - r * 0.16f, c.y + r * 0.04f)
            lineTo(c.x + r * 0.02f, c.y + r * 0.04f)
            lineTo(c.x - r * 0.08f, c.y + r * 0.38f)
            lineTo(c.x + r * 0.18f, c.y - r * 0.06f)
            lineTo(c.x + r * 0.00f, c.y - r * 0.06f)
            close()
        }
        drawPath(bolt, Ps2.Ice)
    }
}

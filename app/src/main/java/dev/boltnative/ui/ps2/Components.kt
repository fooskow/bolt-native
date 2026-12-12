package dev.boltnative.ui.ps2

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.boltnative.catalog.Game
import dev.boltnative.library.InstallState
import dev.boltnative.library.InstalledGame
import dev.boltnative.ui.theme.Ps2
import kotlin.math.cos
import kotlin.math.sin

/** Translucent glass panel, the PS2 browser's info boxes. */
@Composable
fun GlassPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(Ps2.Panel, Ps2.Panel.copy(alpha = 0.08f))))
            .border(1.dp, Ps2.PanelBorder, RoundedCornerShape(10.dp))
            .padding(16.dp)
    ) { content() }
}

@Composable
fun Ps2Button(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, accent: Color = Ps2.Crystal) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier,
        border = BorderStroke(1.dp, if (enabled) accent else Ps2.Faint),
        shape = RoundedCornerShape(6.dp),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    ) { Text(text.uppercase(), style = MaterialTheme.typography.labelLarge, color = if (enabled) accent else Ps2.Faint) }
}

@Composable
fun TierBadge(game: Game, modifier: Modifier = Modifier) {
    val c = Ps2.tierColor(game.tier.label)
    Text(
        "TIER ${game.tier.label}", style = MaterialTheme.typography.labelSmall, color = c,
        modifier = modifier.border(1.dp, c.copy(alpha = 0.7f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

fun stateLabel(inst: InstalledGame?): Pair<String, Color> = when (inst?.state) {
    null -> "Disco non importato" to Ps2.Faint
    InstallState.NOT_SET_UP -> "Da installare" to Ps2.Dim
    InstallState.QUEUED -> "In coda" to Ps2.Warn
    InstallState.SETTING_UP -> "Installazione…" to Ps2.Crystal
    InstallState.READY -> "Pronto" to Ps2.Ok
    InstallState.FAILED -> "Errore" to Ps2.Bad
}

/** A slowly turning crystal cube, like a save icon on the memory card screen. */
@Composable
fun SaveCube(color: Color, modifier: Modifier = Modifier, spinning: Boolean = true) {
    val angle by rememberInfiniteTransition(label = "cube").animateFloat(
        0f, 6.2832f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "a",
    )
    val a = if (spinning) angle else 0.6f
    Canvas(modifier) {
        val c = Offset(size.width / 2, size.height / 2)
        val s = size.minDimension * 0.30f
        // Cube vertices rotated around Y, then tilted for an isometric look.
        val pts = listOf(
            floatArrayOf(-1f, -1f, -1f), floatArrayOf(1f, -1f, -1f), floatArrayOf(1f, 1f, -1f), floatArrayOf(-1f, 1f, -1f),
            floatArrayOf(-1f, -1f, 1f), floatArrayOf(1f, -1f, 1f), floatArrayOf(1f, 1f, 1f), floatArrayOf(-1f, 1f, 1f),
        ).map { v ->
            val x = v[0] * cos(a) - v[2] * sin(a)
            val z = v[0] * sin(a) + v[2] * cos(a)
            val y = v[1] * 0.92f - z * 0.35f
            Offset(c.x + x * s, c.y + y * s) to z
        }
        val faces = listOf(
            listOf(0, 1, 2, 3), listOf(4, 5, 6, 7), listOf(0, 1, 5, 4),
            listOf(2, 3, 7, 6), listOf(1, 2, 6, 5), listOf(0, 3, 7, 4),
        ).sortedBy { f -> f.sumOf { pts[it].second.toDouble() } }
        faces.forEachIndexed { i, f ->
            val path = Path().apply {
                moveTo(pts[f[0]].first.x, pts[f[0]].first.y)
                for (k in 1 until 4) lineTo(pts[f[k]].first.x, pts[f[k]].first.y)
                close()
            }
            val light = 0.12f + 0.10f * i
            drawPath(path, color.copy(alpha = light))
            drawPath(path, Ps2.Ice.copy(alpha = 0.35f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2f))
        }
    }
}

@Composable
fun GameTile(game: Game, inst: InstalledGame?, accent: Color, onClick: () -> Unit) {
    val (label, labelColor) = stateLabel(inst)
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(Ps2.Panel, Color.Transparent)))
            .border(1.dp, if (inst != null) accent.copy(alpha = 0.6f) else Ps2.PanelBorder.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(12.dp)
    ) {
        // The game's cover (PS2 box proportions), the spinning save cube while it loads or if none.
        Box(Modifier.fillMaxWidth().aspectRatio(0.72f), contentAlignment = Alignment.Center) {
            dev.boltnative.covers.GameCover(
                game,
                Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
            ) { SaveCube(accent, Modifier.size(96.dp), spinning = inst?.state == InstallState.READY) }
            TierBadge(game, Modifier.align(Alignment.TopEnd).padding(4.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(game.title, style = MaterialTheme.typography.titleMedium, color = Ps2.Ice, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(labelColor))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = labelColor)
        }
        if (inst?.state == InstallState.SETTING_UP) {
            Spacer(Modifier.height(6.dp))
            if (inst.progress < 0f) {
                androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp), color = accent)
            } else {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { inst.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp), color = accent,
                )
            }
        }
    }
}

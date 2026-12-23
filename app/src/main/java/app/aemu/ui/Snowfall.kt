/* December snowfall on the home screen, 2026-12-23. GPL-3.0; see NOTICE.md. */
package app.aemu.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import java.util.Calendar
import kotlin.math.sin
import kotlin.random.Random

/** Snow falls on the home screen in December only — the rest of the year, none. */
internal object DecemberSnow {
    fun snowsInMonth(month: Int): Boolean = month == Calendar.DECEMBER

    fun snowsNow(): Boolean = snowsInMonth(Calendar.getInstance().get(Calendar.MONTH))
}

private class Flake(
    val x: Float,          // 0..1 across the screen
    val phase: Float,      // 0..1 down the screen at t=0
    val radius: Float,     // px-ish, scaled by density at draw time
    val fallSeconds: Float,
    val sway: Float,       // sideways drift amplitude, fraction of width
    val swaySeconds: Float,
    val alpha: Float,
)

/**
 * A light snowfall overlay for the library (home) screen. December only,
 * never intercepts touch (a plain Canvas with no pointer input), a bounded
 * number of flakes, and it honours the system animator scale: with
 * animations off there is no snow at all. Frames come from the composition's
 * frame clock, so it pauses by itself when the screen is not visible.
 */
@Composable
internal fun DecemberSnowfall(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val snowing = remember { DecemberSnow.snowsNow() && animationsOn(ctx) }
    if (!snowing) return

    val flakes = remember {
        val rnd = Random(20261223)
        List(70) {
            Flake(
                x = rnd.nextFloat(),
                phase = rnd.nextFloat(),
                radius = 1.6f + rnd.nextFloat() * 3.2f,
                fallSeconds = 7f + rnd.nextFloat() * 8f,
                sway = 0.008f + rnd.nextFloat() * 0.02f,
                swaySeconds = 2.5f + rnd.nextFloat() * 3.5f,
                alpha = 0.35f + rnd.nextFloat() * 0.55f,
            )
        }
    }
    var nowMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var start = -1L
        while (true) {
            withFrameMillis { frame ->
                if (start < 0) start = frame
                nowMs = frame - start
            }
        }
    }
    Canvas(modifier) {
        val t = nowMs / 1000f
        for (f in flakes) {
            val y01 = (f.phase + t / f.fallSeconds) % 1f
            val x01 = f.x + f.sway * sin((t / f.swaySeconds + f.phase) * 6.2832f)
            drawCircle(
                color = Color.White.copy(alpha = f.alpha),
                radius = f.radius * density,
                center = Offset(x01 * size.width, y01 * size.height),
            )
        }
    }
}

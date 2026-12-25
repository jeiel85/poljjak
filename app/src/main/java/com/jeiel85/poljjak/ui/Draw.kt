package com.jeiel85.poljjak.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.jeiel85.poljjak.core.*
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

val WATER_TOP = Color(0xFF2E9BAA)
val WATER_DEEP = Color(0xFF14596B)
val PALE = Color(0xFFF1FBF8)
val INK = Color(0xFF17363E)
val PANEL = Color(0xFFF4FBF6)
val GREEN = Color(0xFF3F9B2F)
val FRESH = Color(0xFFA6E86A)
val AMBER = Color(0xFFFFD34D)
val WARM = Color(0xFFE8552D)
val GLOW = Color(0xFFFFE680)

class Art(val sit: ImageBitmap, val jump: ImageBitmap, val pad: ImageBitmap, val flower: ImageBitmap, val fly: ImageBitmap)

/**
 * What moves, for one picture of the pond: the pad the eye rests on (between pads while it follows the frog), how far the last hop has got (1 = landed),
 * how far the end has got once the frog is in the water or the pad has sunk (0..1), the time in seconds (for bobbing),
 * and the pad whose firefly was just caught with how far that has got (1 = gone).
 */
class Look(val eye: Float, val hopped: Float = 1f, val ended: Float = 0f, val time: Float = 0f, val caughtOn: Int = -1, val caught: Float = 1f)

/** How the pond lies in a space of some size: the lanes take a strip in its middle, pads go up it row by row. */
class Lay(size: Size) {
    val lane = minOf(size.width, size.height * .8f) / (LANES + .7f)
    val pad = lane * 1.5f
    val row = lane * .8f
    private val middle = size.width / 2
    private val rest = size.height * .66f
    fun x(lane: Float) = middle + (lane - (LANES - 1) / 2f) * this.lane
    fun y(pad: Float, eye: Float) = rest - (pad - eye) * row
}

/** A picture `wide` across, its bottom middle (or, with `py`, another height of it) at `at`. */
private fun DrawScope.put(image: ImageBitmap, at: Offset, wide: Float, alpha: Float = 1f, py: Float = 1f) {
    if (wide < 1f || alpha <= 0f) return
    val by = wide / image.width
    withTransform({ translate(at.x - wide / 2, at.y - image.height * by * py); scale(by, by, Offset.Zero) }) { drawImage(image, alpha = alpha.coerceAtMost(1f)) }
}
/** Rings spreading on the water around a point. */
private fun DrawScope.rings(at: Offset, lane: Float, part: Float) {
    for (k in 0..1) { val p = (part - k * .22f).coerceIn(0f, 1f); if (p > 0f) drawOval(Color.White.copy(alpha = (1f - p) * .7f), at - Offset(lane * (.25f + p * .8f), lane * (.09f + p * .28f)), Size(lane * (.5f + p * 1.6f), lane * (.18f + p * .56f)), style = Stroke(lane * .05f)) }
}

/** The water, the pads in sight, the fireflies on them and the frog. The far end of the pond is lost in haze down to `haze` pixels from the top, where the score is written. */
fun DrawScope.pond(art: Art, p: Pond, look: Look, haze: Float) {
    val lay = Lay(size); val lane = lay.lane
    drawRect(Brush.verticalGradient(listOf(WATER_TOP, WATER_DEEP)))
    // Faint light on the water, moving down with the pads.
    val first = floor(look.eye).toInt() - 6
    for (k in first..first + 24) {
        val h = ((k * 7919L + 104729L) % 97 + 97) % 97 / 97f; val w = lane * (1.4f + h * 2.2f)
        drawOval(Color.White.copy(alpha = .05f + h * .04f), Offset(size.width * ((h * 3.7f) % 1f) - w / 2, lay.y(k + h, look.eye)), Size(w, lane * .14f))
    }
    fun spot(pad: Int) = Offset(lay.x(p.lane(pad).toFloat()), lay.y(pad.toFloat(), look.eye))
    val sunk = p.cause == SUNK; val wet = p.cause == WATER
    // How far the pad under the frog has gone down already: it starts to give when a quarter of its strength is left.
    val low = if (p.began && !p.over) (1f - p.left / (FULL * .25f)).coerceIn(0f, 1f) else 0f
    // Pads further up lie behind the nearer ones.
    for (n in (first + 24).coerceAtLeast(0) downTo first.coerceAtLeast(0)) {
        val at = spot(n); if (at.y < -lane || at.y > size.height + lane) continue
        val here = n == p.at; val down = if (here) lane * (.1f * low + if (sunk) .5f * look.ended else 0f) else 0f
        put(if (p.flower(n)) art.flower else art.pad, at + Offset(0f, down), lay.pad, alpha = if (here && sunk) 1f - look.ended else if (n < p.at) .7f else 1f, py = if (p.flower(n)) .62f else .5f)
        if (p.shows(n)) {
            val over = at + Offset(0f, -lane * (.5f + .05f * sin(look.time * 3f + n)))
            drawCircle(Brush.radialGradient(listOf(GLOW.copy(alpha = .55f), Color.Transparent), over, lane * .55f), lane * .55f, over); put(art.fly, over, lane * .6f, py = .5f)
        }
    }
    // A firefly just caught goes up and fades.
    if (look.caughtOn >= 0 && look.caught < 1f) { val over = spot(look.caughtOn) + Offset(0f, -lane * (.5f + 1.6f * look.caught)); put(art.fly, over, lane * .6f * (1f - look.caught * .4f), alpha = 1f - look.caught, py = .5f) }

    // The frog: sitting on its pad, in the air between two pads, or on its way into the water.
    val wide = lane * 1.2f; val feet = Offset(0f, lane * .1f); val e = look.hopped.coerceIn(0f, 1f); val arc = Offset(0f, -sin(PI.toFloat() * e) * lay.row * 1.15f)
    if (wet) {
        // (Beside the outermost lane the water is off the screen on a narrow one: the frog comes down where it can still be seen.)
        val water = Offset(lay.x(p.wet.toFloat()).coerceIn(lane * .6f, size.width - lane * .6f), lay.y(p.at + 1f, look.eye)); val at = lerp(spot(p.at), water, e) + arc
        if (e >= 1f) rings(water, lane, look.ended)
        put(art.jump, at + feet + Offset(0f, lane * .5f * look.ended), wide * 1.02f * (1f - .25f * look.ended), alpha = 1f - look.ended * 1.3f)
    } else if (sunk) {
        rings(spot(p.at), lane, look.ended); put(art.sit, spot(p.at) + feet + Offset(0f, lane * .6f * look.ended), wide, alpha = 1f - look.ended * 1.2f)
    } else if (e < 1f && p.at > 0) put(art.jump, lerp(spot(p.at - 1), spot(p.at), e) + arc + feet, wide * 1.02f)
    else put(art.sit, spot(p.at) + feet + Offset(0f, lane * .1f * low), wide)
    if (haze > 0f) drawRect(Brush.verticalGradient(0f to WATER_TOP, .55f to WATER_TOP.copy(alpha = .92f), 1f to WATER_TOP.copy(alpha = 0f), startY = 0f, endY = haze), size = Size(size.width, haze))
}

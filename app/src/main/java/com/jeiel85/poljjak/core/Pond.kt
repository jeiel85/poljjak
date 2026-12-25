package com.jeiel85.poljjak.core

import kotlin.random.Random

/*
 * A row of lily pads leads up the pond, each one step further and one lane to the left or to the right of the one before.
 * The frog hops to the next pad when told the side it lies on; told the other side, it lands in the water. The pad it sits on does not
 * hold for ever: the strength it has left runs down with time, and every hop gives some back, less and less the further the frog has come.
 * A pad with a flower gives it all back. A firefly waits on some pads, and is caught by a frog that did not dawdle on the pad before.
 *
 * Pads are counted from 0, where the frog starts. Time is counted in ticks, TICKS to a second.
 */
const val TICKS = 60
const val LANES = 6
const val LEFT = -1
const val RIGHT = 1
/**
 * The most strength a pad has (in ticks), what a hop gives back at first and at the least, and how many pads take a tick off it.
 * (With a flower's full strength every FLOWER pads, a frog keeps up for ever only if FLOWER hops take it no longer than FULL + (FLOWER - 1) * LEAST ticks:
 * a hop every 24 ticks. At first, a hop a second is plenty.)
 */
const val FULL = 300
const val GAIN = 60
const val LEAST = 10
const val HARDER = 5
/** A flower on every FLOWERth pad. */
const val FLOWER = 20
/** A firefly on about one pad in FLY_ONE_IN (never on the first three or on a flower); it stays while the frog has sat no longer than FLY_STAYS ticks on the pad before. */
const val FLY_ONE_IN = 6
const val FLY_STAYS = 45
/** What a pad is worth, and a firefly. */
const val HOP = 1
const val FLY = 3
/** How a round ended. */
const val WATER = 1
const val SUNK = 2

/** What a hop gives back to the strength of the pad it lands on. */
fun gain(pad: Int) = (GAIN - pad / HARDER).coerceAtLeast(LEAST)

enum class Did { NOTHING, HOPPED, CAUGHT, FLOWER, SPLASH }

class Pond(val seed: Int = Random.nextInt(1, 1_000_000)) {
    private val lanes = arrayListOf(LANES / 2 - 1 + (mix(0) and 1))
    /** The pad the frog sits on. */
    var at = 0; private set
    /** The strength the pad has left, and how long the frog has sat on it, in ticks. */
    var left = FULL; private set
    var sat = 0; private set
    var flies = 0; private set
    /** Whether the frog has hopped at all (time does not run before), and how the round ended (0 while it has not). */
    var began = false; private set
    var cause = 0; private set
    /** The lane of the water the frog landed in, which may lie beside the pond's lanes. */
    var wet = 0; private set
    val over get() = cause != 0
    val score get() = at * HOP + flies * FLY

    /** A number from the seed and one more number alone, well stirred. */
    private fun mix(n: Int): Int {
        var z = seed * -0x61c8864680b583ebL + n * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L; z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L; z = z xor (z ushr 31)
        return (z ushr 1).toInt() and Int.MAX_VALUE
    }
    /** The lane a pad lies in: one beside the pad before, turned back at the pond's edges. */
    fun lane(pad: Int): Int {
        while (lanes.size <= pad) { val by = if (mix(lanes.size) and 1 == 0) LEFT else RIGHT; val next = lanes.last() + by; lanes.add(if (next in 0 until LANES) next else lanes.last() - by) }
        return lanes[pad]
    }
    /** The side on which the pad after this one lies. */
    fun side(pad: Int) = lane(pad + 1) - lane(pad)
    fun flower(pad: Int) = pad > 0 && pad % FLOWER == 0
    /** Whether a firefly was put on a pad at all. */
    fun fly(pad: Int) = pad > 3 && !flower(pad) && mix(pad + 7_000_003) % FLY_ONE_IN == 0
    /** Whether a firefly is to be seen on a pad ahead of the frog: the one on the very next pad leaves when the frog dawdles. */
    fun shows(pad: Int) = pad > at && fly(pad) && (pad > at + 1 || sat <= FLY_STAYS)

    /** The frog is told a side. On the side of the next pad it hops there; on the other it lands in the water. */
    fun hop(to: Int): Did {
        if (over || (to != LEFT && to != RIGHT)) return Did.NOTHING
        began = true
        if (to != side(at)) { cause = WATER; wet = lane(at) + to; return Did.SPLASH }
        val quick = sat <= FLY_STAYS; at++; sat = 0; left = (left + gain(at)).coerceAtMost(FULL)
        if (flower(at)) { left = FULL; return Did.FLOWER }
        if (fly(at) && quick) { flies++; return Did.CAUGHT }
        return Did.HOPPED
    }
    /** One tick. Gives whether the pad sank under the frog in it. */
    fun tick(): Boolean {
        if (!began || over) return false
        sat++; left--
        if (left <= 0) { cause = SUNK; return true }
        return false
    }
}

/** The best score, how many rounds came to an end, and the furthest pad reached. */
class Best(saved: String = "") {
    var most = 0; private set
    var rounds = 0; private set
    var far = 0; private set

    init {
        // `1;most;rounds;far`
        val p = saved.split(";"); val n = p.drop(1).map { it.toIntOrNull() }
        if (p.size == 4 && p[0] == "1" && n.all { it != null && it in 0..99_999_999 } && (n[1]!! > 0 || (n[0] == 0 && n[2] == 0)) && n[2]!! <= n[0]!!) { most = n[0]!!; rounds = n[1]!!; far = n[2]!! }
    }
    /** A round that came to its end is counted. Gives whether it was the best so far. */
    fun note(score: Int, pad: Int): Boolean {
        rounds = (rounds + 1).coerceAtMost(99_999_999); if (pad > far) far = pad
        return (score > most).also { if (it) most = score }
    }
    val log get() = "1;$most;$rounds;$far"
}

package com.jeiel85.poljjak

import com.jeiel85.poljjak.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    /** Hops to the next pad, every `every` ticks, until `pads` pads are behind the frog or the round is over. */
    private fun Pond.play(pads: Int, every: Int = 0) { while (!over && at < pads) { repeat(every) { if (tick()) return }; hop(side(at)) } }

    @Test fun `a hop gives back less and less, never less than the least`() {
        assertEquals(GAIN, gain(0)); assertEquals(GAIN, gain(HARDER - 1)); assertEquals(GAIN - 1, gain(HARDER)); assertEquals(LEAST, gain(100_000)); assertEquals(LEAST, gain((GAIN - LEAST) * HARDER))
        for (n in 1..2000) assertTrue(gain(n) <= gain(n - 1) && gain(n) >= LEAST); assertTrue(LEAST > 0 && FULL > GAIN * 3)
    }

    @Test fun `each pad lies one lane beside the one before, inside the pond`() {
        val starts = HashSet<Int>(); var longest = 0
        for (seed in 1..40) {
            val p = Pond(seed); starts.add(p.lane(0)); assertTrue(p.lane(0) in LANES / 2 - 1..LANES / 2); var run = 1; var lefts = 0
            for (n in 0 until 3000) {
                assertTrue("seed $seed pad $n lane ${p.lane(n)}", p.lane(n) in 0 until LANES); assertTrue(p.side(n) == LEFT || p.side(n) == RIGHT); assertEquals(p.lane(n) + p.side(n), p.lane(n + 1))
                if (p.side(n) == LEFT) lefts++; if (n > 0 && p.side(n) == p.side(n - 1)) run++ else run = 1; longest = maxOf(longest, run)
            }
            assertTrue("seed $seed: $lefts of 3000 to the left", lefts in 1300..1700)
            // The same seed is the same pond, whichever pad is asked for first; another seed is another.
            val q = Pond(seed); assertEquals(p.lane(2999), q.lane(2999)); assertEquals((0..60).map { p.side(it) }, (0..60).map { q.side(it) }); assertNotEquals((0..60).map { p.side(it) }, (0..60).map { Pond(seed + 1).side(it) })
        }
        assertEquals(setOf(LANES / 2 - 1, LANES / 2), starts); assertEquals("a row to one side ends at the pond's edge", LANES - 1, longest)
    }

    @Test fun `nothing runs before the first hop`() {
        val p = Pond(3); repeat(5000) { assertFalse(p.tick()) }
        assertEquals(0, p.at); assertEquals(FULL, p.left); assertEquals(0, p.sat); assertFalse(p.began); assertFalse(p.over); assertEquals(0, p.score)
        assertEquals(Did.NOTHING, p.hop(0)); assertEquals(Did.NOTHING, p.hop(2)); assertFalse(p.began)
    }

    @Test fun `the side of the next pad is a hop, the other side is the water`() {
        val p = Pond(5); val first = p.side(0)
        assertEquals(Did.HOPPED, p.hop(first)); assertTrue(p.began); assertEquals(1, p.at); assertEquals(1, p.score); assertEquals(FULL, p.left); assertEquals(0, p.sat)
        repeat(10) { p.tick() }; assertEquals(FULL - 10, p.left); assertEquals(10, p.sat)
        assertEquals(Did.HOPPED, p.hop(p.side(1))); assertEquals(FULL, p.left); repeat(100) { p.tick() }
        // A hop gives back what the pad it lands on is worth, and no more than a pad can hold.
        assertEquals(Did.HOPPED, p.hop(p.side(2))); assertEquals(FULL - 100 + gain(3), p.left); assertEquals(3, p.at)
        val wrong = -p.side(3); val lane = p.lane(3)
        assertEquals(Did.SPLASH, p.hop(wrong)); assertTrue(p.over); assertEquals(WATER, p.cause); assertEquals(lane + wrong, p.wet); assertEquals("it did not get to the next pad", 3, p.at); assertEquals(3, p.score)
        // After the end nothing happens any more.
        assertEquals(Did.NOTHING, p.hop(p.side(3))); assertFalse(p.tick()); assertEquals(3, p.at)
        // The very first hop can go wrong too, and beside the pond's edge there is water as well.
        val q = Pond(5); assertEquals(Did.SPLASH, q.hop(-q.side(0))); assertTrue(q.over); assertEquals(0, q.score)
        val edge = (1..200).firstNotNullOf { s -> Pond(s).let { e -> (0..60).firstOrNull { e.lane(it) == 0 }?.let { e to it } } }
        edge.first.play(edge.second); assertEquals(0, edge.first.lane(edge.first.at)); assertEquals(RIGHT, edge.first.side(edge.first.at)); assertEquals(Did.SPLASH, edge.first.hop(LEFT)); assertEquals(-1, edge.first.wet)
    }

    @Test fun `a pad sinks when its strength is gone`() {
        val p = Pond(7); p.hop(p.side(0)); var ticks = 0
        while (!p.over && ticks < 10_000) { val sank = p.tick(); ticks++; assertEquals(p.over, sank) }
        assertEquals("a pad holds for five seconds", FULL, ticks); assertEquals(SUNK, p.cause); assertEquals(0, p.left); assertEquals(1, p.at); assertEquals(Did.NOTHING, p.hop(p.side(1)))
        // The strength is never more than a pad can hold, however quickly the frog hops.
        val q = Pond(7); repeat(15) { q.hop(q.side(q.at)); assertEquals(FULL, q.left) }
    }

    @Test fun `a flower gives all the strength back`() {
        val p = Pond(9); p.play(FLOWER - 1, every = 62)
        assertEquals(FLOWER - 1, p.at); assertTrue("by now it is low: ${p.left}", p.left < FULL - 20)
        assertEquals(Did.FLOWER, p.hop(p.side(p.at))); assertEquals(FULL, p.left); assertEquals(FLOWER, p.at)
        for (n in 0..500) assertEquals(n > 0 && n % FLOWER == 0, p.flower(n))
    }

    @Test fun `a firefly is caught by a frog that did not dawdle`() {
        var all = 0
        for (seed in 1..20) { val p = Pond(seed); for (n in 0 until 3000) if (p.fly(n)) { all++; assertTrue(n > 3 && !p.flower(n)) } }
        assertTrue("about one pad in six: $all of 60000", all in 8500..11500)
        val p = Pond(11); val f = (4..200).first { p.fly(it) && !p.fly(it - 1) }
        p.play(f - 1); assertEquals(f - 1, p.at); assertTrue(p.shows(f)); val before = p.flies
        // Sitting as long as a firefly stays is still in time.
        repeat(FLY_STAYS) { p.tick() }; assertTrue(p.shows(f)); assertEquals(Did.CAUGHT, p.hop(p.side(p.at))); assertEquals(before + 1, p.flies); assertFalse("it is not there any more", p.shows(f))
        assertEquals(f * HOP + p.flies * FLY, p.score)
        // One tick longer and it has flown.
        val q = Pond(11); q.play(f - 1); repeat(FLY_STAYS + 1) { q.tick() }; assertFalse(q.shows(f)); val had = q.flies
        assertEquals(Did.HOPPED, q.hop(q.side(q.at))); assertEquals(had, q.flies); assertEquals(f, q.at)
        // Fireflies further ahead wait, whatever the frog does now.
        val r = Pond(11); r.play(1); val far = (r.at + 2..400).first { r.fly(it) }; repeat(200) { r.tick() }; assertTrue(r.shows(far)); assertFalse(r.shows(r.at)); assertFalse(r.shows(0))
        // A frog that never waits catches every one of them.
        val s = Pond(13); s.play(600); assertEquals((1..600).count { s.fly(it) }, s.flies); assertTrue(s.flies > 60)
    }

    @Test fun `a quick frog goes on and a slow one sinks, the slower the sooner`() {
        val far = ArrayList<Int>()
        for (every in listOf(15, 24, 25, 30, 40, 50, 60, 75, 90)) {
            val p = Pond(17); p.play(4000, every); far.add(p.at)
            // From one flower to the next the frog has the flower's full strength and what its hops give back.
            if (every * FLOWER <= FULL + (FLOWER - 1) * LEAST) { assertFalse("a hop every $every ticks keeps up for ever", p.over); assertEquals(4000, p.at) } else { assertTrue("a hop every $every ticks: ${p.at}", p.over); assertEquals(SUNK, p.cause) }
        }
        for (i in 1 until far.size) assertTrue("further with quicker hops: $far", far[i] <= far[i - 1])
        // A hop every half second gets past pad 200, a hop a second past pad 60, and a hop every second and a half sinks before the first flower.
        assertTrue("$far", far[3] in 200..300 && far[6] in 60..100 && far[8] in 5 until FLOWER)
    }

    @Test fun `the best so far`() {
        val b = Best(); assertEquals("1;0;0;0", b.log); assertTrue(b.note(12, 9)); assertFalse(b.note(12, 12)); assertFalse(b.note(0, 0)); assertTrue(b.note(40, 31))
        assertEquals("1;40;4;31", b.log); assertEquals(b.log, Best(b.log).log)
        for (bad in listOf("", "x", "2;40;4;31", "1;40;4", "1;40;4;31;1", "1;-1;4;31", "1;40;0;31", "1;40;4;41", "1;x;4;31")) assertEquals(bad, "1;0;0;0", Best(bad).log)
        assertEquals("1;0;3;0", Best("1;0;3;0").log)
    }
}

package com.jeiel85.poljjak.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.jeiel85.poljjak.core.*

/** The screens as pictures, for looking at them without a device: `android preview render` draws each of these. Nothing sounds and time stands still in all of them. */
@Composable
private fun Screen(at: () -> Pond, best: String = "", open: String = "", hop: Float = 1f) {
    val sound = remember { object : Sounds { override fun hop() {}; override fun caught() {}; override fun flower() {}; override fun splash() {}; override fun sink() {} } }
    MaterialTheme(lightColorScheme(primary = GREEN, onPrimary = PANEL, surface = PANEL, onSurface = INK)) {
        Lake(remember { Best(best) }, sound, true, {}, {}, open = open, at = remember { at() }, hop = hop, frozen = true)
    }
}

/** A round hopped to a pad, a hop every `every` ticks, and then left sitting there for `sat` ticks; `then` is a last press, if any (it may be the wrong side). */
private fun round(seed: Int, pads: Int, every: Int = 12, sat: Int = 0, then: ((Pond) -> Int)? = null): Pond {
    val p = Pond(seed)
    while (!p.over && p.at < pads) { repeat(every) { p.tick() }; p.hop(p.side(p.at)) }
    repeat(sat) { p.tick() }; if (then != null) p.hop(then(p))
    return p
}

@Preview(widthDp = 411, heightDp = 914) @Composable fun First() = Screen({ Pond(7) })
@Preview(widthDp = 411, heightDp = 914) @Composable fun Early() = Screen({ round(3, 9, every = 40) }, best = "1;64;3;52", hop = .5f)
@Preview(widthDp = 411, heightDp = 914) @Composable fun Flower() = Screen({ round(5, 17, every = 58, sat = 30) }, best = "1;64;3;52")
@Preview(widthDp = 411, heightDp = 914) @Composable fun Low() = Screen({ round(11, 52, every = 20, sat = 250) }, best = "1;64;3;52")
@Preview(widthDp = 411, heightDp = 914) @Composable fun Wet() = Screen({ round(4, 31, then = { -it.side(it.at) }) }, best = "1;64;3;52")
@Preview(widthDp = 411, heightDp = 914) @Composable fun Record() = Screen({ round(4, 83, sat = 400) }, best = "1;97;4;83", open = "record")
@Preview(widthDp = 411, heightDp = 914) @Composable fun Rules() = Screen({ round(3, 9) }, open = "rules")
@Preview(widthDp = 914, heightDp = 411) @Composable fun Wide() = Screen({ round(5, 17, every = 58, sat = 30) }, best = "1;64;3;52", hop = .6f)
@Preview(widthDp = 320, heightDp = 480) @Composable fun Small() = Screen({ round(3, 26, every = 30) }, hop = .4f)

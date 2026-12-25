package com.jeiel85.poljjak.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jeiel85.poljjak.R
import com.jeiel85.poljjak.core.*
import kotlin.math.exp

class MainActivity : ComponentActivity() {
    private lateinit var sound: Sound
    private lateinit var best: Best
    private val kept by lazy { getSharedPreferences("play", Context.MODE_PRIVATE) }
    /** Whether the pond is in front: time stands still while it is not. */
    private var awake by mutableStateOf(false)
    private var resumed = false
    private var focused = false
    /**
     * In a build that can be debugged, what happens on the pond is also written to the log (tag "poljjak"), for tools/play.py: while a round runs
     * the screen changes all the time and a screen-reader dump cannot be taken, so the script reads this instead.
     */
    private val tell: ((String) -> Unit)? by lazy { if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) { words: String -> Log.d("poljjak", words); Unit } else null }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sound = Sound(this)
        best = Best(kept.getString("best", "").orEmpty())
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent {
            var on by remember { mutableStateOf(kept.getBoolean("sound", true)) }
            sound.on = on
            MaterialTheme(lightColorScheme(primary = GREEN, onPrimary = PANEL, surface = PANEL, onSurface = INK)) {
                Lake(best, sound, on, setSound = { on = !on; kept.edit { putBoolean("sound", on) } }, save = { kept.edit { putString("best", best.log) } }, awake = awake, tell = tell)
            }
        }
    }
    override fun onResume() { super.onResume(); resumed = true; awake = focused }
    override fun onPause() { resumed = false; awake = false; super.onPause() }
    // (The notification shade and the like cover the pond without a pause: they only take the window's focus.)
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); focused = hasFocus; awake = resumed && focused }
    override fun onDestroy() { sound.release(); super.onDestroy() }
}

private const val RULES = "개구리가 연잎을 밟고 연못을 올라가요. 다음 연잎이 왼쪽 위에 있으면 화면 왼쪽을, 오른쪽 위에 있으면 오른쪽을 눌러요.\n\n" +
    "연잎이 없는 쪽을 누르면 물에 빠져요.\n\n" +
    "밟고 있는 연잎은 오래 버티지 못해요. 위의 막대가 다 줄기 전에 다음 연잎으로 뛰어요. 뛸 때마다 막대가 조금 차고, 멀리 갈수록 덜 차요.\n\n" +
    "스무 장마다 있는 꽃 핀 연잎을 밟으면 막대가 가득 차요.\n\n" +
    "연잎 한 장은 1점이에요. 반딧불이가 앉은 연잎으로 머뭇거리지 않고 뛰면 반딧불이를 잡아요(3점).\n\n" +
    "화면에서 나갔다 오거나 이 창을 닫은 뒤에는 멈춰 있다가, 누르면 이어서 가요."
private val SIDE = mapOf(LEFT to "왼쪽", RIGHT to "오른쪽")
/** How long a hop is in the air and how long the end takes before its panel comes, in seconds. */
private const val AIR = .14f
private const val END = .9f

/**
 * The whole pond: the score and the strength of the pad on top, the pads going up, a side of the screen to press for each way.
 * `awake` is whether the pond is in front. `open`, `at`, `hop` and `frozen` are for drawing it as a picture: a panel that is open ("rules", or "record"
 * for an end that was the best so far), a round already under way, how far its last hop has got, and time standing still.
 * `tell`, if given, is told what happens as it happens (see MainActivity.tell): "next -1" (the side of the next pad, before the first hop and after each),
 * "hop 1 CAUGHT 12 300 2" (the side pressed, what came of it, the pad, the strength left, fireflies), "bar 241" (the strength, once a second of play),
 * "over 1 14 12 2" (1 water or 2 sunk, score, pad, fireflies), "again", "held" and "goes" (time waits to be sent on, and is),
 * and where things are on the screen: "key -1 x0 y0 x1 y1".
 */
@Composable
fun Lake(best: Best, sound: Sounds, soundOn: Boolean, setSound: () -> Unit, save: () -> Unit, awake: Boolean = true, open: String = "", at: Pond? = null, hop: Float = 1f, frozen: Boolean = false, tell: ((String) -> Unit)? = null) {
    var pond by remember { mutableStateOf(at ?: Pond()) }
    var beat by remember { mutableIntStateOf(0) }
    // What moves, read only where things are drawn: the time in seconds, where the eye rests, and the moments of the last hop, of the end, and of the last firefly caught.
    var clock by remember { mutableFloatStateOf(10f) }
    var eye by remember { mutableFloatStateOf(pond.at.toFloat()) }
    var hopAt by remember { mutableFloatStateOf(10f - hop * AIR) }
    var overAt by remember { mutableFloatStateOf(if (pond.over) -100f else 0f) }
    var caughtAt by remember { mutableFloatStateOf(-100f) }
    var caughtOn by remember { mutableIntStateOf(-1) }
    /** The part of a tick that has passed and is not yet counted, and the ticks of play counted (for the log). */
    val owed = remember { FloatArray(2) }
    var sheet by rememberSaveable { mutableStateOf(if (open == "record") "" else open) }
    /** Whether the round that just ended was the best so far, and whether its end has been shown long enough for the panel to come. */
    var record by remember { mutableStateOf(open == "record") }
    var shown by remember { mutableStateOf(pond.over) }
    /** Whether time is waiting to be sent on: after the pond was out of sight and after the rules were open. It goes on with the next press. */
    var held by remember { mutableStateOf(false) }
    val art = Art(
        ImageBitmap.imageResource(R.drawable.frog_sit), ImageBitmap.imageResource(R.drawable.frog_jump), ImageBitmap.imageResource(R.drawable.pad),
        ImageBitmap.imageResource(R.drawable.pad_flower), ImageBitmap.imageResource(R.drawable.firefly),
    )

    // (The pond is not something Compose watches: whatever changes what is shown as words counts `beat` up, and it is read here, after it.)
    val p = beat.let { pond }
    // (What a description for a screen reader says is taken here as a value: one that reads it through the pond, which stays the same object, is never made again.)
    val over = p.over; val began = p.began; val score = p.score; val flies = p.flies
    val still = sheet != "" || !awake || frozen || (over && shown)

    fun hold() { if (pond.began && !pond.over && !held) { held = true; tell?.invoke("held") } }
    // (Held the moment the pond leaves the front, not a frame later: the screen may not be drawn again before it is gone.)
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { hold() }
    fun end() { overAt = clock; record = best.note(pond.score, pond.at); save(); tell?.invoke("over ${pond.cause} ${pond.score} ${pond.at} ${pond.flies}") }

    LaunchedEffect(still, pond) {
        if (still) { hold(); return@LaunchedEffect }
        if (!pond.began) tell?.invoke("next ${pond.side(0)}")
        var last = 0L
        while (true) {
            val now = withFrameNanos { it }; val passed = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(.1f); last = now
            clock += passed; eye += (pond.at - eye) * (1f - exp(-passed * 12f))
            if (pond.began && !pond.over && !held) {
                owed[0] += passed * TICKS
                while (owed[0] >= 1f && !pond.over) {
                    owed[0] -= 1f; owed[1] += 1f
                    if (pond.tick()) { sound.sink(); end(); beat++ } else if (owed[1].toInt() % TICKS == 0) tell?.invoke("bar ${pond.left}")
                }
            }
            if (pond.over && !shown && clock - overAt >= END) { shown = true; beat++ }
        }
    }

    val press by rememberUpdatedState { to: Int ->
        // (Nothing is pressed while a panel is open or after the end, however the touch got here.)
        if (sheet == "" && !pond.over) {
            if (held) { held = false; tell?.invoke("goes") }
            val did = pond.hop(to); hopAt = clock
            when (did) {
                Did.HOPPED -> sound.hop()
                Did.CAUGHT -> { sound.caught(); caughtOn = pond.at; caughtAt = clock }
                Did.FLOWER -> sound.flower()
                Did.SPLASH -> { sound.splash(); end() }
                Did.NOTHING -> {}
            }
            tell?.invoke("hop $to $did ${pond.at} ${pond.left} ${pond.flies}"); if (!pond.over) tell?.invoke("next ${pond.side(pond.at)}")
            beat++
        }
    }
    fun again() { pond = Pond(); eye = 0f; hopAt = clock - 1f; overAt = 0f; caughtOn = -1; owed[0] = 0f; owed[1] = 0f; record = false; shown = false; held = false; tell?.invoke("again"); beat++ }
    /** (For `tell` only: where a thing is in the window, which is the whole screen.) */
    fun Modifier.told(what: String) = if (tell == null) this else onGloballyPositioned { c -> c.boundsInWindow().let { tell("$what ${it.left.toInt()} ${it.top.toInt()} ${it.right.toInt()} ${it.bottom.toInt()}") } }

    BackHandler(sheet == "rules") { sheet = "" }

    Box(Modifier.fillMaxSize()) {
        // The pond takes the whole screen; a press on its left half is a hop to the left, on its right half one to the right. It counts as soon as the finger is down.
        val ahead = (0 until 5).joinToString(", ") { SIDE.getValue(p.side(p.at + it)) }
        // (The haze reaches from the top of the screen to a little below the score and the strength.)
        val haze = with(LocalDensity.current) { WindowInsets.safeDrawing.getTop(this) + 132.dp.toPx() }
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = if (over) "연못" else "연못. 다음 연잎: $ahead" }
                // (Every finger that comes down is a press of its own, also while another is still down: two thumbs taking turns overlap.)
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { c -> if (c.changedToDown()) { c.consume(); press(if (c.position.x < size.width / 2f) LEFT else RIGHT) } } } },
        ) {
            pond(art, pond, Look(eye, ((clock - hopAt) / AIR).coerceIn(0f, 1f), if (pond.over) ((clock - overAt - (if (pond.cause == WATER) AIR else 0f)) / (END - AIR)).coerceIn(0f, 1f) else 0f, clock, caughtOn, ((clock - caughtAt) / .5f).coerceIn(0f, 1f)), haze)
        }
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val low = maxHeight < 560.dp
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Row(Modifier.fillMaxWidth().height(if (low) 48.dp else 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "점수 $score" }, verticalAlignment = Alignment.Bottom) {
                        Text("$score", Modifier.clearAndSetSemantics { }, fontSize = if (low) 28.sp else 34.sp, fontWeight = FontWeight.Bold, color = PALE, maxLines = 1)
                        Text("점", Modifier.padding(start = 3.dp, bottom = 5.dp).clearAndSetSemantics { }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = PALE.copy(alpha = .85f), maxLines = 1)
                    }
                    Row(Modifier.padding(start = 14.dp).semantics(mergeDescendants = true) { contentDescription = "반딧불이 ${flies}마리" }, verticalAlignment = Alignment.CenterVertically) {
                        Image(art.fly, null, Modifier.size(26.dp)); Text("$flies", Modifier.padding(start = 4.dp).clearAndSetSemantics { }, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = PALE, maxLines = 1)
                    }
                    if (best.rounds > 0) Text("최고 ${best.most}", Modifier.weight(1f).padding(start = 14.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = PALE.copy(alpha = .8f), maxLines = 1) else Spacer(Modifier.weight(1f))
                    Round(Icons.AutoMirrored.Outlined.HelpOutline, "놀이 방법") { sheet = "rules" }
                    Round(if (soundOn) Icons.AutoMirrored.Outlined.VolumeUp else Icons.AutoMirrored.Outlined.VolumeOff, if (soundOn) "소리 끄기" else "소리 켜기", setSound)
                }
                // The strength of the pad under the frog. (It is drawn from the pond itself with every picture; `clock` is read so that it is drawn again.)
                Canvas(Modifier.fillMaxWidth().height(12.dp).semantics { contentDescription = "연잎이 버티는 힘" }) {
                    val r = CornerRadius(size.height / 2); drawRoundRect(Color.White.copy(alpha = .28f), cornerRadius = r)
                    val part = (if (clock >= 0f && pond.began && !pond.over && !held) (pond.left - owed[0]) / FULL else pond.left / FULL.toFloat()).coerceIn(0f, 1f)
                    if (part > 0f) drawRoundRect(if (part > .5f) FRESH else if (part > .25f) AMBER else WARM, size = Size(size.width * part, size.height), cornerRadius = r)
                }
            }
            /** A side to press, shown where a thumb is. The pond under it takes the same press, so this only says so and gives a screen reader something to press. */
            @Composable fun Key(to: Int, modifier: Modifier) = Canvas(
                modifier.size(if (low) 64.dp else 76.dp).told("key $to").clip(RoundedCornerShape(22.dp)).background(PANEL.copy(alpha = .82f))
                    .pointerInput(to) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { c -> if (c.changedToDown()) press(to); c.consume() } } }
                    .semantics { contentDescription = "${SIDE.getValue(to)} 위로"; role = Role.Button; onClick { press(to); true } },
            ) {
                val r = minOf(size.width, size.height) * .2f; val c = Offset(size.width / 2, size.height / 2)
                // An arrow pointing up and to that side.
                rotate(to * 40f, c) { drawPath(Path().apply { moveTo(c.x, c.y + r * 1.1f); lineTo(c.x, c.y - r * 1.1f); moveTo(c.x - r * .8f, c.y - r * .3f); lineTo(c.x, c.y - r * 1.1f); lineTo(c.x + r * .8f, c.y - r * .3f) }, INK, style = Stroke(r * .4f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
            }
            if (!over) {
                Key(LEFT, Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = if (low) 12.dp else 22.dp))
                Key(RIGHT, Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = if (low) 12.dp else 22.dp))
                if (!began || (held && !frozen)) Text(
                    if (began) "누르면 이어서 가요" else "다음 연잎이 있는 쪽을 눌러요",
                    Modifier.align(Alignment.BottomCenter).padding(bottom = if (low) 84.dp else 112.dp).clip(RoundedCornerShape(14.dp)).background(PANEL.copy(alpha = .92f)).padding(horizontal = 14.dp, vertical = 7.dp),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = INK, maxLines = 1,
                )
            }
        }

        if (over && shown && sheet == "") Panel("${p.score}점", null) {
            Text(if (p.cause == WATER) "물에 빠졌어요" else "연잎이 가라앉았어요", Modifier.padding(bottom = 6.dp), fontSize = 15.sp, color = INK)
            Text("연잎 ${p.at}장", fontSize = 15.sp, color = INK)
            Text("반딧불이 ${p.flies}마리", Modifier.padding(top = 4.dp), fontSize = 15.sp, color = INK)
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("최고 ${best.most}점", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = INK)
                if (record) Text("새 기록", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(8.dp)).background(WARM).padding(horizontal = 8.dp, vertical = 2.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Button({ again() }, Modifier.padding(top = 16.dp).heightIn(min = 52.dp).widthIn(min = 180.dp)) { Text("다시 하기", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
        }
        if (sheet == "rules") Panel("놀이 방법", { sheet = "" }) {
            Text(RULES, fontSize = 15.sp, lineHeight = 22.sp, color = INK)
            TextButton({ sheet = "" }, Modifier.padding(top = 6.dp).heightIn(min = 48.dp)) { Text("닫기", fontSize = 15.sp, color = INK) }
        }
    }
}

@Composable
private fun Round(icon: ImageVector, says: String, onClick: () -> Unit) = IconButton(onClick, Modifier.size(48.dp)) { Icon(icon, says, tint = PALE) }

/** A panel over the pond. A touch beside it closes it, if it can be closed; one that cannot be closed leaves what shows beside it to be touched. */
@Composable
private fun Panel(title: String, close: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) = Box(
    Modifier.fillMaxSize().background(Color(0x99000000)).then(if (close != null) Modifier.pointerInput(close) { detectTapGestures { close() } } else Modifier).safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center,
) {
    Column(
        Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(24.dp)).background(PANEL).pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = title }.verticalScroll(rememberScrollState()).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, Modifier.padding(bottom = 12.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = INK, textAlign = TextAlign.Center)
        content()
    }
}

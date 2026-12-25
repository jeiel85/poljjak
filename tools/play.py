"""Hops up the pond by touch on a 1080x2400 phone emulator and keeps screenshots.

python tools/play.py <debug apk> <re-signed release apk> <output folder>
While a round runs the strength bar changes all the time, and a screen-reader dump (uiautomator) waits for a quiet second that never comes.
So a running round is read from what the debug build writes to the log (tag "poljjak": "next -1" (the side of the next pad), "hop 1 CAUGHT 12 300 2"
(the side pressed, what came of it, the pad, the strength left, fireflies), "bar 241", "over 1 14 12 2" (1 water or 2 sunk, score, pad, fireflies),
"again", "held", "goes", and where the two keys are: "key -1 x0 y0 x1 y1"), and the screen itself only where it stands still:
before the first hop, while time waits to be sent on, behind the rules, after the end. The save is read too, in the debug build.
A touch takes the emulator about half a second; a hop gives a second back at first, so the script keeps up for the few dozen pads it hops.
"""
import queue, re, subprocess, sys, threading, time
from pathlib import Path

DEBUG, RELEASE, OUT = sys.argv[1], sys.argv[2], Path(sys.argv[3])
PKG = "com.jeiel85.poljjak.debug"
OUT.mkdir(parents=True, exist_ok=True)
LEFT, RIGHT, FULL, FLOWER = -1, 1, 300, 20
HAPPENED = ("next", "hop", "bar", "over", "again", "held", "goes")
HINT, ON = "다음 연잎이 있는 쪽을 눌러요", "누르면 이어서 가요"
SIDE = {"왼쪽": LEFT, "오른쪽": RIGHT}

def adb(*a, raw=False, wait=240):
    # A command the emulator never answers is named at once, instead of holding the whole run until its time is up.
    try: r = subprocess.run(["adb", *a], capture_output=True, check=True, timeout=wait).stdout
    except subprocess.TimeoutExpired: print(f"FAILED adb {' '.join(a)[:90]} gave no answer in {wait} s", flush=True); raise
    return r if raw else r.decode("utf-8", "replace")
def sh(c): return adb("shell", c)
def shot(name): (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", raw=True)); print("shot", name, flush=True)
def save(): return sh(f"run-as {PKG} cat shared_prefs/play.xml 2>/dev/null || true") if PKG.endswith(".debug") else ""

class Log:
    """What the debug build says as it happens, each word with the moment it arrived here."""
    def __init__(self):
        subprocess.run(["adb", "logcat", "-c"], check=False, timeout=60)
        self.p = subprocess.Popen(["adb", "logcat", "-v", "raw", "-s", "poljjak:D"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        self.q = queue.Queue(); self.all = []; self.keys = {}
        threading.Thread(target=self.read, daemon=True).start()
    def read(self):
        for line in self.p.stdout: self.q.put((time.time(), line.decode("utf-8", "replace").split()))
    def take(self, wait=0.0):
        """Takes in what was said since the last call; waits up to `wait` seconds for the first of it."""
        got = []
        try:
            got.append(self.q.get(timeout=wait) if wait > 0 else self.q.get_nowait())
            while True: got.append(self.q.get_nowait())
        except queue.Empty: pass
        for t, w in got:
            if not w: continue
            if w[0] == "key" and len(w) == 6: self.keys[int(w[1])] = tuple(int(v) for v in w[2:])
            elif w[0] in HAPPENED: self.all.append((t, w))
    def said(self, word, since=0.0, until=None): self.take(); return [w for t, w in self.all if w[0] == word and t >= since and (until is None or t < until)]
    def wait(self, word, seconds, since):
        """The first time `word` is said after the moment `since`, waited for up to some seconds from now; None if it is not said."""
        end = time.time() + seconds
        while True:
            x = self.said(word, since)
            if x or time.time() >= end: return x[0] if x else None
            self.take(.3)

def screen(tries=4):
    xml = sh("uiautomator dump /data/local/tmp/u.xml >/dev/null 2>&1; cat /data/local/tmp/u.xml 2>/dev/null; rm -f /data/local/tmp/u.xml")
    # Another app of the emulator that hangs puts its dialog over the pond: it is told to wait. A screen that could not be read is read again.
    m = re.search(r'text="Wait"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
    if m and tries: x0, y0, x1, y1 = map(int, m.groups()); sh(f"input tap {(x0 + x1) // 2} {(y0 + y1) // 2}"); time.sleep(1); return screen(tries - 1)
    if "<node" not in xml and tries: time.sleep(.3); return screen(tries - 1)
    return xml
def tap(p, rest=.15): sh(f"input tap {int(p[0])} {int(p[1])}"); time.sleep(rest)
def check(ok, what, seconds=8):
    """ok may be a function: it is then asked again for a few seconds."""
    if callable(ok):
        end = time.time() + seconds; good = ok()
        while not good and time.time() < end: time.sleep(.4); good = ok()
        ok = good
    print("ok" if ok else "FAILED", what, flush=True)
    if not ok:
        shot("failed"); xml = screen(); (OUT / "failed.xml").write_text(xml, "utf-8")
        print("on the screen:", says(xml)[:30], "| saved:", saved(), "| the log's last words:", [" ".join(w) for t, w in log.all[-25:]], flush=True)
        raise SystemExit(what)
def nodes(xml):
    out = []
    for n in re.findall(r"<node [^>]*>", xml):
        words = re.search(r'content-desc="([^"]+)"', n) or re.search(r'text="([^"]+)"', n); b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if words and b: out.append((words[1], tuple(int(v) for v in b.groups())))
    return out
def says(xml=None): return [w for w, b in nodes(xml or screen())]
def middle(b): return ((b[0] + b[2]) / 2, (b[1] + b[3]) / 2)
def find(words, xml=None, starts=False):
    b = next((b for w, b in nodes(xml or screen()) if (w.startswith(words) if starts else w == words)), None)
    return middle(b) if b else None
def named(words, xml=None, starts=False): return find(words, xml, starts) is not None
def lake(xml=None):
    """The pond as a still screen tells it: the score, fireflies caught, the sides of the next pads, and the end panel if it is up. None while it cannot be read."""
    xml = xml or screen(); g = {"xml": xml, "score": None, "flies": None, "sides": None, "panel": None}
    for w in says(xml):
        if x := re.fullmatch(r"점수 (\d+)", w): g["score"] = int(x[1])
        elif x := re.fullmatch(r"반딧불이 (\d+)마리", w): g["flies" if g["flies"] is None else "caught"] = int(x[1])
        elif x := re.fullmatch(r"연못\. 다음 연잎: (.+)", w): g["sides"] = [SIDE[s] for s in x[1].split(", ")]
        elif x := re.fullmatch(r"(\d+)점", w): g["panel"] = "over"; g["total"] = int(x[1])
    return g if g["score"] is not None else None
def saved():
    """What is written down (the debug build only): the best score, rounds played to the end, the furthest pad."""
    b = re.search(r'name="best">1;(\d+);(\d+);(\d+)<', save()); return tuple(int(v) for v in b.groups()) if b else None
def start(fresh=False):
    """Opens the pond, `fresh` with nothing written down at all (the debug build only). Gives the pond as it came up."""
    sh("input keyevent 3"); time.sleep(.6); sh(f"am force-stop {PKG}")
    if fresh: subprocess.run(["adb", "shell", f"run-as {PKG} sh -c 'rm -f shared_prefs/play.xml'"], check=True)
    sh(f"am start -W -n {PKG}/com.jeiel85.poljjak.ui.MainActivity"); began = time.time(); g = lake()
    while not g:
        if time.time() - began > 40: check(False, "the pond came up")
        time.sleep(1); g = lake()
    return g
def key(side): k = log.keys[side]; sh(f"input tap {(k[0] + k[2]) // 2} {(k[1] + k[3]) // 2}")
def ahead(): return int(log.said("next")[-1][1])
def hop(side=None, by_key=True):
    """Presses a side (the side of the next pad unless told otherwise), with its key or on that half of the pond. Gives what the log says came of it: (what, pad, strength left, fireflies)."""
    side = ahead() if side is None else side; t = time.time()
    if by_key: key(side)
    else: sh(f"input tap {WIDE // 4 if side == LEFT else WIDE * 3 // 4} {HIGH // 2}")
    w = log.wait("hop", 6, t); check(w is not None and int(w[1]) == side, f"a press on the {'left' if side == LEFT else 'right'} is taken: {w}")
    # (The side of the pad after it is told in a line of its own, after this one: it is waited for, so that the next press does not go by the old one.)
    if w[2] != "SPLASH": check(log.wait("next", 6, t) is not None, "the side of the next pad is told after a hop")
    return w[2], int(w[3]), int(w[4]), int(w[5])

adb("install", "-r", DEBUG); log = Log(); WIDE, HIGH = (int(v) for v in re.search(r"(\d+)x(\d+)", sh("wm size")).groups())
g = start(fresh=True); shot("1-start"); log.take()
check(g["score"] == 0 and g["flies"] == 0 and named(HINT, g["xml"]) and g["sides"] is not None and len(g["sides"]) == 5, f"a new pond: no points, the next five pads told ({g['sides']})")
check(len(log.keys) == 2 and log.said("next") and ahead() == g["sides"][0] and not log.said("bar") and saved() is None, "two keys are laid out, the log tells the side of the next pad as the screen does, and nothing is written down yet")
RULES = find("놀이 방법", g["xml"])
tap(RULES); check(lambda: named("개구리가 연잎을 밟고", starts=True), "the rules open"); shot("2-rules"); sh("input keyevent 4"); check(lambda: (lambda x: named(HINT, x) and not named("개구리가 연잎을 밟고", x, starts=True))(screen()), "back closes them")
tap(find("소리 끄기")); check(lambda: named("소리 켜기"), "the sound can be turned off")
g = start(); check(named("소리 켜기", g["xml"]), "and stays off"); tap(find("소리 켜기")); check(lambda: named("소리 끄기"), "and on again")
time.sleep(2); check(not log.said("bar") and not log.said("hop"), "nothing runs before the first hop")

# Up the pond: a press on the side of the next pad is a hop, with the key or on that half of the screen. The twentieth pad has a flower.
t0 = time.time(); flies = 0
for n in range(1, 26):
    what, pad, left, caught = hop(by_key=n % 3 != 0)
    good = what in ("HOPPED", "CAUGHT", "FLOWER") and pad == n and 0 < left <= FULL and caught == flies + (what == "CAUGHT")
    # (Every hop is looked at; only a few are told of.)
    if not good or n in (1, 10, 25): check(good, f"pad {n}: {what}, strength {left}, fireflies {caught}")
    flies = caught
    if n == FLOWER: check(what == "FLOWER" and left == FULL, f"the pad with the flower gives all the strength back: {what}, {left}")
bars = [int(w[1]) for w in log.said("bar", t0)]; check(len(bars) >= 5 and all(0 < b <= FULL for b in bars), f"the strength runs down and comes back with the hops: {bars[:12]}")
shot("3-hopping")

# Out of sight time stands still, and it waits to be sent on when the pond is back.
home = time.time(); sh("input keyevent 3"); away = time.time(); time.sleep(5); back = time.time(); sh(f"am start -W -n {PKG}/com.jeiel85.poljjak.ui.MainActivity"); time.sleep(2.5)
log.take(); during = [w for t, w in log.all if w[0] in ("bar", "over") and t > away + 1.5]; check(not during and log.said("held", home), f"nothing runs while the pond is out of sight, nor when it is back ({during[:3]})")
g = lake(); shot("4-waiting")
check(g is not None and named(ON, g["xml"]) and g["score"] == 25 + 3 * flies and g["flies"] == flies and g["sides"][0] == ahead(), f"it waits where it was: {g and g['score']} points on the screen, pad 25 and {flies} fireflies in the log")
t = time.time(); what, pad, left, flies = hop(); check(log.said("goes", t) and what != "SPLASH" and pad == 26, "a press sends it on, and is a hop")
# The rules hold it too.
t = time.time(); tap(RULES); check(log.wait("held", 6, t) is not None, "opening the rules holds it"); check(lambda: named("개구리가 연잎을 밟고", starts=True), "the rules open in the middle of a round"); opened = time.time(); time.sleep(4)
check(not log.said("bar", opened) and not log.said("over", t0), "nothing runs behind the rules"); sh("input keyevent 4"); check(lambda: (lambda x: named(ON, x) and not named("개구리가 연잎을 밟고", x, starts=True))(screen()), "and it waits when they are closed")

# The other side is the water: the round is over, counted and written down.
wrong = -ahead(); t = time.time(); what, pad, left, flies = hop(wrong); over = log.wait("over", 5, t); score = pad + 3 * flies
check(what == "SPLASH" and pad == 26 and over is not None and over[1:] == ["1", str(score), "26", str(flies)], f"a press on the side without a pad: {what}, and the round is over: {over}")
check(lambda: (lake() or {}).get("panel") == "over", "the end panel comes up"); g = lake(); shot("5-over")
check(g["total"] == score and g["score"] == score and named("물에 빠졌어요", g["xml"]) and named("연잎 26장", g["xml"]) and g.get("caught") == flies and named("새 기록", g["xml"]) and named(f"최고 {score}점", g["xml"]), "the panel says what happened, and it is the best so far")
check(saved() == (score, 1, 26), f"written down: {saved()}")
# A press beside the panel does nothing any more.
t = time.time(); sh(f"input tap {WIDE // 4} {HIGH * 9 // 10}"); time.sleep(1); check(not log.said("hop", t) and (lake() or {}).get("panel") == "over", "after the end a press on the pond is not a hop")
t = time.time(); tap(find("다시 하기", g["xml"])); check(log.wait("again", 5, t) is not None, "again"); g = lake()
check(g is not None and g["score"] == 0 and g["flies"] == 0 and named(HINT, g["xml"]) and named(f"최고 {score}", g["xml"]) and g["panel"] is None, "a new pond waits, the best stays in the corner")

# Left sitting after one hop, the pad sinks when its five seconds are up.
t = time.time(); hop(); first = [a for a, w in log.all if w[0] == "hop" and a >= t][0]; over = log.wait("over", 9, t); done = [a for a, w in log.all if w[0] == "over" and a >= t]
check(over is not None and over[1:] == ["2", "1", "1", "0"], f"the pad sinks under a frog that sits: {over}")
check(4.4 <= done[0] - first <= 5.8, f"a pad holds for five seconds: {done[0] - first:.2f} s")
check(lambda: (lake() or {}).get("panel") == "over", "the end panel comes up"); g = lake(); check(named("연잎이 가라앉았어요", g["xml"]) and not named("새 기록", g["xml"]) and saved() == (score, 2, 26), f"it is counted, and the best stays: {saved()}")

# Other shapes of screen: opened anew in each, the two keys are whole on the screen and large enough.
def whole(what, dp, wide, high):
    log.take(); log.keys.clear(); g = start(); log.take(); small = [k for k in log.keys.values() if k[2] - k[0] < 56 * dp or k[3] - k[1] < 56 * dp]; out = [k for k in log.keys.values() if k[0] < 0 or k[1] < 0 or k[2] > wide or k[3] > high]
    shot(what.replace(" ", "-")); check(len(log.keys) == 2 and not small and not out and g["sides"] is not None and named(HINT, g["xml"]), f"{what}: both keys, none too small {small[:2]} or off the screen {out[:2]}")
sh("wm size 720x1280; wm density 320"); time.sleep(2); whole("a small phone", 2.0, 720, 1280)
sh("wm size reset; wm density reset; settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(3); whole("on its side", 2.625, HIGH, WIDE)
sh("settings put system user_rotation 0"); time.sleep(3); sh("settings put system font_scale 1.3"); time.sleep(2); whole("large letters", 2.625, WIDE, HIGH)
sh("settings put system font_scale 1.0"); time.sleep(1); start(); log.take(); KEYS = {s: middle(k) for s, k in log.keys.items()}

# The release build says nothing to the log: the five pads its screen tells of are hopped in one go, and the rules hold the round to read the score.
adb("uninstall", PKG); adb("install", "-r", RELEASE); PKG = "com.jeiel85.poljjak"
g = start(); check(g["score"] == 0 and named(HINT, g["xml"]) and g["sides"] is not None and len(g["sides"]) == 5, "the release build opens on a new pond")
sh("; ".join(f"input tap {int(KEYS[s][0])} {int(KEYS[s][1])}" for s in g["sides"])); tap(find("놀이 방법", g["xml"])); check(lambda: named("개구리가 연잎을 밟고", starts=True), "the release build's rules open in a round"); g = lake(); shot("9-release")
check(g is not None and g["score"] >= 5 and g["panel"] is None, f"the release build hops: {g and g['score']} points after five pads")
# (Only this app's crashes: another app of the emulator may well have crashed meanwhile.)
crashes = adb("logcat", "-b", "crash", "-d"); bad = [l for l in crashes.splitlines() if "com.jeiel85.poljjak" in l]
check(not bad, f"nothing crashed: {bad[:3]}")
print("all good", flush=True)

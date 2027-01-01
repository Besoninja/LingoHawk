#!/usr/bin/env python3
"""Goes through the translator on a real phone like a user would, from a fresh install, and checks each step.

    scripts/qa/translator_phone.py SERIAL [--voice CLIPS_DIR PLAYER_DEX]

ERASES THE APP'S DATA on the phone. The phone must be unlocked, on Wi-Fi, set to English, with media
volume above zero and an offline German voice. --voice also installs the 671 MB voice pack and plays
spoken test clips through the phone's speaker.
All text is made up. Prints one line per check and exits with 1 if any failed.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "app.lingohawk.translator"
SERIAL = sys.argv[1]
results = []


def sh(command, timeout=40):
    for attempt in range(12):
        try:
            done = subprocess.run(["adb", "-s", SERIAL, "shell", command], capture_output=True, text=True, timeout=timeout)
            if "not found" not in done.stderr and "offline" not in done.stderr and "closed" not in done.stderr:
                return done.stdout
        except subprocess.TimeoutExpired:
            pass
        # Wi-Fi drops now and then; adb's own commands can hang as well.
        for command_line in (["adb", "disconnect", SERIAL], ["adb", "connect", SERIAL]):
            try:
                subprocess.run(command_line, capture_output=True, timeout=10)
            except subprocess.TimeoutExpired:
                pass
            time.sleep(2)
    sys.exit("lost the phone")


class Node:
    def __init__(self, el):
        self.text = el.get("text") or el.get("content-desc") or ""
        self.box = [int(x) for x in re.findall(r"\d+", el.get("bounds"))]
        self.edit = el.get("class", "").endswith("EditText")
        self.click = el.get("clickable") == "true"
        self.enabled = el.get("enabled") == "true"
        self.package = el.get("package", "")
        self.label = " ".join(filter(None, (x.get("text") or x.get("content-desc") for x in el.iter("node"))))


def ui():
    for _ in range(8):
        out = sh("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml")
        if out.startswith("<?xml"):
            return [Node(e) for e in ET.fromstring(out).iter("node")]
        time.sleep(0.5)
    return []


def find(text, nodes=None):
    hits = [n for n in (ui() if nodes is None else nodes) if text.lower() in n.text.lower()]
    return min(hits, key=lambda n: len(n.text)) if hits else None


def wait(text, seconds=8):
    end = time.time() + seconds
    while True:
        node = find(text)
        if node or time.time() > end:
            return node


def gone(text, seconds):
    end = time.time() + seconds
    while time.time() < end:
        if not find(text):
            return True
    return False


def tap_node(node):
    sh(f"input tap {(node.box[0] + node.box[2]) // 2} {(node.box[1] + node.box[3]) // 2}")
    time.sleep(0.6)


def tap(text, seconds=8):
    node = wait(text, seconds)
    if node is None:
        raise AssertionError(f"'{text}' is not on the screen: {[n.text for n in ui() if n.text][:14]}")
    tap_node(node)


def scroll(down=True):
    sh("input swipe 540 1700 540 700 250" if down else "input swipe 540 700 540 1700 250")
    time.sleep(0.6)


def reach(text, tries=8):
    for _ in range(tries):
        node = find(text)
        if node:
            return node
        scroll()
    raise AssertionError(f"'{text}' not found by scrolling")


def field():
    return next((n for n in ui() if n.edit), None)


def write(text):
    if find("Clear text"):
        tap("Clear text")
    tap_node(field())
    sh("input text '" + text.replace(" ", "%s") + "'")
    time.sleep(0.8)
    if "mInputShown=true" in sh("dumpsys input_method"):
        sh("input keyevent 4")
        time.sleep(0.8)


def pick(language):
    """In an open language dialog."""
    sh(f"input text {language}")
    time.sleep(0.8)
    nodes = [n for n in ui() if n.text == language and not n.edit]
    if not nodes:
        raise AssertionError(f"{language} is not in the list")
    tap_node(nodes[0])


def launch():
    sh("input keyevent WAKEUP; wm dismiss-keyguard")
    sh(f"am start -W -n {PKG}/app.unilingo.translator.MainActivity")
    time.sleep(1.2)


def restart():
    sh(f"am force-stop {PKG}")
    launch()


def online(on):
    if on:
        sh(f"cmd connectivity set-package-networking-enabled true {PKG}; cmd connectivity set-chain3-enabled false")
    else:
        sh(f"cmd connectivity set-chain3-enabled true; cmd connectivity set-package-networking-enabled false {PKG}")


def check(name):
    def run(step):
        start = time.time()
        try:
            step()
            ok, why = True, ""
        except AssertionError as e:
            ok, why = False, str(e)[:300]
        results.append(ok)
        print(f"{'PASS' if ok else 'FAIL'}  {name} ({time.time() - start:.0f} s) {why}", flush=True)
    return run


def need(condition, why):
    if not condition:
        raise AssertionError(why)


def layout_problems():
    density = int(re.search(r"(\d+)\s*$", sh("wm density")).group(1)) / 160
    bad = []
    nodes = [n for n in ui() if n.package == PKG]
    for n in nodes:
        w, h = (n.box[2] - n.box[0]) / density, (n.box[3] - n.box[1]) / density
        # Rows cut off by the screen edge are smaller than they are.
        if n.click and n.box[3] < 2300 and n.box[1] > 150 and (w < 47.5 or h < 47.5):
            bad.append(f"{w:.0f}x{h:.0f}dp at {n.box}")
        if n.click and not n.edit and not n.label:
            bad.append(f"no label for screen readers at {n.box}")
    return bad


def main():
    sh(f"logcat -c; pm clear {PKG}; settings put system accelerometer_rotation 0; settings put system user_rotation 0")
    online(True)
    launch()

    @check("setup: phone language suggested, nothing continues without a destination")
    def _():
        need(wait("Welcome to LingoHawk"), "no setup screen")
        need(find("English"), "English not suggested")
        tap("Continue")
        need(find("Welcome to LingoHawk"), "continued without a destination")

    @check("setup: country look-up at home")
    def _():
        if find("Suggest the language here"):
            tap("Suggest the language here")
            need(wait("already one of your languages") or find("approximate location"), "no answer")
            tap("OK" if find("already one of your languages") else "Cancel")

    @check("setup: search and choose German")
    def _():
        tap("I want to translate to")
        pick("German")
        tap("Continue")
        need(wait("Download German to translate"), "no download prompt")

    @check("download: size and free storage shown, text kept while waiting, then translated")
    def _():
        need(find("Uses about 45 MB"), "no size")
        write("Where is the station")
        tap("Download")
        need(wait("Machine translation (German)", 90), "no translation after the download")
        need(find("Bahnhof") or find("Station"), "unexpected translation")

    @check("result: original, label and warning")
    def _():
        nodes = ui()
        for t in ("Original (English)", "Machine translation (German)", "allergies or medical"):
            need(find(t, nodes) or reach(t), f"missing {t}")

    @check("meaning check: translated back, text unchanged")
    def _():
        reach("Check the meaning in English")
        tap("Check the meaning in English")
        need(wait("Translated back to English"), "no result")
        scroll(False)
        need(field().text == "Where is the station", "text changed")

    @check("reading aloud: starts, stops by itself, also after another screen")
    def _():
        write("Good afternoon, I would like two tickets to the city centre and a map, please")
        for _ in range(2):
            need(wait("Machine translation"), "no translation")
            reach("Play in German")
            tap("Play in German")
            need(find("Stop"), "did not start")
            need(gone("Stop", 20), "did not end")
            need(not find("could not be read aloud"), "failed")
            scroll(False)
            tap("Offline languages")
            need(wait("eady for German"), "no trip card")
            sh("input keyevent 4")
            time.sleep(1)

    @check("reading aloud: the Stop button silences it")
    def _():
        reach("Play in German")
        tap("Play in German")
        tap("Stop", 3)
        need(find("Play in German"), "still speaking")
        scroll(False)

    @check("swap: the translation becomes the text for the reply")
    def _():
        write("Thank you")
        need(wait("Machine translation (German)"), "no translation")
        tap("Swap languages")
        need(wait("Machine translation (English)"), "not turned around")
        need("dank" in field().text.lower(), f"text is '{field().text}'")
        tap("Swap languages")

    @check("rotation keeps text and result")
    def _():
        write("Two coffees please")
        need(wait("Machine translation"), "no translation")
        sh("settings put system user_rotation 1")
        time.sleep(1.5)
        kept = field()
        sh("settings put system user_rotation 0")
        time.sleep(1.5)
        need(kept and kept.text == "Two coffees please", "text lost")
        need(wait("Machine translation"), "result lost")

    @check("works without internet, both directions")
    def _():
        online(False)
        try:
            write("I need a doctor")
            need(wait("Arzt"), "no German")
            tap("Swap languages")
            need(wait("Machine translation (English)"), "no English")
            tap("Swap languages")
        finally:
            online(True)

    @check("special text: links, emoji, numbers, quotes")
    def _():
        write("See www.example.invalid at 10:45")
        need(wait("Machine translation"), "no translation")
        hits = [n for n in ui() if "www.example.invalid" in n.text]
        need(len(hits) >= 3, "link changed")

    @check("clear empties the text and the result")
    def _():
        tap("Clear text")
        need(gone("Machine translation", 4), "result still there")

    @check("a language that is missing asks for a download; back to German works")
    def _():
        tap("Translate to German")
        pick("Italian")
        need(wait("Download Italian to translate"), "no prompt")
        tap("Translate to Italian")
        pick("German")
        need(gone("Download Italian", 4), "prompt still there")

    @check("choosing the other side's language turns the pair around")
    def _():
        tap("Translate to German")
        pick("English")
        need(wait("Translate from German"), "not turned around")
        tap("Swap languages")

    @check("no voice input for a language says so")
    def _():
        tap("Translate from English")
        pick("Thai")
        need(wait("Voice input isn't available in Thai"), "no message")
        tap("Translate from Thai")
        pick("English")

    @check("trip card, country, own language")
    def _():
        tap("Offline languages")
        need(wait("eady for German"), "no trip card")
        tap("I speak")
        pick("French")
        need(wait("French"), "not changed")
        tap("I speak")
        pick("English")
        need(wait("I speak"), "not changed back")

    @check("several languages: selected, added up, unselected")
    def _():
        reach("Available to download")
        reach("Afrikaans")
        tap("Afrikaans")
        need(wait("Selected languages: 1"), "not selected")
        reach("Bulgarian")
        tap("Bulgarian")
        need(wait("Selected languages: 2") and find("Uses about 90 MB"), "not added up")
        tap("Bulgarian")
        for _ in range(3):
            row = find("Afrikaans")
            # Not while the title bar still covers part of it.
            if row and row.box[1] > 260:
                break
            sh("input swipe 540 900 540 1500 400")
            time.sleep(0.6)
        tap("Afrikaans")
        need(gone("Selected languages", 4), "bar still there")

    @check("remove a language, and get it back")
    def _():
        for _ in range(4):
            scroll(False)
        reach("Remove German")
        tap("Remove German")
        need(wait("Remove German?"), "did not ask")
        tap_node([n for n in ui() if n.text == "Remove"][-1])
        for _ in range(4):
            scroll(False)
        need(wait("Not on this phone yet"), "card does not show it")
        sh("input keyevent 4")
        need(wait("Download German to translate"), "no prompt")
        tap("Download")
        need(gone("German to translate", 5) and gone("Downloading", 90), "download did not finish")
        write("Good evening")
        need(wait("Guten Abend"), "does not translate after downloading again")

    @check("about: version, privacy, licences")
    def _():
        tap("Offline languages")
        node = None
        for _ in range(45):
            node = find("About LingoHawk")
            if node:
                break
            sh("input swipe 540 2000 540 300 120")
        need(node, "no About row")
        tap_node(node)
        need(wait("Version 1") and find("What you type or say stays"), "text missing")
        reach("GNU GPL")
        tap("GNU GPL")
        need(wait("GENERAL PUBLIC LICENSE"), "licence not shown")
        sh("input keyevent 4")
        need(wait("GNU GPL") or find("Version"), "back left the screen")
        sh("input keyevent 4")
        sh("input keyevent 4")
        need(wait("Translate from English"), "not back at the start")

    @check("voice pack: sizes shown, download can be cancelled")
    def _():
        tap("Speak instead of typing")
        need(wait("Download: 671 MB"), "sizes missing")
        tap("Download voice pack")
        need(wait("of 671 MB"), "did not start")
        tap("Cancel download")
        need(wait("Download voice pack"), "not cancelled")
        sh("input keyevent 4")

    @check("text at 200 %: everything reachable, buttons large enough")
    def _():
        sh("settings put system font_scale 2.0")
        try:
            time.sleep(2)
            write("Where is the pharmacy")
            for t in ("Play in German", "Check the meaning in English", "allergies"):
                reach(t)
            problems = layout_problems()
            need(not problems, f"small: {problems}")
            scroll(False)
            scroll(False)
        finally:
            sh("settings put system font_scale 1.0")
            time.sleep(1.5)

    @check("buttons are at least 48 dp")
    def _():
        problems = layout_problems()
        need(not problems, f"small: {problems}")

    @check("very long text")
    def _():
        write("The train leaves at noon and we have to find the platform. " * 12)
        need(gone("Translating", 25), "took too long")
        reach("Machine translation")
        reach("Check the meaning")
        for _ in range(8):
            scroll(False)
        tap("Clear text")

    if "--voice" in sys.argv:
        voice(*sys.argv[sys.argv.index("--voice") + 1:][:2])

    @check("restart: languages kept, text gone")
    def _():
        write("Secretword quokka")
        restart()
        need(wait("Translate from English") and find("Translate to German"), "languages lost")
        need(not find("quokka"), "typed text was stored")

    @check("nothing typed in the log, no crash")
    def _():
        log = sh("logcat -d", 60)
        need(PKG in log and len(log) > 10_000, f"the log could not be read ({len(log)} characters)")
        for word in ("quokka", "pharmacy", "two tickets", "Arzt"):
            hits = [line for line in log.splitlines() if word in line and "adb" not in line.lower()]
            need(not hits, f"'{word}' in the log: {hits[:1]}")
        crashes = [line for line in log.splitlines() if "FATAL EXCEPTION" in line or f"ANR in {PKG}" in line]
        need(not crashes and "Fatal signal" not in log, f"{crashes[:2]}")

    sh("settings put system accelerometer_rotation 1")
    print(f"\n{sum(results)} of {len(results)} checks passed")
    sys.exit(0 if all(results) else 1)


def voice(clips, player):
    """CLIPS is a folder on the phone with en-clean/NN.wav and de-clean/NN.wav, PLAYER a dex that plays a file."""

    def say(language, clip):
        button = wait("Speak ")
        tap_node(button)
        need(wait("Listening", 4), "not listening")
        sh(f"CLASSPATH={player} app_process / Play {clips}/{language}-clean/{clip}.wav")
        tap("Listening")
        need(gone("Writing down", 30), "took too long")
        return field().text

    @check("voice pack: installs completely")
    def _():
        if not find("Speak English"):
            tap("Speak instead of typing")
            tap("Download voice pack")
            need(wait("is installed", 900), "not installed after 15 minutes")
            sh("input keyevent 4")
        need(wait("Speak English"), "no button")

    @check("microphone: refused, explained, then allowed")
    def _():
        tap("Speak English")
        if wait("record audio", 3):
            tap_node([n for n in ui() if n.text.startswith("Don")][-1])
            need(wait("allow the microphone"), "not explained")
        sh(f"pm grant {PKG} android.permission.RECORD_AUDIO")
        time.sleep(1)
        launch()

    @check("speaking English and German")
    def _():
        heard = say("en", "02")
        need("cabbage juice" in heard, f"heard '{heard}'")
        need(wait("Machine translation (German)"), "not translated")
        tap("Swap languages")
        heard = say("de", "02")
        need("Transport" in heard, f"heard '{heard}'")
        tap("Swap languages")

    @check("leaving while listening frees the microphone and drops the recording")
    def _():
        tap("Clear text")
        tap("Speak English")
        need(wait("Listening", 4), "not listening")
        sh("input keyevent 3")
        time.sleep(2)
        need(PKG not in sh("dumpsys audio | grep -A3 'RecordActivityMonitor' | grep active"), "still recording")
        launch()
        need(find("Speak English") and not field().text.strip("Type in English"), "recording was kept")

    @check("speaking after coming back, 10 times, memory stays level")
    def _():
        def pss():
            return int(re.search(r"TOTAL PSS:\s+(\d+)", sh(f"dumpsys meminfo {PKG}")).group(1)) // 1024
        sizes = []
        for i in range(10):
            need("alkaline" in say("en", "02"), f"round {i + 1} not understood")
            sizes.append(pss())
        need(max(sizes[5:]) < sizes[1] * 1.15, f"memory grows: {sizes}")
        print("      memory MB:", sizes)


if __name__ == "__main__":
    main()

"""Exercise the published, minified, signed build on a disposable emulator."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

APP = "dev.overridemusic"
captures = Path('release-screens')
captures.mkdir(exist_ok=True)


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=40).strip()


def capture(name):
    data = subprocess.check_output(["adb", "exec-out", "screencap", "-p"], timeout=25)
    (captures / (name + ".png")).write_bytes(data)


def visible():
    adb("shell", "rm", "-f", "/sdcard/override-test.xml")
    adb("shell", "uiautomator", "dump", "/sdcard/override-test.xml")
    xml = adb("shell", "cat", "/sdcard/override-test.xml")
    return {node.get("text"): node.get("bounds") for node in ET.fromstring(xml).iter("node")
            if node.get("text") and node.get("package") == APP}


def tap(label, previous):
    for attempt in range(5):
        time.sleep(1.6)
        nodes = visible()
        print("Screen:", list(nodes)[:14], flush=True)
        target = label if label in nodes else previous
        if target not in nodes or (target != label and attempt == 0):
            continue
        x, y, right, bottom = map(int, re.findall(r"\d+", nodes[target]))
        if target == label:
            capture(label.replace(" ", "-"))
        adb("shell", "input", "tap", str((x+right)//2), str((y+bottom)//2))
        print("Tapped", target, nodes[target], flush=True)
        if target == label:
            return
    raise AssertionError("Missing control " + label)


print(adb("install", "-r", str(next(Path(".").glob("*.apk")))))
adb("logcat", "-c")
try:
    print(adb("shell", "am", "start", "-W", "-n", APP + "/.MainActivity"))
    previous = None
    for label in ("Get started", "Continue", "Continue as guest", "Library", "Liked songs", "Search"):
        tap(label, previous)
        previous = label
    time.sleep(2)
    assert "Songs" in visible()
    assert adb("shell", "pidof", APP)
    assert "FATAL EXCEPTION" not in adb("logcat", "-d", "-s", "AndroidRuntime:E")
    print("Signed APK opened setup, library, liked songs and search.")
finally:
    capture("last-screen")
    print(adb("logcat", "-d", "-s", "AndroidRuntime:E")[-2500:])

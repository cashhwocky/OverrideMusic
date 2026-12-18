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
    nodes = list(ET.fromstring(xml).iter("node"))
    # On a cold emulator the launcher may time out during boot. Only dismiss
    # Quickstep's system dialog, never an error belonging to the app under test.
    if any(node.get("package") == "android" and
           node.get("text", "").startswith("Quickstep") and "responding" in node.get("text", "")
           for node in nodes):
        close = next((node for node in nodes if node.get("package") == "android" and
                      (node.get("resource-id") == "android:id/aerr_close" or node.get("text") == "Close app")), None)
        if close is not None:
            print("Dismissing the emulator launcher dialog", flush=True)
            press(close.get("bounds"))
            return {}
    return {node.get("text"): node.get("bounds") for node in nodes
            if node.get("text") and node.get("package") == APP}


def press(bounds):
    x, y, right, bottom = map(int, re.findall(r"\d+", bounds))
    adb("shell", "input", "tap", str((x+right)//2), str((y+bottom)//2))


def tap(label, previous):
    for attempt in range(8):
        time.sleep(1.6)
        nodes = visible()
        print("Screen:", list(nodes)[:14], flush=True)
        target = label if label in nodes else previous
        if target not in nodes or (target != label and attempt == 0):
            continue
        if target == label:
            capture(label.replace(" ", "-"))
        press(nodes[target])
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
    for _ in range(4):
        if "Songs" in visible():
            break
        time.sleep(1.5)
    else:
        raise AssertionError("Search did not open")
    assert adb("shell", "pidof", APP)
    assert "FATAL EXCEPTION" not in adb("logcat", "-d", "-s", "AndroidRuntime:E")
    print("Signed APK opened setup, library, liked songs and search.")
finally:
    capture("last-screen")
    print(adb("logcat", "-d", "-s", "AndroidRuntime:E")[-2500:])

"""Exercise the published, minified, signed build on a disposable emulator."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

APP = "dev.overridemusic"


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=30).strip()


def tap(label):
    for _ in range(5):
        time.sleep(1)
        adb("shell", "uiautomator", "dump", "/sdcard/override-test.xml")
        xml = adb("shell", "cat", "/sdcard/override-test.xml")
        for node in ET.fromstring(xml).iter("node"):
            if node.get("text") == label:
                x, y, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
                adb("shell", "input", "tap", str((x+right)//2), str((y+bottom)//2))
                print("Tapped", label, flush=True)
                return
    raise AssertionError("Missing control " + label)


print(adb("install", str(next(Path(".").glob("*.apk")))))
adb("logcat", "-c")
try:
    print(adb("shell", "am", "start", "-W", "-n", APP + "/.MainActivity"))
    for label in ("Get started", "Continue", "Continue as guest", "Library", "Liked songs", "Search"):
        tap(label)
    time.sleep(2)
    assert adb("shell", "pidof", APP)
    assert "FATAL EXCEPTION" not in adb("logcat", "-d", "-s", "AndroidRuntime:E")
    print("Signed APK opened setup, library, liked songs and search.")
finally:
    print(adb("logcat", "-d", "-s", "AndroidRuntime:E")[-2500:])

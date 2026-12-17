"""Check the real Home → CMJ selector → Back flow on a test emulator.

Run with an empty history, Home visible and an English or Spanish locale.
Example: python3 tools/check_home_jump.py emulator-5554
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


def shell(*args):
    return subprocess.check_output(
        ["adb", "-s", sys.argv[1], "shell", *args], timeout=20
    )


def wait_for(*labels):
    deadline = time.monotonic() + 45
    path = "/data/local/tmp/openjump-home-check.xml"
    while time.monotonic() < deadline:
        if b"dumped to" not in shell("uiautomator", "dump", path):
            continue
        tree = ET.fromstring(shell("cat", path))
        for node in tree.iter("node"):
            if node.get("package") == "com.openjump.app" and node.get("text") in labels:
                return node
    raise AssertionError(f"Missing visible label from {labels}")


if __name__ == "__main__":
    if len(sys.argv) != 2 or not re.fullmatch(r"emulator-\d+", sys.argv[1]):
        sys.exit("Pass a test emulator serial, for example emulator-5554")
    actions = ("Probar salto", "Try a jump")
    button = wait_for(*actions)
    left, top, right, bottom = map(int, re.findall(r"\d+", button.get("bounds")))
    shell("input", "tap", str((left + right) // 2), str((top + bottom) // 2))
    wait_for("Marcar despegue", "Mark takeoff")
    shell("input", "keyevent", "KEYCODE_BACK")
    wait_for(*actions)
    print("OK: Home → CMJ selector → Home")

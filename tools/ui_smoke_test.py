#!/usr/bin/env python3
"""Lumen Android UI smoke test over ADB.

Walks every screen, taps key controls (including the VPN power button),
dumps the view hierarchy and screenshots, and fails if any FATAL EXCEPTION
or ANR appears in logcat. Works on a real device or an emulator.
"""
import os
import re
import sys
import time
import xml.etree.ElementTree as ET

ADB = os.environ.get(
    "ADB",
    os.path.join(os.path.dirname(__file__), "..", "..", ".toolchain", "sdk", "platform-tools", "adb.exe"),
)
OUT = os.environ.get("SMOKE_OUT", os.path.join(os.path.dirname(__file__), "..", "smoke-output"))
PKG = "com.lumen.network"
APK = os.environ.get("SMOKE_APK", "")

os.makedirs(OUT, exist_ok=True)


def adb(*args, timeout=30):
    import subprocess
    cmd = [ADB] + list(args)
    p = subprocess.run(cmd, capture_output=True, timeout=timeout)
    return p.stdout.decode("utf-8", "replace") + p.stderr.decode("utf-8", "replace")


def log(msg):
    print("[smoke]", msg, flush=True)


def dump_ui(tag):
    adb("shell", "uiautomator", "dump", "/sdcard/window.xml", "/dev/tty")
    xml = adb("shell", "cat", "/sdcard/window.xml")
    with open(os.path.join(OUT, f"ui-{tag}.xml"), "w", encoding="utf-8") as f:
        f.write(xml)
    return xml


def clickable_nodes(xml):
    nodes = []
    try:
        root = ET.fromstring(xml)
    except Exception:
        return nodes
    for n in root.iter("node"):
        if n.get("clickable") != "true":
            continue
        bounds = n.get("bounds", "")
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds)
        if not m:
            continue
        x1, y1, x2, y2 = map(int, m.groups())
        label = n.get("text") or n.get("content-desc") or n.get("resource-id") or ""
        nodes.append((label, (x1 + x2) // 2, (y1 + y2) // 2))
    return nodes


def tap(x, y):
    adb("shell", "input", "tap", str(x), str(y))


def screenshot(tag):
    path = os.path.join(OUT, f"screen-{tag}.png")
    adb("exec-out", "screencap", "-p")
    import subprocess
    with open(path, "wb") as f:
        subprocess.run([ADB, "exec-out", "screencap", "-p"], stdout=f, stderr=subprocess.DEVNULL)
    return path


def logcat_since(marker_file, extra=""):
    adb("logcat", "-d", "-v", "threadtime", "-s", "AndroidRuntime:E", "ActivityManager:I",
        "*:F", "*:E", " > " + marker_file)


def get_logcat():
    return adb("logcat", "-d", "-v", "threadtime")


def clear_logcat():
    adb("logcat", "-c")


def find_crash(text):
    bad = []
    for line in text.splitlines():
        if ("FATAL EXCEPTION" in line or "ANR in " + PKG in line
                or "AndroidRuntime" in line and "Exception" in line
                or "has died" in line and PKG in line):
            bad.append(line.strip())
    return bad


def main():
    log("devices: " + adb("devices").replace("\n", " | "))
    devices = [l for l in adb("devices").splitlines() if l.strip().endswith("\tdevice")]
    if not devices:
        log("ERROR: no device connected")
        return 2

    if APK:
        log("installing " + APK)
        log(adb("install", "-r", APK, timeout=120).strip())

    clear_logcat()
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-n", PKG + "/" + PKG + ".MainActivity")
    time.sleep(3)

    # Grant notifications if prompted, and accept VPN permission automatically
    # by dismissing any system dialog we can see with a permissive tap.
    pages = ["home", "nodes", "profiles", "tools", "settings"]
    labels = {"home": "首页", "nodes": "节点", "profiles": "场景", "tools": "工具", "settings": "设置"}
    report = []

    for page in pages:
        xml = dump_ui(page)
        nodes = clickable_nodes(xml)
        # find the bottom-nav tab by its Chinese label
        target = next((n for n in nodes if labels[page] in n[0]), None)
        if target and page != "home":
            tap(target[1], target[2])
            time.sleep(1.5)
        screenshot(page)
        xml = dump_ui(page + "-after")
        nodes = clickable_nodes(xml)
        report.append(f"{page}: {len(nodes)} clickable controls")

    # Exercise the power button on home (previously crashed)
    log("exercising power button on home")
    xml = dump_ui("home-pre-power")
    nodes = clickable_nodes(xml)
    target = next((n for n in nodes if "首页" in n[0]), None)
    if target:
        tap(target[1], target[2])
        time.sleep(1)
    xml = dump_ui("home-power")
    # The power toggle is the prominent control; tap nodes with empty label
    # near the top half, which is where the orb lives.
    power = next((n for n in clickable_nodes(xml) if n[1] > 100 and n[2] < 1100), None)
    if power:
        tap(power[1], power[2])
        time.sleep(3)
    screenshot("home-after-power")
    dump_ui("home-after-power")

    # Open the app-picker sub-screen from settings
    log("opening app picker")
    xml = dump_ui("settings-for-apps")
    # navigate back to settings first
    nodes = clickable_nodes(xml)
    target = next((n for n in nodes if "设置" in n[0]), None)
    if target:
        tap(target[1], target[2])
        time.sleep(1)
    xml = dump_ui("settings2")
    nodes = clickable_nodes(xml)
    picker = next((n for n in nodes if "分应用" in n[0] or "应用" in n[0]), None)
    if picker:
        tap(picker[1], picker[2])
        time.sleep(1.5)
        screenshot("apps")
        dump_ui("apps")

    logcat = get_logcat()
    crashes = find_crash(logcat)
    with open(os.path.join(OUT, "logcat.txt"), "w", encoding="utf-8") as f:
        f.write(logcat)

    print("\n=== SMOKE REPORT ===")
    for line in report:
        print(" ", line)
    if crashes:
        print("  CRASHES DETECTED:")
        for c in crashes[:30]:
            print("   ", c)
    else:
        print("  No FATAL EXCEPTION / ANR detected in logcat.")
    print("  Screenshots and UI dumps:", OUT)
    return 1 if crashes else 0


if __name__ == "__main__":
    sys.exit(main())

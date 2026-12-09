#!/usr/bin/env python3
"""Exercise the right-hand Control Center and repeated notification swipes on the project phone."""
import json
import re
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
from device import run


def shell(*args):
    return run("shell", *map(str, args)).strip()


def shade():
    dump = shell("dumpsys", "activity", "service", "com.android.systemui/.SystemUIService",
                 "QuickSettingsControllerImpl")
    values = dict(re.findall(r"^\s*(\w+)=([\w.]+)\s*$", dump, re.MULTILINE))
    if values["mBarState"] != "0":
        raise RuntimeError("The test needs an unlocked phone")
    if float(values["mShadeExpandedFraction"]) < 0.01:
        return "closed"
    if float(values["mShadeExpandedFraction"]) < 0.99:
        return "partial"
    if values["mFullyExpanded"] == "true":
        return "controls"
    return "notifications" if values["mExpanded"] == "false" else "partial"


def main():
    dimensions = re.findall(r"(?:Physical|Override) size: (\d+)x(\d+)", shell("wm", "size"))
    w, h = map(int, dimensions[-1])
    if w >= h:
        raise RuntimeError("The test needs portrait orientation")
    asleep = "mWakefulness=Awake" not in shell("dumpsys", "power")
    results = {}

    def swipe(x1, y1, x2, y2, duration=350):
        shell("input", "swipe", round(w*x1), round(h*y1), round(w*x2), round(h*y2), duration)
        time.sleep(0.7)

    def close():
        shell("cmd", "statusbar", "collapse")
        for _ in range(20):
            if shade() == "closed":
                return
            time.sleep(0.1)
        raise AssertionError("Shade did not close")

    try:
        shell("input", "keyevent", "KEYCODE_WAKEUP")
        shell("wm", "dismiss-keyguard")
        time.sleep(0.7)
        for name, x, y in (("left_header", .22, .012), ("right_header", .78, .012),
                           ("list_top", .22, .066), ("card", .22, .105), ("list", .5, .35)):
            close()
            swipe(.22, .01, .22, .74)
            results["open_" + name] = shade()
            swipe(x, y, x, .88)
            results["repeat_" + name] = shade()
        close()
        swipe(.78, .01, .78, .74)
        results["right"] = shade()
        # A regular upward swipe must still leave the controls.
        swipe(.75, .88, .75, .12)
        results["up_from_controls"] = shade()
    finally:
        shell("cmd", "statusbar", "collapse")
        if asleep:
            shell("input", "keyevent", "KEYCODE_SLEEP")
    print(json.dumps(results), flush=True)
    if (any(value != "notifications" for key, value in results.items()
            if key.startswith(("open_", "repeat_"))) or results["right"] != "controls"
            or results["up_from_controls"] in ("partial", "controls")):
        raise SystemExit(1)


if __name__ == "__main__":
    main()

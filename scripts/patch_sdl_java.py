#!/usr/bin/env python3
"""Bolt's hooks in SDL3's Java glue (external/SDL), applied in the APK job after fetching it.

SDLActivity.dispatchKeyEvent passes gamepad keys through Bolt's button mapper
(dev.boltnative.input.ButtonRemap) first, so the PS2 button map applies to every SDL game activity
in the APK: Bolt's engines and SafeHouse's Sly games. Idempotent.

usage: patch_sdl_java.py <SDL checkout>
"""
import pathlib
import sys

root = pathlib.Path(sys.argv[1])
f = root / "android-project/app/src/main/java/org/libsdl/app/SDLActivity.java"
s = f.read_text()
hook = "dev.boltnative.input.ButtonRemap.remap(this, event)"
if hook not in s:
    anchor = "public boolean dispatchKeyEvent(KeyEvent event) {\n"
    assert s.count(anchor) == 1, "SDLActivity.dispatchKeyEvent not found"
    s = s.replace(anchor, anchor + """        // Bolt Native: the PS2 button map (null: the key is not used by the game).
        event = """ + hook + """;
        if (event == null) {
            return true;
        }
""")
    f.write_text(s)
    print(f"patched: {f}")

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
# The in-game menu first (Back on the Thor, in game activities only), then the button map.
menu_hook = "dev.boltnative.ingame.InGameMenu.handle(this, mSurface, event)"
anchor = "public boolean dispatchKeyEvent(KeyEvent event) {\n"
if menu_hook not in s:
    assert s.count(anchor) == 1, "SDLActivity.dispatchKeyEvent not found"
    s = s.replace(anchor, anchor + """        // Bolt Native: Back opens the in-game menu over the paused game.
        if (""" + menu_hook + """) {
            return true;
        }
""")
    f.write_text(s)
    print(f"patched (menu): {f}")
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

# Games always full screen: OpenGOAL opens a 640x480 resizable window, and for a windowed style SDL
# shows the status and navigation bars again (the battery bar over Jak). In Bolt's game activities
# the immersive branch is always taken. (The same condition also guards KEEP_SCREEN_ON: the anchor
# includes the next line, which only the window-style branch has.)
nxt = "\n                            int flags = View.SYSTEM_UI_FLAG_FULLSCREEN |"
style_old = "if ((msg.obj instanceof Integer) && ((Integer) msg.obj != 0)) {" + nxt
style_new = ("if (((msg.obj instanceof Integer) && ((Integer) msg.obj != 0))\n"
             "                                || dev.boltnative.ingame.InGameMenu.isGameActivity(context)) {" + nxt)
s = f.read_text()
if style_new not in s:
    assert s.count(style_old) == 1, "SDLActivity window style branch not found"
    s = s.replace(style_old, style_new)
    f.write_text(s)
    print(f"patched (fullscreen): {f}")

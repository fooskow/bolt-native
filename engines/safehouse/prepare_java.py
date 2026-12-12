#!/usr/bin/env python3
"""Prepares SafeHouse's Android Java side (org.safehouse.android) for Bolt's APK.

SafeHouse's launcher, installer and games are native libraries driven by a small Java layer
(NativeBridge, LauncherActivity / DirectActivity, GameActivity, the keeper and tool services, the
touch controls). Bolt ships that layer unchanged in its own package, with only what living inside
another app needs:

  * SDL: SafeHouse's activities extend SDL2's SDLActivity; in Bolt they extend SDL3's (one SDL Java
    glue per APK) and load libSDL3.so before sdl2-compat's libSDL2.so, which gives SafeHouse's
    native code the SDL2 API on top of SDL3. The members SafeHouse uses exist in SDL3's class.
  * Resources: R is Bolt's (dev.boltnative.R); the font and icon are copied into Bolt's res.
  * The documents provider gets an authority of Bolt's, so an installed SafeHouse app and Bolt can
    live side by side.

Every edit is anchored on exact text and asserted.

usage: prepare_java.py <safehouse-checkout> <out-dir>
  writes <out-dir>/java/org/safehouse/android/*.java and <out-dir>/res/{font,drawable}/...
"""
import pathlib
import shutil
import sys

PKG = "org/safehouse/android"


def must_replace(text: str, old: str, new: str, name: str) -> str:
    n = text.count(old)
    assert n >= 1, f"{name}: anchor not found: {old!r}"
    return text.replace(old, new)


def main():
    src = pathlib.Path(sys.argv[1])
    out = pathlib.Path(sys.argv[2])
    java_in = src / "android/app/src/main/java" / PKG
    java_out = out / "java" / PKG
    if java_out.exists():
        shutil.rmtree(java_out)
    java_out.mkdir(parents=True)

    for f in sorted(java_in.glob("*.java")):
        s = f.read_text()
        name = f.name
        if "R.drawable." in s:
            s = s.replace("R.drawable.", "dev.boltnative.R.drawable.")
        if "R.font." in s:
            s = s.replace("R.font.", "dev.boltnative.R.font.")
        if name == "GameActivity.java":
            s = must_replace(s, 'return new String[] {"SDL2", NativeBridge.gameLibrary(getIntent())};',
                             'return new String[] {"SDL3", "SDL2", NativeBridge.gameLibrary(getIntent())};', name)
        if name == "LauncherActivity.java":
            s = must_replace(s, 'return new String[] {"SDL2", "safehouse"};',
                             'return new String[] {"SDL3", "SDL2", "safehouse"};', name)
        if name == "SafeHouseDocumentsProvider.java":
            s = must_replace(s, 'AUTHORITY = "org.safehouse.android.documents";',
                             'AUTHORITY = "dev.boltnative.safehouse.documents";', name)
        (java_out / name).write_text(s)

    res_in = src / "android/app/src/main/res"
    for sub, fname in (("font", "atkinson_hyperlegible_bold.ttf"), ("drawable", "safehouse_icon.png")):
        (out / "res" / sub).mkdir(parents=True, exist_ok=True)
        shutil.copy2(res_in / sub / fname, out / "res" / sub / fname)
    print(f"SafeHouse Java: {len(list(java_out.glob('*.java')))} classes prepared in {java_out}")


if __name__ == "__main__":
    main()

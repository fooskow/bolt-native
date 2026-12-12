#!/usr/bin/env python3
"""Android adaptations of SafeHouse for Bolt, applied before the native build. Idempotent.

Bolt runs SafeHouse's launcher program headless (`--install ISO`) and shows the install's progress
on its own game page. The launcher already prints the installer's JSON progress events
({"stage", "completed", "total", "item"}) on its stdout, which SafeHouse sends to logcat; Bolt also
writes those lines to $HOME/bolt-safehouse.log (HOME is the app's files folder), where the game page
reads them.

usage: patch_android.py <safehouse-checkout>
"""
import pathlib
import sys

root = pathlib.Path(sys.argv[1])
f = root / "platform/android/android_app.cpp"
s = f.read_text()
if "bolt_progress_line" not in s:
    anchor = "namespace {\n// stdout / stderr into logcat"
    assert s.count(anchor) == 1, "android_app.cpp: redirect anchor not found"
    helper = '''namespace {
// Bolt Native: the launcher's own output lines (a headless install's progress events) also go to
// $HOME/bolt-safehouse.log, read by Bolt's game page. Bolt empties the file before each install.
void bolt_progress_line(const std::string& line) {
    static FILE* out = nullptr;
    if (!out) {
        const char* home = std::getenv("HOME");
        if (!home || !*home) return;
        out = std::fopen((std::string(home) + "/bolt-safehouse.log").c_str(), "a");
        if (!out) return;
    }
    std::fputs(line.c_str(), out);
    std::fputc('\\n', out);
    std::fflush(out);
}
}  // namespace
'''
    s = s.replace(anchor, helper + anchor, 1)
    write = '''                    __android_log_write(ANDROID_LOG_INFO, "SafeHouse", line.c_str());
                    line.clear();'''
    assert s.count(write) >= 1, "android_app.cpp: logcat write anchor not found"
    # Only the launcher's own redirect (the first one, redirectOutputToLogcat).
    s = s.replace(write, '''                    __android_log_write(ANDROID_LOG_INFO, "SafeHouse", line.c_str());
                    bolt_progress_line(line);
                    line.clear();''', 1)
    if "#include <cstdio>" not in s:
        s = "#include <cstdio>\n#include <cstdlib>\n" + s
    f.write_text(s)
    print(f"patched: {f}")

#!/usr/bin/env python3
"""Applies Bolt Native's hooks to an OpenGOAL tree (mainline, Ottsel's or the Switch fork's).

Anchor-based and idempotent instead of a fixed-context diff, because Bolt builds OpenGOAL from
more than one base (mainline for the compiler, Ottsel's GLES renderer work for Android) and their
contexts differ around the same functions.

Hooks (all no-ops outside Bolt, see app/src/main/cpp/include/bolt/engine_shim.h):
  * game/bolt/engine_shim.h            copied in
  * jak1 kmachine.cpp                  companion telemetry in update_discord_rpc (called every
                                       frame by pc-settings `update`), telemetry_open at init
  * jak2/jak3 kmachine_extras / kmachine  same, when the anchors exist (see JAK23 below)
  * game/graphics/pipelines/opengl.cpp ADPF frame hints on the render thread, ended before swap
  * goalc/emitter                      two ARM64 code-generation correctness fixes found and
                                       documented by the OpenGOAL Switch port
                                       (fildicio/jak-project-switch), present in mainline and in
                                       Ottsel's base: a real 0x00000000 instruction was emitted as
                                       0 bytes (every later offset shifted by -4), and
                                       std::variant's converting constructor could build ARM64
                                       instructions as x86. Both corrupt compiled GOAL code.

Usage: apply_bolt_hooks.py <opengoal-tree> [--check]
"""
import re
import shutil
import sys
from pathlib import Path

MARK = "// Bolt Native:"

JAK1_TELEMETRY = '''  // Bolt Native: publish the collectibles for the AYN Thor's companion screen. The game calls
  // this every frame (pc-settings update), Bolt rate-limits it to ~10 Hz; no-op outside Bolt.
  if (discord_info && bolt::shim::telemetry_begin()) {
    auto* bi = Ptr<DiscordInfo>(discord_info).c();
    bolt::shim::telemetry_set("power_cells", (int)*Ptr<float>(bi->fuel).c(), 101);
    bolt::shim::telemetry_set("precursor_orbs", (int)*Ptr<float>(bi->money_total).c(), 2000);
    bolt::shim::telemetry_set("scout_flies", (int)*Ptr<float>(bi->buzzer_total).c(), 112);
    bolt::shim::telemetry_set("deaths", *Ptr<int>(bi->deaths).c(), 0);
    bolt::shim::telemetry_area(get_full_level_name(level_names, level_name_remap,
                                                   Ptr<String>(bi->level).c()->data()));
    bolt::shim::telemetry_state(Ptr<Symbol>(bi->cutscene)->value != offset_of_s7() ? "cutscene"
                                                                                  : "playing");
    bolt::shim::telemetry_end();
  }
'''

RENDER_BEGIN = '''  // Bolt Native: ADPF work hints for this (render) thread, measured up to the buffer swap so
  // vsync waiting is not counted as work. No-op outside Bolt.
  static const bool bolt_adpf = [] {
    bolt::shim::runtime_init_from_env();
    return true;
  }();
  (void)bolt_adpf;
  bolt::shim::frame_begin();
'''


class Patcher:
    def __init__(self, root: Path, check: bool):
        self.root = root
        self.check = check
        self.changed = []
        self.skipped = []

    def edit_group(self, edits):
        """All-or-nothing: either every file of the group is changed, or none is."""
        staged = []
        for rel, fn in edits:
            path = self.root / rel
            if not path.exists():
                self.skipped.append(f"{rel} (missing; group left untouched)")
                return
            text = path.read_text()
            new = fn(text)
            if new is None:
                self.skipped.append(f"{rel} (anchor not found; group left untouched)")
                return
            staged.append((rel, path, text, new))
        for rel, path, text, new in staged:
            if new != text:
                self.changed.append(rel)
                if not self.check:
                    path.write_text(new)

    def edit(self, rel: str, fn):
        path = self.root / rel
        if not path.exists():
            self.skipped.append(f"{rel} (missing)")
            return
        text = path.read_text()
        new = fn(text)
        if new is None:
            self.skipped.append(f"{rel} (anchor not found)")
        elif new != text:
            self.changed.append(rel)
            if not self.check:
                path.write_text(new)


def insert_after(text: str, anchor: str, block: str, guard: str):
    if guard in text:
        return text  # already applied
    i = text.find(anchor)
    if i < 0:
        return None
    j = i + len(anchor)
    return text[:j] + block + text[j:]


def add_include(text: str):
    inc = '#include "game/bolt/engine_shim.h"\n'
    if inc in text:
        return text
    # Before the first project include so ordering stays alphabetical-ish and valid.
    i = text.find('#include "game/')
    if i < 0:
        i = text.find('#include "common/')
    if i < 0:
        return None
    return text[:i] + inc + text[i:]


def patch_jak1_kmachine(text: str):
    t = add_include(text)
    if t is None:
        return None
    t = insert_after(t, "void update_discord_rpc(u32 discord_info) {\n", JAK1_TELEMETRY,
                     "bolt::shim::telemetry_set(\"power_cells\"")
    if t is None:
        return None
    t = insert_after(t, "void InitMachine_PCPort() {\n", '  bolt::shim::telemetry_open("jak1");\n',
                     'bolt::shim::telemetry_open("jak1")')
    return t


def patch_opengl(text: str):
    t = add_include(text)
    if t is None:
        return None
    t = insert_after(t, "void GLDisplay::render() {\n", RENDER_BEGIN, "bolt::shim::frame_begin();")
    if t is None:
        return None
    if "bolt::shim::frame_end();" in t:
        return t
    start = t.find("void GLDisplay::render() {\n")
    swap = t.find("SDL_GL_SwapWindow(m_window);", start)
    if swap < 0:
        return None
    line_start = t.rfind("\n", 0, swap) + 1
    indent = t[line_start:swap]
    return t[:line_start] + indent + "bolt::shim::frame_end();\n" + t[line_start:]


EMITTER_NULL_FIELD = '''  // Bolt Native (from fildicio/jak-project-switch): set only by IGen::ARM64::null()'s placeholder.
  // Detecting "null" as `count == 1 && encodings[0] == 0` also matched real instructions whose
  // encoding is 0x00000000: they were emitted as 0 bytes, shifting every later offset by -4 and
  // corrupting the rest of the function (undefined-instruction crashes on ARM64 hardware).
  bool is_null = false;
'''

EMITTER_CTORS = '''  // Bolt Native (from fildicio/jak-project-switch): explicit overloads instead of a converting
  // template. With the template, std::variant's own converting constructor picked the
  // alternative, and InstructionX86's implicit InstructionX86(u8) constructor could win over the
  // exact InstructionARM64 match, so ARM64 instructions were re-encoded as x86.
  Instruction(InstructionX86 v) : instr(std::move(v)) {}
  Instruction(InstructionARM64 v) : instr(std::move(v)) {}'''


def patch_instruction_h(text: str):
    if "bool is_null = false;" in text:
        return text
    # The array bound is `max_instrs` in mainline and `kMaxInstrs` in older trees.
    m = list(re.finditer(r"  u32 encodings\[\w+\]\{\};\n  u8 count = 0;\n", text))
    if len(m) != 1:
        return None
    t = text[:m[0].end()] + EMITTER_NULL_FIELD + text[m[0].end():]
    old_check = "if (count == 1 && encodings[0] == 0) {"
    if t.count(old_check) != 2:  # emit() and length()
        return None
    t = t.replace(old_check, "if (is_null) {")
    old_ctor = "  template <typename T>\n  Instruction(T v) : instr(std::move(v)) {}"
    if t.count(old_ctor) != 1:
        return None
    return t.replace(old_ctor, EMITTER_CTORS, 1)


def patch_igen_arm64(text: str):
    if "result.is_null = true;" in text:
        return text
    old = "InstructionARM64 null() {\n  // dummy empty byte\n  return InstructionARM64(0b0);\n}"
    if text.count(old) != 1:
        return None
    return text.replace(old, "InstructionARM64 null() {\n  // dummy empty byte: flagged so a real "
                        "0x00000000 encoding is never mistaken for it\n  InstructionARM64 "
                        "result(0b0);\n  result.is_null = true;\n  return result;\n}", 1)


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    root = Path(sys.argv[1]).resolve()
    check = "--check" in sys.argv
    here = Path(__file__).resolve().parent
    shim = here.parents[1] / "app/src/main/cpp/include/bolt/engine_shim.h"

    p = Patcher(root, check)
    dest = root / "game/bolt/engine_shim.h"
    if not dest.exists() or dest.read_bytes() != shim.read_bytes():
        p.changed.append("game/bolt/engine_shim.h")
        if not check:
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(shim, dest)

    p.edit("game/kernel/jak1/kmachine.cpp", patch_jak1_kmachine)
    p.edit("game/graphics/pipelines/opengl.cpp", patch_opengl)
    p.edit_group([("goalc/emitter/Instruction.h", patch_instruction_h),
                  ("goalc/emitter/IGenARM64.cpp", patch_igen_arm64)])

    verb = "would change" if check else "changed"
    for c in p.changed:
        print(f"{verb}: {c}")
    for s in p.skipped:
        print(f"SKIPPED: {s}")
    return 1 if p.skipped else 0


if __name__ == "__main__":
    sys.exit(main())

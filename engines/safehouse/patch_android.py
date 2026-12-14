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


# ---------------------------------------------------------------------------------------------------
# Sly 3 Europe (SCES-53409). SafeHouse knows only the USA disc of Sly 3. The PAL executable is the same
# game built a few weeks later: the same code with its data moved (PAL's eleven-language select, more
# movie keys, bigger text buffers). The port reads its tables through CDisc::PbElf, which maps every
# USA address to the disc's own with a REGIONRANGE table (as SafeHouse does for Sly 2's other regions):
# sly3_regionmap_pal.inc beside this script. The rest:
#   - the disc's KNOWNDISC entry (its region's language list is the boot's region 4: 11 languages);
#   - the game's language ids (english, british, french, ... : the executable's own table, the same in
#     every release) set apart from the port's LANG_ ids where they differ (the PAL disc has "british",
#     not "english"; dutch / portuguese and finnish sit elsewhere): the worlds' and movies' language
#     lists use the game's ids;
#   - the text ids: the same as the USA's (the code's own ids are; Sly 2's European offsets are not);
#   - the installer: SLY3.WAD is not in the PAL disc's directory (the game never opens it by name: it
#     reads the image by sector from 0xCA0), so the variant checks the sector is inside the image.
here = pathlib.Path(__file__).resolve().parent


def edit(rel, marker, changes):
    p = root / rel
    t = p.read_text()
    if marker in t:
        return
    for old, new in changes:
        assert t.count(old) == 1, f"{rel}: anchor not found once: {old[:70]!r}"
        t = t.replace(old, new, 1)
    assert marker in t, f"{rel}: marker {marker!r} missing after the edit"
    p.write_text(t)
    print(f"patched: {p}")


(root / "Sly3-Release/regionmap_pal_bolt.inc").write_text((here / "sly3_regionmap_pal.inc").read_text())

edit("Sly3-Release/disc.cpp", "s_amapPal3", [
    ('const KNOWNDISC s_adisc[] = {\n',
     '#include "regionmap_pal_bolt.inc"  // Bolt Native: Sly 3 Europe\nconst KNOWNDISC s_adisc[] = {\n'),
    ('sly3::ELF_CRC32, DISCREGION::Usa, nullptr, 0, nullptr, 0, 0, 0},\n',
     'sly3::ELF_CRC32, DISCREGION::Usa, nullptr, 0, nullptr, 0, 0, 0},\n'
     '    {"Europe (SCES-53409)", "SCES_534.09", 3198500, 0x66C9FCAFu, DISCREGION::Europe, s_amapPal3, std::size(s_amapPal3),\n'
     '     nullptr, 0, 4, 0},\n'),
    ('" is not a supported Sly 3 disc (USA SCUS-97464)"', '" is not a supported Sly 3 disc (USA SCUS-97464, Europe SCES-53409)"'),
])

edit("Sly3-Release/region.cpp", "GameLangOf", [
    # Sly 2's European text offsets are not Sly 3's: Sly 3 Europe uses the USA ids
    ('    case DISCREGION::Europe:\n        if (std::strncmp(g_disc.SzDisc(), "Europe v1.00", 12)',
     '    case DISCREGION::Europe:\n        if (std::strncmp(g_disc.SzDisc(), "Europe (SCES-53409)", 19) == 0) return nullptr;  // Bolt\n'
     '        if (std::strncmp(g_disc.SzDisc(), "Europe v1.00", 12)'),
    ('int LanguageOfDiscIndex(int i)\n{',
     '''// Bolt Native: the game's language ids (the executable's names table: english, british, french, italian, german,
// spanish, portuguese, dutch, danish, norwegian, swedish, finnish, japanese, korean, chinese) and the port's LANG_
// ids. The USA disc has only id 0 (english = LANG_English), so this matters for the European disc, whose list is
// british, french, german, spanish, italian, dutch, portuguese, danish, finnish, norwegian, swedish.
namespace
{
constexpr int c_cGameLang = 15;
constexpr int s_aLangOfGame[c_cGameLang] = {LANG_English, LANG_English, LANG_French, LANG_Italian, LANG_German,
    LANG_Spanish, LANG_Portuguese, LANG_Dutch, LANG_Danish, LANG_Norwegian, LANG_Swedish, LANG_Finnish, LANG_Japanese,
    LANG_Korean, LANG_Chinese};
bool FGameLangIds() { return g_disc.FIsOpen() && g_disc.Region() == DISCREGION::Europe; }
int GameLangOfDiscIndex(int i)
{
    int c = 0;
    uint32_t va = 0;
    if (!FRegionLanguages(c, va) || i < 0 || i >= c) return 0;
    return int(Le32(g_disc.PbElfOwn(va + 4u * uint32_t(i), 4)));
}
}

int GameLangOf(int lang)
{
    if (!FGameLangIds() || lang < 0 || lang >= LANG_Max) return lang;
    int c = 0;
    uint32_t va = 0;
    const int cDisc = FRegionLanguages(c, va) ? c : 0;
    // the disc's own id for it (English: british on the European disc)
    for (int k = 0; k < cDisc; ++k)
    {
        const int id = GameLangOfDiscIndex(k);
        if (id >= 0 && id < c_cGameLang && s_aLangOfGame[id] == lang) return id;
    }
    for (int id = 0; id < c_cGameLang; ++id)
        if (s_aLangOfGame[id] == lang) return id;
    return lang;
}

int LanguageOfDiscIndex(int i)
{
    if (FGameLangIds())
    {
        const int id = GameLangOfDiscIndex(i);
        return id >= 0 && id < c_cGameLang ? s_aLangOfGame[id] : LANG_English;
    }'''),
])

edit("Sly3-Release/region.h", "GameLangOf", [
    ('int LangWorld();\n',
     'int LangWorld();\n// Bolt Native: a LANG_ id as the game\'s own language id (the worlds\' and movies\' language lists; the same on the\n'
     '// USA disc, the European disc\'s ids differ: region.cpp)\nint GameLangOf(int lang);\n'),
])

edit("Sly3-Release/sound.cpp", "GameLangOf", [
    ('    const int langWorld = LangWorld();   // (PC:', '    const int langWorld = GameLangOf(LangWorld());   // (PC:'),
])
edit("Sly3-Release/sw.cpp", "GameLangOf", [
    ('    const int langWorld = LangWorld();\n', '    const int langWorld = GameLangOf(LangWorld());\n'),
])
edit("Sly3-Release/fmv.cpp", "GameLangOf", [
    ('"audio" + std::to_string(LangWorld() + 1)', '"audio" + std::to_string(GameLangOf(LangWorld()) + 1)'),
    ('pb[3] == LangWorld() + 1)', 'pb[3] == GameLangOf(LangWorld()) + 1)'),
])
edit("Sly3-Release/transition.cpp", "GameLangOf", [
    ('setN({"flags", "lang"}, g_nLang);', 'setN({"flags", "lang"}, GameLangOf(g_nLang));'),
])

edit("platform/install.h", "sly3PalSystemFiles", [
    ('    uint64_t installedBytes = 0;\n};',
     '    uint64_t installedBytes = 0;\n'
     '    // (Bolt Native) the data file is on the image at DiscImageInstall::dataFileSector but not in its directory\n'
     '    // (Sly 3 Europe: the game reads SLY3.WAD by sector only)\n'
     '    bool dataFileUnlisted = false;\n};'),
    ('inline constexpr DiscVariant sly3Variants[] = {\n'
     '    {"SCUS_974.64", "SCUS-97464", "USA", sly3ExecutableSha1, sly3VolumeBlocks, sly3SystemFiles, std::size(sly3SystemFiles)},\n',
     'inline constexpr const char* sly3PalSystemFiles[] = {"SYSTEM.CNF", "SCES_534.09", "IOPRP300.IMG"};\n'
     'inline constexpr DiscVariant sly3Variants[] = {\n'
     '    {"SCUS_974.64", "SCUS-97464", "USA", sly3ExecutableSha1, sly3VolumeBlocks, sly3SystemFiles, std::size(sly3SystemFiles)},\n'
     '    {"SCES_534.09", "SCES-53409", "Europe", "f0a74251b4c13f9fa040565db7bef0439ff3cb7e", 2161648, sly3PalSystemFiles,\n'
     '     std::size(sly3PalSystemFiles), 0, true},\n'),
])

edit("platform/games.h", '"SCES_534.09"', [
    ('    { "SCUS_974.64", GameId::Sly3, "USA" },\n',
     '    { "SCUS_974.64", GameId::Sly3, "USA" },\n    { "SCES_534.09", GameId::Sly3, "Europe", true },\n'),
])

edit("File Extractor/main.cpp", "dataFileUnlisted", [
    ('    if(valid && d.dataFile) {\n        const auto* file=volume.find(d.dataFile);\n',
     '    if(valid && d.dataFile && variant->dataFileUnlisted) {\n'
     '        valid=static_cast<uint64_t>(d.dataFileSector)*cane::kIsoSector<imageSize;\n'
     '    } else if(valid && d.dataFile) {\n        const auto* file=volume.find(d.dataFile);\n'),
])

edit("platform/switch/image_install.cpp", "dataFileUnlisted", [
    ('    if (valid && d.dataFile)\n    {\n        const cane::IsoFile* file = volume.find(d.dataFile);\n',
     '    if (valid && d.dataFile && variant->dataFileUnlisted)\n'
     '        valid = uint64_t(d.dataFileSector) * cane::kIsoSector < imageSize;\n'
     '    else if (valid && d.dataFile)\n    {\n        const cane::IsoFile* file = volume.find(d.dataFile);\n'),
])

# The European executable's script loader (0x2256E0, USA 0x225220) knows one more command, 0x78: two U8 (its
# executor does nothing with it). The European worlds use it, so its two bytes are read (or every later command
# of that script would be read from the wrong place); the USA worlds have none.
edit("Sly3-Release/game/scpt3.cpp", "id 0x78", [
    ('#include "../bis.h"\n', '#include "../bis.h"\n#include "../disc.h"\n'),
    ('        if (cmd.id >= 0x78) continue;',
     '        // (Bolt Native) the European loader\'s id 0x78: two U8, executed as nothing\n'
     '        if (cmd.id == 0x78 && g_disc.Region() == DISCREGION::Europe)\n'
     '        {\n'
     '            cmd.an.push_back(pbis->S8Read() & 0xFF);\n'
     '            cmd.an.push_back(pbis->S8Read() & 0xFF);\n'
     '            continue;\n'
     '        }\n'
     '        if (cmd.id >= 0x78) continue;'),
])

# (the record's language, as transition.cpp writes it: the game's id)
edit("Sly3-Release/savedata.cpp", "GameLangOf", [
    ('    rLang.SetS32(g_nLang);', '    rLang.SetS32(GameLangOf(g_nLang));'),
] + ([] if '#include "region.h"' in (root / "Sly3-Release/savedata.cpp").read_text() else
     [('#include "savedata.h"\n', '#include "savedata.h"\n#include "region.h"\n')]))

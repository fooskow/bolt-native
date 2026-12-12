// Host test for Bolt's disc reader and telemetry writer: build with tests/host/run.sh.
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>

#include "bolt/telemetry.h"
#include "disc/disc.h"

static int g_failures = 0;
#define CHECK(cond)                                                          \
    do {                                                                     \
        if (!(cond)) {                                                       \
            std::fprintf(stderr, "FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond); \
            ++g_failures;                                                    \
        }                                                                    \
    } while (0)

static void check_disc(const std::string& path, const char* fmt, const std::string& crc) {
    std::string err;
    auto img = bolt::disc::open_image(path, &err);
    CHECK(img != nullptr);
    if (!img) {
        std::fprintf(stderr, "  %s: %s\n", path.c_str(), err.c_str());
        return;
    }
    bolt::disc::Identity id;
    CHECK(bolt::disc::identify(*img, &id, &err));
    CHECK(std::strcmp(bolt::disc::format_name(id.format), fmt) == 0);
    CHECK(id.is_ps2);
    CHECK(id.serial == "SCUS-97199");
    CHECK(id.boot_file == "SCUS_971.99");
    CHECK(id.volume_id == "BOLT_TEST_DISC");
    CHECK(id.disc_version == "1.01");
    CHECK(id.video_mode == "NTSC");
    char buf[16];
    std::snprintf(buf, sizeof(buf), "%08x", id.elf_crc32);
    CHECK(crc == buf);
    auto lvl = bolt::disc::find(*img, "data/level.dgo");
    CHECK(lvl.has_value());
    if (lvl) {
        std::vector<uint8_t> bytes;
        CHECK(bolt::disc::read_file(*img, *lvl, &bytes));
        CHECK(bytes.size() == 4 + 256 * 20);
        CHECK(std::memcmp(bytes.data(), "DGO!", 4) == 0);
        CHECK(bytes[4 + 255] == 255 && bytes[4 + 256] == 0);
    }
    std::printf("ok  %-6s %s\n", fmt, bolt::disc::to_json(id).c_str());
}

int main(int argc, char** argv) {
    if (argc < 3) {
        std::fprintf(stderr, "usage: %s <dir> <elf-crc32>\n", argv[0]);
        return 2;
    }
    const std::string dir = argv[1], crc = argv[2];
    check_disc(dir + "/test.iso", "iso", crc);
    check_disc(dir + "/test.bin", "bin", crc);
    check_disc(dir + "/test.cue", "bin", crc);
    check_disc(dir + "/test.cso", "cso", crc);

    // CSO -> ISO conversion is byte-identical to the original ISO.
    {
        std::string err;
        auto img = bolt::disc::open_image(dir + "/test.cso", &err);
        const std::string out = dir + "/converted.iso";
        uint64_t last = 0;
        CHECK(img && bolt::disc::convert_to_iso(*img, out, [&](uint64_t d, uint64_t) { last = d; return true; }, &err));
        CHECK(last == img->sector_count());
        FILE* a = std::fopen((dir + "/test.iso").c_str(), "rb");
        FILE* b = std::fopen(out.c_str(), "rb");
        bool same = a && b;
        int ca = 0, cb = 0;
        while (same && (ca = std::fgetc(a)) != EOF) {
            cb = std::fgetc(b);
            if (ca != cb) same = false;
        }
        if (same && b) same = std::fgetc(b) == EOF;
        if (a) std::fclose(a);
        if (b) std::fclose(b);
        CHECK(same);
        // Cancelling leaves nothing behind.
        auto img2 = bolt::disc::open_image(dir + "/test.bin", &err);
        CHECK(!bolt::disc::convert_to_iso(*img2, dir + "/cancel.iso", [](uint64_t, uint64_t) { return false; }, &err));
        CHECK(err == "cancelled");
        CHECK(std::fopen((dir + "/cancel.iso.part").c_str(), "rb") == nullptr);
        std::printf("ok  cso->iso conversion byte-identical, cancel clean\n");
    }
    // PS1 disc: identified, but flagged as not PS2.
    {
        std::string err;
        auto img = bolt::disc::open_image(dir + "/ps1.iso", &err);
        bolt::disc::Identity id;
        CHECK(img && bolt::disc::identify(*img, &id, &err));
        CHECK(!id.is_ps2);
        CHECK(id.serial == "SLUS-00594");
    }
    // Boot-line parsing edge cases.
    {
        std::string f, s;
        CHECK(bolt::disc::parse_boot_line("cdrom0:\\\\DATA\\\\SLES_525.68;1", &f, &s));
        CHECK(s == "SLES-52568");
        CHECK(!bolt::disc::parse_boot_line("cdrom0:\\FOO;1", &f, &s));
    }
    // Not a disc.
    {
        std::string err;
        CHECK(bolt::disc::open_image(dir + "/../make_test_discs.py", &err) == nullptr);
    }

    // Telemetry round trip through the mapped file.
    {
        const std::string path = dir + "/telemetry.bin";
        setenv(BOLT_TELEMETRY_ENV, path.c_str(), 1);
        CHECK(bolt_telemetry_open("jak1") == 0);
        CHECK(bolt_telemetry_begin() == 1);
        bolt_telemetry_set("power_cells", 42, 101);
        bolt_telemetry_set("precursor_orbs", 1337, 2000);
        bolt_telemetry_set("power_cells", 43, 101);
        bolt_telemetry_set_area("Sentinel Beach");
        bolt_telemetry_end();
        CHECK(bolt_telemetry_begin() == 0);  // rate-limited
        FILE* f = std::fopen(path.c_str(), "rb");
        bolt_telemetry t{};
        CHECK(f && std::fread(&t, sizeof(t), 1, f) == 1);
        if (f) std::fclose(f);
        CHECK(t.magic == BOLT_TELEMETRY_MAGIC);
        CHECK((t.seq & 1u) == 0 && t.seq >= 4);
        CHECK(t.count == 2);
        CHECK(std::strcmp(t.game, "jak1") == 0);
        CHECK(std::strcmp(t.counters[0].key, "power_cells") == 0 && t.counters[0].value == 43);
        CHECK(t.counters[1].value == 1337 && t.counters[1].max == 2000);
        CHECK(std::strcmp(t.area, "Sentinel Beach") == 0);
        std::printf("ok  telemetry (%zu bytes, seq %u)\n", sizeof(t), t.seq);
    }

    if (g_failures) {
        std::fprintf(stderr, "%d check(s) failed\n", g_failures);
        return 1;
    }
    std::puts("all host tests passed");
    return 0;
}

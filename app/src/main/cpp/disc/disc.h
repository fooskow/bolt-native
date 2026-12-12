// SPDX-License-Identifier: GPL-3.0-or-later
// Bolt Native — reading PS2 disc images and identifying the game on them.
//
// Formats: .iso (2048-byte sectors), .bin / .img raw (2352-byte sectors, Mode 1 or Mode 2 Form 1,
// with or without a .cue next to it), .cso (CISO v1/v2, deflate) and .chd (through libchdr when
// built with BOLT_HAVE_LIBCHDR). Everything is read through one sector interface so the ISO9660
// walker and the identification never care where the bytes came from.
#pragma once

#include <cstdint>
#include <functional>
#include <memory>
#include <optional>
#include <string>
#include <vector>

namespace bolt::disc {

constexpr uint32_t kSectorSize = 2048;

enum class Format { Iso, RawBin, Cso, Chd, Unknown };

const char* format_name(Format f);

// A disc image readable as a list of 2048-byte user-data sectors.
class Image {
public:
    virtual ~Image() = default;
    virtual Format format() const = 0;
    // Number of 2048-byte sectors.
    virtual uint64_t sector_count() const = 0;
    // Reads `count` sectors starting at `lba` into `out` (count * 2048 bytes). False on error.
    virtual bool read(uint64_t lba, uint32_t count, uint8_t* out) = 0;
    // Size of the file(s) on storage, for the UI.
    virtual uint64_t file_size() const = 0;
};

// Opens `path`, sniffing the format from the first bytes (not the extension: Android's picker
// may drop it). A .cue is followed to its first BIN. Returns nullptr and fills `error` on failure.
std::unique_ptr<Image> open_image(const std::string& path, std::string* error);

// One file found on the disc.
struct Entry {
    uint32_t lba = 0;
    uint32_t size = 0;
    bool directory = false;
};

// Looks a path up in the ISO9660 filesystem ("SYSTEM.CNF", "DATA/LEVEL.DGO"; case-insensitive,
// ";1" version suffixes ignored).
std::optional<Entry> find(Image& image, const std::string& path);

// Reads a whole file found with find().
bool read_file(Image& image, const Entry& e, std::vector<uint8_t>* out);

struct Identity {
    Format format = Format::Unknown;
    bool is_ps2 = false;          // BOOT2 present (PS1 discs have BOOT)
    std::string serial;           // normalised "SCUS-97199"
    std::string boot_file;        // "SCUS_971.99"
    std::string volume_id;        // PVD volume identifier, trimmed
    std::string disc_version;     // SYSTEM.CNF VER (e.g. "1.01"), may be empty
    std::string video_mode;       // SYSTEM.CNF VMODE ("NTSC"/"PAL"), may be empty
    uint32_t elf_crc32 = 0;       // CRC32 of the boot executable: tells reprints apart
    uint64_t sectors = 0;
    uint64_t file_size = 0;
};

// Identifies the disc. Returns false and fills `error` when the image is not a readable
// PlayStation disc.
bool identify(Image& image, Identity* out, std::string* error);

// "cdrom0:\SCUS_971.99;1" -> boot file "SCUS_971.99", serial "SCUS-97199".
bool parse_boot_line(const std::string& value, std::string* boot_file, std::string* serial);

// Writes the image's 2048-byte sectors out as a plain .iso (for engines whose extractor only
// reads ISO: OpenGOAL). `progress(done, total)` is called every few MB; returning false cancels.
// The output is written to `out_path + ".part"` and renamed when complete, so a cancelled or
// failed conversion never leaves a truncated .iso behind.
bool convert_to_iso(Image& image, const std::string& out_path,
                    const std::function<bool(uint64_t, uint64_t)>& progress, std::string* error);

// Identity as compact JSON for the Kotlin side.
std::string to_json(const Identity& id);

}  // namespace bolt::disc

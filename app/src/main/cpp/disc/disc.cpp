// SPDX-License-Identifier: GPL-3.0-or-later
// Bolt Native — disc images and identification (see disc.h).
#include "disc.h"

#include <zlib.h>

#include <algorithm>
#include <cctype>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <sstream>

#ifdef BOLT_HAVE_LIBCHDR
#include <libchdr/chd.h>
#endif

namespace bolt::disc {
namespace {

uint32_t le32(const uint8_t* p) {
    return uint32_t(p[0]) | uint32_t(p[1]) << 8 | uint32_t(p[2]) << 16 | uint32_t(p[3]) << 24;
}
uint64_t le64(const uint8_t* p) { return uint64_t(le32(p)) | uint64_t(le32(p + 4)) << 32; }

std::string upper(std::string s) {
    for (auto& c : s) c = char(std::toupper(static_cast<unsigned char>(c)));
    return s;
}

std::string trim(const std::string& s) {
    size_t b = 0, e = s.size();
    while (b < e && std::isspace(static_cast<unsigned char>(s[b]))) ++b;
    while (e > b && (std::isspace(static_cast<unsigned char>(s[e - 1])) || s[e - 1] == '\0')) --e;
    return s.substr(b, e - b);
}

// Plain file with a fixed sector stride and a fixed offset of the 2048 user bytes in each sector.
class StrideImage final : public Image {
public:
    StrideImage(std::FILE* f, uint64_t size, uint32_t stride, uint32_t offset, Format fmt)
        : f_(f), size_(size), stride_(stride), offset_(offset), fmt_(fmt) {}
    ~StrideImage() override { std::fclose(f_); }
    Format format() const override { return fmt_; }
    uint64_t sector_count() const override { return size_ / stride_; }
    uint64_t file_size() const override { return size_; }
    bool read(uint64_t lba, uint32_t count, uint8_t* out) override {
        if (lba + count > sector_count()) return false;
        if (stride_ == kSectorSize) {
            if (fseeko(f_, off_t(lba * kSectorSize), SEEK_SET) != 0) return false;
            return std::fread(out, kSectorSize, count, f_) == count;
        }
        std::vector<uint8_t> raw(stride_);
        for (uint32_t i = 0; i < count; ++i) {
            if (fseeko(f_, off_t((lba + i) * stride_), SEEK_SET) != 0) return false;
            if (std::fread(raw.data(), 1, stride_, f_) != stride_) return false;
            std::memcpy(out + size_t(i) * kSectorSize, raw.data() + offset_, kSectorSize);
        }
        return true;
    }

private:
    std::FILE* f_;
    uint64_t size_;
    uint32_t stride_;
    uint32_t offset_;
    Format fmt_;
};

// CISO v1/v2: blocks of `block_size` bytes, each raw-deflated or stored, with an index table.
class CsoImage final : public Image {
public:
    static std::unique_ptr<Image> open(std::FILE* f, uint64_t file_size, std::string* error) {
        uint8_t h[24];
        if (std::fread(h, 1, 24, f) != 24) {
            *error = "CSO header too short";
            return nullptr;
        }
        auto img = std::unique_ptr<CsoImage>(new CsoImage(f, file_size));
        img->total_ = le64(h + 8);
        img->block_ = le32(h + 16);
        img->version_ = h[20];
        img->align_ = h[21];
        if (img->block_ == 0 || img->block_ % kSectorSize != 0 || img->block_ > (1u << 20)) {
            *error = "CSO block size unsupported";
            img->f_ = nullptr;
            std::fclose(f);
            return nullptr;
        }
        const uint64_t blocks = (img->total_ + img->block_ - 1) / img->block_;
        img->index_.resize(blocks + 1);
        if (std::fread(img->index_.data(), 4, blocks + 1, f) != blocks + 1) {
            *error = "CSO index truncated";
            return nullptr;
        }
        img->plain_.resize(img->block_);
        img->comp_.resize(img->block_ * 2 + 64);
        return img;
    }
    ~CsoImage() override {
        if (f_) std::fclose(f_);
    }
    Format format() const override { return Format::Cso; }
    uint64_t sector_count() const override { return total_ / kSectorSize; }
    uint64_t file_size() const override { return file_size_; }
    bool read(uint64_t lba, uint32_t count, uint8_t* out) override {
        for (uint32_t i = 0; i < count; ++i) {
            const uint64_t byte = (lba + i) * kSectorSize;
            const uint64_t block = byte / block_;
            if (!load_block(block)) return false;
            std::memcpy(out + size_t(i) * kSectorSize, plain_.data() + (byte % block_), kSectorSize);
        }
        return true;
    }

private:
    CsoImage(std::FILE* f, uint64_t size) : f_(f), file_size_(size) {}

    bool load_block(uint64_t block) {
        if (block == cached_) return true;
        if (block + 1 >= index_.size()) return false;
        const uint32_t a = index_[block], b = index_[block + 1];
        const uint64_t pos = uint64_t(a & 0x7FFFFFFFu) << align_;
        const uint64_t end = uint64_t(b & 0x7FFFFFFFu) << align_;
        if (end < pos) return false;
        const uint64_t len = end - pos;
        if (len > comp_.size()) comp_.resize(len);
        if (fseeko(f_, off_t(pos), SEEK_SET) != 0) return false;
        const size_t got = std::fread(comp_.data(), 1, len, f_);
        // The last block may be stored with padding cut off: accept short reads at EOF.
        const bool flag = (a & 0x80000000u) != 0;
        const bool stored = version_ >= 2 ? (len >= block_) : flag;
        if (version_ >= 2 && !stored && flag) return false;  // CSOv2 LZ4 block: not supported
        if (stored) {
            std::memset(plain_.data(), 0, block_);
            std::memcpy(plain_.data(), comp_.data(), std::min<size_t>(got, block_));
        } else {
            z_stream z{};
            if (inflateInit2(&z, -15) != Z_OK) return false;
            z.next_in = comp_.data();
            z.avail_in = uInt(got);
            z.next_out = plain_.data();
            z.avail_out = block_;
            const int r = inflate(&z, Z_FINISH);
            inflateEnd(&z);
            if (r != Z_STREAM_END && !(r == Z_BUF_ERROR && z.avail_out == 0)) return false;
        }
        cached_ = block;
        return true;
    }

    std::FILE* f_;
    uint64_t file_size_;
    uint64_t total_ = 0;
    uint32_t block_ = 0;
    uint8_t version_ = 1;
    uint8_t align_ = 0;
    std::vector<uint32_t> index_;
    std::vector<uint8_t> plain_, comp_;
    uint64_t cached_ = ~0ull;
};

#ifdef BOLT_HAVE_LIBCHDR
// CHD made by `chdman createdvd` (2048-byte units) or `createcd` (2352 + 96 subcode units).
class ChdImage final : public Image {
public:
    static std::unique_ptr<Image> open(const std::string& path, uint64_t file_size,
                                       std::string* error) {
        chd_file* chd = nullptr;
        if (chd_open(path.c_str(), CHD_OPEN_READ, nullptr, &chd) != CHDERR_NONE) {
            *error = "CHD could not be opened";
            return nullptr;
        }
        const chd_header* h = chd_get_header(chd);
        auto img = std::unique_ptr<ChdImage>(new ChdImage(chd, file_size));
        img->hunk_bytes_ = h->hunkbytes;
        img->unit_bytes_ = h->unitbytes;
        img->units_ = h->logicalbytes / h->unitbytes;
        img->hunk_.resize(h->hunkbytes);
        if (img->unit_bytes_ == kSectorSize) {
            img->offset_ = 0;
        } else if (img->unit_bytes_ >= 2352) {
            // CD frames: find the mode of the first data sector to pick the user-data offset.
            img->offset_ = 24;
            uint8_t frame[2448];
            if (img->read_unit(16, frame)) img->offset_ = frame[15] == 1 ? 16 : 24;
        } else {
            *error = "CHD unit size unsupported";
            return nullptr;
        }
        return img;
    }
    ~ChdImage() override { chd_close(chd_); }
    Format format() const override { return Format::Chd; }
    uint64_t sector_count() const override { return units_; }
    uint64_t file_size() const override { return file_size_; }
    bool read(uint64_t lba, uint32_t count, uint8_t* out) override {
        std::vector<uint8_t> unit(unit_bytes_);
        for (uint32_t i = 0; i < count; ++i) {
            if (!read_unit(lba + i, unit.data())) return false;
            std::memcpy(out + size_t(i) * kSectorSize, unit.data() + offset_, kSectorSize);
        }
        return true;
    }

private:
    ChdImage(chd_file* c, uint64_t size) : chd_(c), file_size_(size) {}
    bool read_unit(uint64_t unit, uint8_t* out) {
        const uint64_t per_hunk = hunk_bytes_ / unit_bytes_;
        const uint64_t hunk = unit / per_hunk;
        if (hunk != cached_) {
            if (chd_read(chd_, uint32_t(hunk), hunk_.data()) != CHDERR_NONE) return false;
            cached_ = hunk;
        }
        std::memcpy(out, hunk_.data() + (unit % per_hunk) * unit_bytes_, unit_bytes_);
        return true;
    }
    chd_file* chd_;
    uint64_t file_size_;
    uint32_t hunk_bytes_ = 0, unit_bytes_ = 0, offset_ = 0;
    uint64_t units_ = 0;
    std::vector<uint8_t> hunk_;
    uint64_t cached_ = ~0ull;
};
#endif

std::string dirname_of(const std::string& path) {
    const auto slash = path.find_last_of('/');
    return slash == std::string::npos ? std::string() : path.substr(0, slash + 1);
}

// First FILE of a cue sheet, resolved next to the .cue.
std::string bin_from_cue(const std::string& cue_path) {
    std::ifstream in(cue_path);
    std::string line;
    while (std::getline(in, line)) {
        const std::string t = trim(line);
        if (upper(t.substr(0, 5)) != "FILE ") continue;
        std::string name;
        const auto q1 = t.find('"');
        const auto q2 = q1 == std::string::npos ? q1 : t.find('"', q1 + 1);
        if (q1 != std::string::npos && q2 != std::string::npos) {
            name = t.substr(q1 + 1, q2 - q1 - 1);
        } else {
            std::istringstream ss(t.substr(5));
            ss >> name;
        }
        if (!name.empty() && name[0] != '/') name = dirname_of(cue_path) + name;
        return name;
    }
    return {};
}

}  // namespace

const char* format_name(Format f) {
    switch (f) {
        case Format::Iso: return "iso";
        case Format::RawBin: return "bin";
        case Format::Cso: return "cso";
        case Format::Chd: return "chd";
        default: return "unknown";
    }
}

std::unique_ptr<Image> open_image(const std::string& path_in, std::string* error) {
    std::string path = path_in;
    std::string dummy;
    if (error == nullptr) error = &dummy;

    std::FILE* f = std::fopen(path.c_str(), "rb");
    if (f == nullptr) {
        *error = "cannot open file";
        return nullptr;
    }
    uint8_t head[64] = {};
    const size_t n = std::fread(head, 1, sizeof(head), f);

    // A cue sheet is text starting (after optional BOM/whitespace/REM lines) with FILE somewhere.
    if (n >= 4 && (std::memcmp(head, "FILE", 4) == 0 || std::memcmp(head, "REM ", 4) == 0 ||
                   std::memcmp(head, "\xEF\xBB\xBF", 3) == 0)) {
        std::fclose(f);
        const std::string bin = bin_from_cue(path);
        if (bin.empty()) {
            *error = "cue sheet names no BIN file";
            return nullptr;
        }
        return open_image(bin, error);
    }

    fseeko(f, 0, SEEK_END);
    const uint64_t size = uint64_t(ftello(f));
    fseeko(f, 0, SEEK_SET);

    if (n >= 8 && std::memcmp(head, "MComprHD", 8) == 0) {
        std::fclose(f);
#ifdef BOLT_HAVE_LIBCHDR
        return ChdImage::open(path, size, error);
#else
        *error = "CHD support not built in";
        return nullptr;
#endif
    }
    if (n >= 4 && std::memcmp(head, "CISO", 4) == 0) {
        return CsoImage::open(f, size, error);
    }
    if (n >= 4 && std::memcmp(head, "ZISO", 4) == 0) {
        std::fclose(f);
        *error = "ZSO (LZ4) images are not supported yet: convert to CSO, CHD or ISO";
        return nullptr;
    }
    static const uint8_t kSync[12] = {0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF,
                                      0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x00};
    if (n >= 16 && std::memcmp(head, kSync, 12) == 0 && size % 2352 == 0) {
        const uint32_t offset = head[15] == 1 ? 16 : 24;  // Mode 1 or Mode 2 Form 1
        return std::make_unique<StrideImage>(f, size, 2352, offset, Format::RawBin);
    }
    if (size % kSectorSize == 0 && size >= 17 * kSectorSize) {
        return std::make_unique<StrideImage>(f, size, kSectorSize, 0, Format::Iso);
    }
    std::fclose(f);
    *error = "not a disc image (unknown format)";
    return nullptr;
}

namespace {

// Name of a directory record, upper-cased, without ";1" and a trailing dot.
std::string record_name(const uint8_t* rec) {
    const uint8_t len = rec[32];
    std::string name(reinterpret_cast<const char*>(rec + 33), len);
    const auto semi = name.find(';');
    if (semi != std::string::npos) name.resize(semi);
    if (!name.empty() && name.back() == '.') name.pop_back();
    return upper(name);
}

std::optional<Entry> find_in_dir(Image& image, const Entry& dir, const std::string& name) {
    const uint32_t sectors = (dir.size + kSectorSize - 1) / kSectorSize;
    std::vector<uint8_t> buf(kSectorSize);
    for (uint32_t s = 0; s < sectors && s < 4096; ++s) {
        if (!image.read(dir.lba + s, 1, buf.data())) return std::nullopt;
        uint32_t pos = 0;
        while (pos < kSectorSize) {
            const uint8_t len = buf[pos];
            if (len == 0) break;  // rest of the sector is padding
            if (pos + len > kSectorSize || len < 34) break;
            const uint8_t* rec = buf.data() + pos;
            if (rec[32] > 1 || (rec[33] != 0 && rec[33] != 1)) {
                if (record_name(rec) == name) {
                    Entry e;
                    e.lba = le32(rec + 2);
                    e.size = le32(rec + 10);
                    e.directory = (rec[25] & 0x02) != 0;
                    return e;
                }
            }
            pos += len;
        }
    }
    return std::nullopt;
}

}  // namespace

std::optional<Entry> find(Image& image, const std::string& path) {
    std::vector<uint8_t> pvd(kSectorSize);
    if (!image.read(16, 1, pvd.data())) return std::nullopt;
    if (pvd[0] != 1 || std::memcmp(pvd.data() + 1, "CD001", 5) != 0) return std::nullopt;
    const uint8_t* root = pvd.data() + 156;
    Entry cur{le32(root + 2), le32(root + 10), true};

    std::string p = upper(path);
    std::replace(p.begin(), p.end(), '\\', '/');
    std::stringstream ss(p);
    std::string part;
    while (std::getline(ss, part, '/')) {
        if (part.empty()) continue;
        const auto semi = part.find(';');
        if (semi != std::string::npos) part.resize(semi);
        if (!cur.directory) return std::nullopt;
        auto next = find_in_dir(image, cur, part);
        if (!next) return std::nullopt;
        cur = *next;
    }
    return cur;
}

bool read_file(Image& image, const Entry& e, std::vector<uint8_t>* out) {
    const uint32_t sectors = (e.size + kSectorSize - 1) / kSectorSize;
    out->resize(size_t(sectors) * kSectorSize);
    // Read in chunks of 64 sectors to keep CSO/CHD caches warm without huge buffers.
    for (uint32_t s = 0; s < sectors; s += 64) {
        const uint32_t n = std::min<uint32_t>(64, sectors - s);
        if (!image.read(e.lba + s, n, out->data() + size_t(s) * kSectorSize)) return false;
    }
    out->resize(e.size);
    return true;
}

bool parse_boot_line(const std::string& value, std::string* boot_file, std::string* serial) {
    // "cdrom0:\SCUS_971.99;1" or "cdrom0:\\DATA\\SLUS_209.09;1"
    std::string v = trim(value);
    const auto colon = v.find(':');
    if (colon != std::string::npos) v = v.substr(colon + 1);
    while (!v.empty() && (v.front() == '\\' || v.front() == '/')) v.erase(v.begin());
    const auto semi = v.find(';');
    if (semi != std::string::npos) v.resize(semi);
    const auto last = v.find_last_of("\\/");
    const std::string file = last == std::string::npos ? v : v.substr(last + 1);
    if (file.size() < 9) return false;
    *boot_file = upper(file);
    // Serial: 4 letters + digits, dropping '_' and '.'
    std::string letters, digits;
    for (char c : *boot_file) {
        if (std::isalpha(static_cast<unsigned char>(c)) && digits.empty()) letters += c;
        else if (std::isdigit(static_cast<unsigned char>(c))) digits += c;
    }
    if (letters.size() != 4 || digits.size() != 5) return false;
    *serial = letters + "-" + digits;
    return true;
}

bool identify(Image& image, Identity* out, std::string* error) {
    std::string dummy;
    if (error == nullptr) error = &dummy;
    *out = Identity{};
    out->format = image.format();
    out->sectors = image.sector_count();
    out->file_size = image.file_size();

    std::vector<uint8_t> pvd(kSectorSize);
    if (!image.read(16, 1, pvd.data()) || pvd[0] != 1 ||
        std::memcmp(pvd.data() + 1, "CD001", 5) != 0) {
        *error = "no ISO9660 filesystem";
        return false;
    }
    out->volume_id = trim(std::string(reinterpret_cast<const char*>(pvd.data() + 40), 32));

    auto cnf = find(image, "SYSTEM.CNF");
    if (!cnf) {
        *error = "SYSTEM.CNF not found: not a PlayStation disc";
        return false;
    }
    std::vector<uint8_t> text;
    if (!read_file(image, *cnf, &text)) {
        *error = "SYSTEM.CNF unreadable";
        return false;
    }
    std::istringstream in(std::string(text.begin(), text.end()));
    std::string line, boot;
    while (std::getline(in, line)) {
        const auto eq = line.find('=');
        if (eq == std::string::npos) continue;
        const std::string key = upper(trim(line.substr(0, eq)));
        const std::string val = trim(line.substr(eq + 1));
        if (key == "BOOT2") {
            boot = val;
            out->is_ps2 = true;
        } else if (key == "BOOT" && boot.empty()) {
            boot = val;
        } else if (key == "VER") {
            out->disc_version = val;
        } else if (key == "VMODE") {
            out->video_mode = upper(val);
        }
    }
    if (boot.empty() || !parse_boot_line(boot, &out->boot_file, &out->serial)) {
        *error = "SYSTEM.CNF has no usable BOOT2 line";
        return false;
    }

    // CRC32 of the boot ELF: Greatest Hits / Platinum reprints often share a serial with the
    // original but not the executable, and engines care (OpenRAC builds per executable).
    std::string rel = boot;
    const auto colon = rel.find(':');
    if (colon != std::string::npos) rel = rel.substr(colon + 1);
    if (auto elf = find(image, rel)) {
        std::vector<uint8_t> bytes;
        if (read_file(image, *elf, &bytes)) {
            out->elf_crc32 = uint32_t(crc32(0L, bytes.data(), uInt(bytes.size())));
        }
    }
    return true;
}

bool convert_to_iso(Image& image, const std::string& out_path,
                    const std::function<bool(uint64_t, uint64_t)>& progress, std::string* error) {
    std::string dummy;
    if (error == nullptr) error = &dummy;
    const std::string part = out_path + ".part";
    std::FILE* out = std::fopen(part.c_str(), "wb");
    if (out == nullptr) {
        *error = "cannot create output file";
        return false;
    }
    constexpr uint32_t kChunk = 512;  // 1 MiB per read
    std::vector<uint8_t> buf(size_t(kChunk) * kSectorSize);
    const uint64_t total = image.sector_count();
    bool ok = true;
    for (uint64_t lba = 0; lba < total; lba += kChunk) {
        const uint32_t n = uint32_t(std::min<uint64_t>(kChunk, total - lba));
        if (!image.read(lba, n, buf.data())) {
            *error = "read error at sector " + std::to_string(lba);
            ok = false;
            break;
        }
        if (std::fwrite(buf.data(), kSectorSize, n, out) != n) {
            *error = "write error (storage full?)";
            ok = false;
            break;
        }
        if (progress && (lba / kChunk) % 8 == 0 && !progress(lba + n, total)) {
            *error = "cancelled";
            ok = false;
            break;
        }
    }
    if (std::fclose(out) != 0 && ok) {
        *error = "write error on close";
        ok = false;
    }
    if (!ok) {
        std::remove(part.c_str());
        return false;
    }
    if (progress) progress(total, total);
    if (std::rename(part.c_str(), out_path.c_str()) != 0) {
        *error = "cannot rename output";
        std::remove(part.c_str());
        return false;
    }
    return true;
}

std::string to_json(const Identity& id) {
    auto esc = [](const std::string& s) {
        std::string o;
        for (char c : s) {
            if (c == '"' || c == '\\') o += '\\';
            if (static_cast<unsigned char>(c) < 0x20) continue;
            o += c;
        }
        return o;
    };
    char crc[16];
    std::snprintf(crc, sizeof(crc), "%08x", id.elf_crc32);
    std::ostringstream o;
    o << "{\"format\":\"" << format_name(id.format) << "\",\"ps2\":" << (id.is_ps2 ? "true" : "false")
      << ",\"serial\":\"" << esc(id.serial) << "\",\"boot\":\"" << esc(id.boot_file)
      << "\",\"volume\":\"" << esc(id.volume_id) << "\",\"version\":\"" << esc(id.disc_version)
      << "\",\"vmode\":\"" << esc(id.video_mode) << "\",\"elfCrc32\":\"" << crc
      << "\",\"sectors\":" << id.sectors << ",\"fileSize\":" << id.file_size << "}";
    return o.str();
}

}  // namespace bolt::disc

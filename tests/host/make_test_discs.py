#!/usr/bin/env python3
"""Builds tiny synthetic PS2-like disc images to test Bolt's disc reader on a desktop.

Writes, into the folder given as argument:
  test.iso   ISO9660 with SYSTEM.CNF (BOOT2 = cdrom0:\\SCUS_971.99;1), the ELF, and DATA/LEVEL.DGO
  test.bin   the same, as raw 2352-byte Mode 2 Form 1 sectors
  test.cue   cue sheet pointing at test.bin
  test.cso   the same, as CISO v1 (raw deflate, 2048-byte blocks)
  ps1.iso    a PS1-style disc (BOOT = ..., no BOOT2)
Prints the expected CRC32 of the ELF for the test to compare.
"""
import struct
import sys
import zlib
from pathlib import Path

SECTOR = 2048


def both16(v):
    return struct.pack("<H", v) + struct.pack(">H", v)


def both32(v):
    return struct.pack("<I", v) + struct.pack(">I", v)


def dir_record(name: bytes, lba: int, size: int, is_dir: bool) -> bytes:
    name_len = len(name)
    rec_len = 33 + name_len + (1 if name_len % 2 == 0 else 0)
    rec = bytearray(rec_len)
    rec[0] = rec_len
    rec[2:10] = both32(lba)
    rec[10:18] = both32(size)
    rec[25] = 0x02 if is_dir else 0x00
    rec[28:32] = both16(1)
    rec[32] = name_len
    rec[33:33 + name_len] = name
    return bytes(rec)


def build_iso(boot_key: str, elf_name: str, elf: bytes) -> bytes:
    cnf = f"{boot_key} = cdrom0:\\{elf_name};1\r\nVER = 1.01\r\nVMODE = NTSC\r\n".encode()
    level = b"DGO!" + bytes(range(256)) * 20

    # Layout (in sectors): 16 PVD, 17 terminator, 18 root dir, 19 DATA dir, 20.. files
    root_lba, data_lba = 18, 19
    files = []
    nxt = 20

    def place(blob):
        nonlocal nxt
        lba = nxt
        nxt += (len(blob) + SECTOR - 1) // SECTOR
        return lba

    cnf_lba = place(cnf)
    elf_lba = place(elf)
    lvl_lba = place(level)
    total = nxt

    root = bytearray()
    root += dir_record(b"\x00", root_lba, SECTOR, True)
    root += dir_record(b"\x01", root_lba, SECTOR, True)
    root += dir_record(b"DATA", data_lba, SECTOR, True)
    root += dir_record(f"{elf_name};1".encode(), elf_lba, len(elf), False)
    root += dir_record(b"SYSTEM.CNF;1", cnf_lba, len(cnf), False)
    root = root.ljust(SECTOR, b"\x00")

    data = bytearray()
    data += dir_record(b"\x00", data_lba, SECTOR, True)
    data += dir_record(b"\x01", root_lba, SECTOR, True)
    data += dir_record(b"LEVEL.DGO;1", lvl_lba, len(level), False)
    data = data.ljust(SECTOR, b"\x00")

    pvd = bytearray(SECTOR)
    pvd[0] = 1
    pvd[1:6] = b"CD001"
    pvd[6] = 1
    pvd[8:40] = b"PLAYSTATION".ljust(32)
    pvd[40:72] = b"BOLT_TEST_DISC".ljust(32)
    pvd[80:88] = both32(total)
    pvd[128:132] = both16(SECTOR)
    pvd[156:156 + 34] = dir_record(b"\x00", root_lba, SECTOR, True)

    term = bytearray(SECTOR)
    term[0] = 255
    term[1:6] = b"CD001"
    term[6] = 1

    img = bytearray(SECTOR * total)
    img[16 * SECTOR:17 * SECTOR] = pvd
    img[17 * SECTOR:18 * SECTOR] = term
    img[root_lba * SECTOR:(root_lba + 1) * SECTOR] = root
    img[data_lba * SECTOR:(data_lba + 1) * SECTOR] = data
    for lba, blob in ((cnf_lba, cnf), (elf_lba, elf), (lvl_lba, level)):
        img[lba * SECTOR:lba * SECTOR + len(blob)] = blob
    return bytes(img)


def to_bin(iso: bytes) -> bytes:
    out = bytearray()
    sync = b"\x00" + b"\xff" * 10 + b"\x00"
    for i in range(len(iso) // SECTOR):
        raw = bytearray(2352)
        raw[0:12] = sync
        raw[12:15] = bytes([0, 2, 0])  # fake MSF
        raw[15] = 2                   # Mode 2
        raw[16:24] = bytes([0, 0, 8, 0, 0, 0, 8, 0])  # subheader: form 1
        raw[24:24 + SECTOR] = iso[i * SECTOR:(i + 1) * SECTOR]
        out += raw
    return bytes(out)


def to_cso(iso: bytes) -> bytes:
    block = SECTOR
    blocks = len(iso) // block
    header = b"CISO" + struct.pack("<IQIBBH", 24, len(iso), block, 1, 0, 0)
    index_size = 4 * (blocks + 1)
    pos = len(header) + index_size
    index, body = [], bytearray()
    for i in range(blocks):
        plain = iso[i * block:(i + 1) * block]
        c = zlib.compressobj(9, zlib.DEFLATED, -15)
        comp = c.compress(plain) + c.flush()
        if len(comp) >= block:
            index.append((pos + len(body)) | 0x80000000)
            body += plain
        else:
            index.append(pos + len(body))
            body += comp
    index.append(pos + len(body))
    return header + struct.pack(f"<{blocks + 1}I", *index) + bytes(body)


def main():
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    elf = b"\x7fELF" + bytes((i * 7) & 0xFF for i in range(5000))
    iso = build_iso("BOOT2", "SCUS_971.99", elf)
    (out / "test.iso").write_bytes(iso)
    (out / "test.bin").write_bytes(to_bin(iso))
    (out / "test.cue").write_text('FILE "test.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n')
    (out / "test.cso").write_bytes(to_cso(iso))
    (out / "ps1.iso").write_bytes(build_iso("BOOT", "SLUS_005.94", elf))
    print(f"{zlib.crc32(elf):08x}")


if __name__ == "__main__":
    main()

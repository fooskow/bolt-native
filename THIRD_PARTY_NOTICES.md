# Third-party notices

Bolt Native builds on these projects. Each keeps its own license; none of them, and nothing in this
repository, includes game code or assets.

| Project | Use in Bolt | License |
|---|---|---|
| [OpenGOAL](https://github.com/open-goal/jak-project) | Jak and Daxter engine | ISC |
| [Ottsel](https://github.com/chrissotraidis/ottsel) | OpenGOAL OpenGL ES renderer and ARM64 work (patch) | ISC |
| [jak-project-switch](https://github.com/fildicio/jak-project-switch) | two ARM64 emitter fixes, ported in `engines/opengoal/apply_bolt_hooks.py` | ISC |
| [OpenRAC](https://github.com/OpenRAC/OpenRAC) | Ratchet & Clank engines, setup bundle, mod SDK | GPL-3.0-or-later (port, launcher), per-game decomp licenses (GPL-3.0 / MIT), MIT (SDK) |
| [TwinPocket](https://github.com/GU12LHERME/TwinPocket) (TwinsanityEvolved, NativeEE) | Crash Twinsanity engine | MIT (see upstream LICENSE); FFmpeg LGPL-2.1 (static, upstream recipe) |
| [SafeHouse](https://github.com/FridiNaTor1/SafeHouse) (ProjectCane) | Sly Cooper 1-3: launcher program, installer, games, Java layer | see upstream THIRD_PARTY_NOTICES.md (shipped in assets/safehouse-licenses); no top-level license file upstream |
| [sly3-decomp](https://github.com/OpenThievius/sly3-decomp) (OpenThievius) | Sly 3 Europe: the pairing of the USA and PAL executables' functions (`config/eu/map.tsv`, addresses only), from which `engines/safehouse/sly3_regionmap_pal.inc` is derived | AGPL-3.0-or-later |
| [sdl2-compat](https://github.com/libsdl-org/sdl2-compat) | SDL2 API over SDL3 for TwinPocket and SafeHouse | Zlib |
| [FFmpeg](https://ffmpeg.org) | Sly movies (shared libs, SafeHouse recipe), Twinsanity videos (static, TwinPocket recipe) | LGPL-2.1-or-later |
| [FAudio](https://github.com/FNA-XNA/FAudio) | Sly audio | Zlib |
| [SDL](https://github.com/libsdl-org/SDL) | windowing, input, audio; Java glue | Zlib |
| [libadrenotools](https://github.com/bylaws/libadrenotools) | custom Adreno Vulkan drivers | BSD-2-Clause |
| [libchdr](https://github.com/rtissera/libchdr) | CHD disc images | BSD-3-Clause |
| zlib (Android NDK) | CSO decompression, CRC32 | Zlib |
| AndroidX, Jetpack Compose, Kotlin coroutines | app | Apache-2.0 |

Bolt's own code is GPL-3.0-or-later; `app/src/main/cpp/include/bolt/*` and
`engines/openrac/mods/bolt-companion` are MIT so engines under other licenses can include them.

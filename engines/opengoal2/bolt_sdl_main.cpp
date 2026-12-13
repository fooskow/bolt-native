// Bolt Native: SDLActivity's entry point for OpenGOAL's gk (built as libbolt-og*-gk.so).
//
// OpenGOAL's main() is compiled as bolt_og_main (renamed with a C++ define it would be mangled and
// SDLActivity could not find "SDL_main"). Before running it, gk's stdout and stderr go to
// <project>/log/gk-console.txt: everything gk prints before its own log file exists (CPU checks,
// project path, early exits) is otherwise lost on Android, and Bolt's crash report reads this file.
#include <cerrno>
#include <cstdio>
#include <cstring>
#include <string>
#include <sys/stat.h>
#include <unistd.h>

int bolt_og_main(int argc, char** argv);

extern "C" __attribute__((visibility("default"), used)) int SDL_main(int argc, char* argv[]) {
  for (int i = 1; i + 1 < argc; i++) {
    if (std::strcmp(argv[i], "--proj-path") == 0) {
      std::string dir = std::string(argv[i + 1]) + "/log";
      mkdir(dir.c_str(), 0755);
      std::string path = dir + "/gk-console.txt";
      if (std::freopen(path.c_str(), "w", stdout)) {
        dup2(fileno(stdout), fileno(stderr));
        setvbuf(stdout, nullptr, _IOLBF, 0);
        setvbuf(stderr, nullptr, _IONBF, 0);
      }
      break;
    }
  }
  std::printf("[bolt] gk starting (%d args)\n", argc);
  for (int i = 0; i < argc; i++) std::printf("[bolt]   argv[%d] = %s\n", i, argv[i]);
  const int code = bolt_og_main(argc, argv);
  std::printf("[bolt] gk main returned %d\n", code);
  std::fflush(stdout);
  return code;
}

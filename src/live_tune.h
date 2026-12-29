// Change settings while the game runs: write `name=value` lines (cvar names) to
// files/live.txt on the device and they are applied within a second. For testing, so that
// trying a renderer setting does not need a restart. Settings that are only read at start
// still need one.

#pragma once

#if defined(__ANDROID__)

#include <dlfcn.h>

#include <chrono>
#include <cstdlib>
#include <fstream>
#include <functional>
#include <sstream>
#include <string>
#include <thread>

#include <rex/cvar.h>
#include <rex/logging.h>
#include <rex/ppc/vmx_fp.h>

#include "companion.h"
#include "trace.h"

namespace xiii {

// In the running app's own files folder, so that a test app does not follow the normal one's settings.
// RuntimeActivity sets the variable.
inline std::string AppFile(const char* name) {
  const char* folder = std::getenv("REX_ANDROID_APP_DIR");
  return std::string(folder ? folder : "/sdcard/Android/data/io.github.xiiidroid/files/") + name;
}

// reload_present applies changed present_* and movie sharpness settings.
inline void StartLiveTuning(std::function<void()> reload_present) {
#if defined(XIII_TRACE)
  StartTrace();
#endif
  std::thread([reload_present = std::move(reload_present)] {
    const std::string path = AppFile("live.txt");
    std::string applied;
    std::string dumped;  // the last trace_dump value acted on
    std::string snapshot;  // the last memory_snapshot value acted on
    for (;;) {
      std::this_thread::sleep_for(std::chrono::seconds(1));
      std::ifstream file(path);
      if (!file) continue;
      std::stringstream text;
      text << file.rdbuf();
      if (text.str() == applied) continue;
      applied = text.str();
      std::string line;
      while (std::getline(text, line)) {
        if (!line.empty() && line.back() == '\r') line.pop_back();
        const size_t equals = line.find('=');
        if (equals == std::string::npos) continue;
        const std::string name = line.substr(0, equals), value = line.substr(equals + 1);
        bool ok = true;
        if (name == "vmx_dot_console_rounding") {  // not a cvar: it is read on every dot product
          rex::ppc::vmx_dot_console_rounding = value != "false";
#if defined(__ANDROID__)
        } else if (name == "swap_post_effect") {  // the cvar is only read at the start
          void* gpu = dlopen("librexgpu-xenos.so", RTLD_NOW | RTLD_NOLOAD);
          auto set = gpu ? reinterpret_cast<int32_t (*)(int32_t)>(dlsym(gpu, "lr_set_post_effect")) : nullptr;
          ok = set && set(value == "fxaa_extreme" ? 2 : value == "fxaa" ? 1 : 0);
#endif
        } else if (name == "memory_snapshot") {  // a new value writes one
          if (value != snapshot) DumpGameMemory(value);
          snapshot = value;
#if defined(XIII_TRACE)
        } else if (name == "trace_dump") {  // a new value writes the trace
          if (value != dumped) DumpTrace();
          dumped = value;
#endif
        } else {
          ok = rex::cvar::SetFlagByName(name, value);
          if (ok && (name.rfind("present_", 0) == 0 || name == "ffxiii_movie_sharpness_reduction")) {
            reload_present();
          }
        }
        REXLOG_WARN("live setting {}={} {}", name, value, ok ? "applied" : "refused");
      }
    }
  }).detach();
}

}  // namespace xiii

#endif

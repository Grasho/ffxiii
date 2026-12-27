// Records which parts of the recompiled code run, sample by sample, to find why the game
// leaves something out. Only in a build made with XIII_TRACE (see CMakeLists.txt).

#pragma once

#if defined(__ANDROID__) && defined(XIII_TRACE)

namespace xiii {

// Starts sampling, one sample per frame. The last minute is kept.
void StartTrace();

// Writes the kept samples to files/trace.bin (read with tools/read_trace.py).
void DumpTrace();

}  // namespace xiii

#endif

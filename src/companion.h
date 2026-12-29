// The second screen's view of the running game (companion.cpp).

#pragma once

#include <cstdint>
#include <string>

namespace xiii {

// Tells the companion where the game's memory is. Until then it reports nothing.
void SetCompanionMemory(uint8_t* base);

// Writes the game's memory to dumps/<label>.gmem in the app's files folder, to find out where a
// value lives: records of address and size (both big-endian, 32 bits), then the bytes.
void DumpGameMemory(const std::string& label);

}  // namespace xiii

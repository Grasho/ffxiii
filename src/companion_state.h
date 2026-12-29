// What the second screen shows, as the lines CompanionState.java reads (companion_state.cpp).

#pragma once

#include <cstddef>
#include <cstdint>
#include <functional>
#include <string>

namespace xiii {

// Copies from an address of the game; false when there is nothing.
using CompanionRead = std::function<bool(uint32_t address, void* out, size_t size)>;

// Empty while there is nothing to tell. Not for two threads at once.
std::string CompanionStateText(const CompanionRead& read);

}  // namespace xiii

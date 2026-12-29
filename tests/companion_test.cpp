// Prints what the second screen would show for snapshots of the game's memory (DumpGameMemory):
//   cl /std:c++20 /EHsc /O2 /Isrc tests/companion_test.cpp src/companion_state.cpp
//   companion_test a.gmem ... [address=value ...]
// The words given in hex replace those of every snapshot, to see what has not been played yet.
// The snapshots hold the game's data, so they stay on the developer's PC.

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <map>
#include <vector>

#include "companion_state.h"

int main(int count, char** files) {
  std::map<uint32_t, uint32_t> words;
  for (int i = 1; i < count; ++i) {
    unsigned address, value;
    if (std::sscanf(files[i], "%x=%x", &address, &value) == 2) words[address] = value;
  }
  for (int i = 1; i < count; ++i) {
    if (std::strchr(files[i], '=')) continue;
    std::FILE* file = std::fopen(files[i], "rb");
    if (!file) return 1;
    std::map<uint32_t, std::vector<uint8_t>> blocks;
    uint8_t head[8];
    while (std::fread(head, 8, 1, file) == 1) {
      const auto word = [&](int at) {
        return uint32_t(head[at]) << 24 | uint32_t(head[at + 1]) << 16 | uint32_t(head[at + 2]) << 8 | head[at + 3];
      };
      auto& block = blocks[word(0)];
      block.resize(word(4));
      if (std::fread(block.data(), block.size(), 1, file) != 1) return 1;
    }
    std::fclose(file);
    for (auto& [start, block] : blocks) {
      for (const auto& [address, value] : words) {
        for (uint32_t k = 0; k < 4; ++k) {
          if (address + k - start < block.size()) block[address + k - start] = uint8_t(value >> (24 - 8 * k));
        }
      }
    }
    const std::string state = xiii::CompanionStateText([&](uint32_t address, void* out, size_t size) {
      for (auto* to = static_cast<uint8_t*>(out); size;) {
        auto block = blocks.upper_bound(address);
        if (block == blocks.begin()) return false;
        --block;
        const size_t offset = address - block->first;
        if (offset >= block->second.size()) return false;
        const size_t part = std::min(size, block->second.size() - offset);
        std::memcpy(to, block->second.data() + offset, part);
        to += part;
        address += uint32_t(part);
        size -= part;
      }
      return true;
    });
    std::printf("== %s\n%s", files[i], state.c_str());
  }
}

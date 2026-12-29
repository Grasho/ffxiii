// Prepares the shader storage from the player's disc files (shader_seed.cpp).

#pragma once

#include <cstddef>
#include <cstdint>
#include <filesystem>

namespace xiii {

// Before the SDK opens its shader storage. image: the loaded executable.
void SeedShaderStorage(const std::filesystem::path& game, const std::filesystem::path& cache,
                       uint32_t title_id, const uint8_t* image, size_t image_size);

}  // namespace xiii

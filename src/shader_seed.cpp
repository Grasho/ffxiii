// Fills the shader storage before the first start, from the player's own disc files.
//
// Without it the renderer meets each of the game's shaders during play and holds the picture while
// the driver builds it: in the opening, 81 of 577 frames in ten seconds. With the shaders in the
// storage, the SDK builds them in the background behind the first movies and the title screen.
//
// shader_list.dat (tools/shader_list.py) holds no shaders, only where they are. Every shader is
// checked against its hash, so other or damaged files leave the storage as it was.
//
// The idea, preparing shaders found on the disc, comes from ff13-lr-recomp (GPL-3.0, Lazaer-YZY),
// tools/lr_shader_scan.py and its shader seeding. Rewritten for this game.

#include "shader_seed.h"

#include <dlfcn.h>

#include <chrono>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <iterator>
#include <string>
#include <system_error>
#include <unordered_set>
#include <vector>

#define XXH_INLINE_ALL
#include <xxhash.h>

#include <rex/cvar.h>
#include <rex/logging.h>

REXCVAR_DEFINE_BOOL(ffxiii_prepare_shaders, true, "Game",
                    "Prepare the game's shaders at the start instead of when they are first drawn");

// The list, as data in this library.
__asm__(
    ".section .rodata\n"
    ".balign 8\n"
    "xiii_shader_list:\n"
    ".incbin \"" XIII_SHADER_LIST "\"\n"
    "xiii_shader_list_end:\n"
    ".previous\n");
extern "C" const uint8_t xiii_shader_list[] __attribute__((visibility("hidden")));
extern "C" const uint8_t xiii_shader_list_end[] __attribute__((visibility("hidden")));

namespace xiii {
namespace {

namespace fs = std::filesystem;
using Bytes = std::vector<uint8_t>;

constexpr uint16_t kSystemArchive = 0xFFFE, kImage = 0xFFFF;
constexpr size_t kStateHeader = 12, kStateSize = 68;
constexpr uint32_t kPixel = 1u << 31;
// The SDK's storage header: 'XESH' and its version.
constexpr uint8_t kStorageHeader[] = {0x58, 0x45, 0x53, 0x48, 0x20, 0x20, 0x12, 0x19};
constexpr size_t kEntryHeader = 12;  // hash, word count and type

struct Reader {
  const uint8_t* at;
  template <typename T>
  T Next() {
    T value;
    std::memcpy(&value, at, sizeof(value));
    at += sizeof(value);
    return value;
  }
};

template <typename T>
void Add(Bytes& out, const T& value) {
  const auto* bytes = reinterpret_cast<const uint8_t*>(&value);
  out.insert(out.end(), bytes, bytes + sizeof(value));
}

Bytes ReadWhole(const fs::path& path) {
  std::ifstream file(path, std::ios::binary);
  return Bytes(std::istreambuf_iterator<char>(file), {});
}

// Through a second file: an interrupted write never leaves half a storage.
bool WriteWhole(const fs::path& path, const uint8_t* data, size_t size) {
  fs::path part = path;
  part += ".part";
  std::error_code error;
  {
    std::ofstream file(part, std::ios::binary | std::ios::trunc);
    file.write(reinterpret_cast<const char*>(data), std::streamsize(size));
    file.close();
    if (!file) {
      fs::remove(part, error);
      return false;
    }
  }
  fs::rename(part, path, error);
  return !error;
}

// Android's own zlib. Loaded by name so that building on the device needs no extra library.
using Uncompress = int (*)(uint8_t*, unsigned long*, const uint8_t*, unsigned long);
Uncompress FindUncompress() {
  void* library = dlopen("libz.so", RTLD_NOW);
  return library ? reinterpret_cast<Uncompress>(dlsym(library, "uncompress")) : nullptr;
}

fs::path ArchivePath(const fs::path& game, uint16_t source) {
  if (source == kSystemArchive) return game / "white_data" / "sys" / "white_imgu.x360.bin";
  char name[40];
  std::snprintf(name, sizeof(name), "white_z%03uu_img.x360.bin", unsigned(source));
  return game / "white_data" / "zone" / name;
}

}  // namespace

void SeedShaderStorage(const fs::path& game, const fs::path& cache, uint32_t title_id,
                       const uint8_t* image, size_t image_size) {
  if (!REXCVAR_GET(ffxiii_prepare_shaders) || cache.empty()) return;
  const auto start = std::chrono::steady_clock::now();

  const fs::path folder = cache / "shaders" / "shareable";
  std::error_code error;
  fs::create_directories(folder, error);
  char title[16];
  std::snprintf(title, sizeof(title), "%08X", title_id);
  const fs::path storage_path = folder / (std::string(title) + ".xsh");

  // Keep what the storage has, up to a damaged entry.
  Bytes storage = ReadWhole(storage_path);
  std::unordered_set<uint64_t> known;
  size_t valid = sizeof(kStorageHeader);
  if (storage.size() < valid || std::memcmp(storage.data(), kStorageHeader, valid) != 0) {
    storage.assign(kStorageHeader, kStorageHeader + valid);
  }
  while (storage.size() - valid >= kEntryHeader) {
    Reader entry{storage.data() + valid};
    const auto hash = entry.Next<uint64_t>();
    const size_t size = size_t(entry.Next<uint32_t>() & ~kPixel) * 4;
    if (size > storage.size() - valid - kEntryHeader || XXH3_64bits(entry.at, size) != hash) break;
    known.insert(hash);
    valid += kEntryHeader + size;
  }
  storage.resize(valid);

  Reader list{xiii_shader_list};
  if (list.Next<uint32_t>() != 0x314C5358) return;  // 'XSL1'
  const auto file_count = list.Next<uint32_t>();
  const size_t states_size = kStateHeader + size_t(list.Next<uint32_t>()) * kStateSize;
  const uint8_t* const states = list.at;
  list.at += states_size;

  const Uncompress uncompress = FindUncompress();
  Bytes meta, packed, data, code;
  uint32_t meta_count = 0, added = 0, failed = 0;
  std::ifstream archive;
  uint32_t open_source = UINT32_MAX;
  for (uint32_t i = 0; i < file_count; ++i) {
    const auto source = list.Next<uint16_t>();
    const auto shader_count = list.Next<uint16_t>();
    const auto sector = list.Next<uint32_t>();
    const auto size = list.Next<uint32_t>();
    const auto packed_size = list.Next<uint32_t>();
    bool loaded = false;  // the file is read when its first missing shader comes up
    const uint8_t* from = nullptr;
    size_t from_size = 0;
    for (uint32_t s = 0; s < shader_count; ++s) {
      const auto hash = list.Next<uint64_t>();
      const auto offset = list.Next<uint32_t>();
      const auto type_words = list.Next<uint32_t>();
      const auto word3 = list.Next<uint32_t>();
      const auto patch_count = list.Next<uint32_t>();
      Reader patches{list.at};
      list.at += size_t(patch_count) * 8;
      if (type_words & kPixel) {
        Add(meta, hash);
        Add(meta, word3);
        ++meta_count;
      }
      if (known.count(hash)) continue;
      if (!loaded) {
        loaded = true;
        if (source == kImage) {
          from = image;
          from_size = image_size;
        } else {
          if (open_source != source) {
            archive = std::ifstream(ArchivePath(game, source), std::ios::binary);
            open_source = source;
          }
          packed.resize(packed_size);
          archive.clear();
          archive.seekg(std::streamoff(sector) * 2048);
          if (archive.read(reinterpret_cast<char*>(packed.data()), packed_size)) {
            unsigned long unpacked = size;
            data.resize(size);
            if (packed_size == size) {
              data.swap(packed);
              from = data.data();
            } else if (uncompress &&
                       uncompress(data.data(), &unpacked, packed.data(), packed_size) == 0 &&
                       unpacked == size) {
              from = data.data();
            }
            from_size = size;
          }
        }
      }
      const size_t code_size = size_t(type_words & ~kPixel) * 4;
      if (!from || offset > from_size || code_size > from_size - offset) {
        ++failed;
        continue;
      }
      code.assign(from + offset, from + offset + code_size);
      for (uint32_t p = 0; p < patch_count; ++p) {
        const auto index = patches.Next<uint32_t>();
        const uint32_t value = __builtin_bswap32(patches.Next<uint32_t>());
        if (size_t(index) * 4 < code_size) std::memcpy(code.data() + index * 4, &value, 4);
      }
      if (XXH3_64bits(code.data(), code_size) != hash) {
        ++failed;
        continue;
      }
      Add(storage, hash);
      Add(storage, type_words);
      storage.insert(storage.end(), code.begin(), code.end());
      ++added;
    }
  }

  bool written = !added || WriteWhole(storage_path, storage.data(), storage.size());
  Bytes meta_file;
  Add(meta_file, uint32_t(0x4D504558));  // 'XEPM'
  Add(meta_file, meta_count);
  meta_file.insert(meta_file.end(), meta.begin(), meta.end());
  written &= WriteWhole(folder / (std::string(title) + ".psmeta"), meta_file.data(),
                        meta_file.size());
  // The states these shaders are drawn in: the order to prepare them and the vertex variants.
  written &= WriteWhole(folder / (std::string(title) + ".fbo.vk.seed"), states, states_size);

  const auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                      std::chrono::steady_clock::now() - start).count();
  REXLOG_WARN("shaders from the disc files: {} added, {} there before, {} not readable, {} ms{}",
              added, known.size(), failed, ms, written ? "" : ", NOT written");
}

}  // namespace xiii

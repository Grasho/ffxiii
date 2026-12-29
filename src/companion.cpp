// What the second screen shows, read from the game's memory while it runs. The Java side
// (SecondScreen, CompanionState) asks about ten times a second, on a thread of its own as far as
// the game is concerned: nothing here takes a lock of the game or of the runtime, and nothing is
// written to the game's memory.
//
// The way to read without faulting (process_vm_readv on our own process) and the snapshots are
// adapted from ff13-lr-recomp's src/lr_companion.inc (GPL-3.0). The addresses are FFXIII's own.

#include "companion.h"

#include <jni.h>
#include <sys/uio.h>
#include <unistd.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <cctype>
#include <cstdio>
#include <cstdlib>
#include <filesystem>
#include <functional>
#include <map>
#include <optional>
#include <string>
#include <vector>

#include <rex/logging.h>
#include <rex/system/kernel_state.h>
#include <rex/system/xmemory.h>

namespace xiii {
namespace {

std::atomic<uint8_t*> g_base{nullptr};

// The kernel copies what is mapped and refuses the rest, so a pointer that went stale between two
// reads cannot crash the game.
bool Copy(uint32_t address, void* out, size_t size) {
  uint8_t* base = g_base.load(std::memory_order_acquire);
  if (!base || address < 0x10000 || uint64_t(address) + size > 0x100000000ull) return false;
  iovec local{out, size};
  iovec remote{base + address, size};
  return process_vm_readv(getpid(), &local, 1, &remote, 1, 0) == ssize_t(size);
}

std::optional<uint32_t> U32(uint32_t address) {
  uint32_t raw;
  if (!Copy(address, &raw, sizeof(raw))) return std::nullopt;
  return __builtin_bswap32(raw);
}

// The game's party data: *kSave. Four parties of kPartySize bytes, one of them in use.
constexpr uint32_t kSave = 0x82BF9CC0;
constexpr uint32_t kPartyInUse = 0xBC0;
constexpr uint32_t kParties = 0x3C, kPartySize = 508, kPartyCount = 4;
// In a party: the members' ids, how many there are, then the paradigm deck.
constexpr uint32_t kMembers = 0x44, kMemberCount = 0x59;
constexpr uint32_t kDeck = 0x7C, kParadigmSize = 48, kParadigms = 6;

// By the game's own number, from its table of role names at 0x82A659AC.
constexpr std::array<const char*, 6> kRoles{"SEN", "COM", "RAV", "SYN", "SAB", "MED"};

// The names go by the roles alone, whoever has them: the roles' numbers in rising order.
const std::map<std::string, const char*, std::less<>> kParadigmNames{
    {"0", "Sentinel"},
    {"1", "Commando"},
    {"2", "Ravager"},
    {"3", "Synergist"},
    {"4", "Saboteur"},
    {"5", "Medic"},
    {"00", "Twin Shields"},
    {"01", "Misdirection"},
    {"02", "Arcane Defense"},
    {"03", "Building Block"},
    {"04", "Stumbling Block"},
    {"05", "Lifeguard"},
    {"11", "Double Trouble"},
    {"12", "Slash & Burn"},
    {"13", "Supersoldier"},
    {"14", "Divide & Conquer"},
    {"15", "War & Peace"},
    {"22", "Dualcasting"},
    {"23", "Archmage"},
    {"24", "Undermine"},
    {"25", "Yin & Yang"},
    {"33", "Rally"},
    {"34", "Tide Turner"},
    {"35", "Symbiosis"},
    {"44", "Havoc"},
    {"45", "Sap & Salve"},
    {"55", "Double Dose"},
    {"000", "Tortoise"},
    {"001", "Guarded Assault"},
    {"002", "Patient Probing"},
    {"003", "Conservation"},
    {"004", "Overcaution"},
    {"005", "Consolidation"},
    {"011", "Offensive Screen"},
    {"012", "Delta Attack"},
    {"013", "Strategic Warfare"},
    {"014", "Dirty Fighting"},
    {"015", "Solidarity"},
    {"022", "Mystic Tower"},
    {"023", "Riot Shield"},
    {"024", "Matador"},
    {"025", "Entourage"},
    {"033", "Prudent Planning"},
    {"034", "Premeditation"},
    {"035", "Protection"},
    {"044", "Countermeasure"},
    {"045", "Attrition"},
    {"055", "Combat Clinic"},
    {"111", "Cerberus"},
    {"112", "Aggression"},
    {"113", "Strike Team"},
    {"114", "Devastation"},
    {"115", "Tireless Charge"},
    {"122", "Relentless Assault"},
    {"123", "Decimation"},
    {"124", "Ruthless"},
    {"125", "Diversity"},
    {"133", "All for One"},
    {"134", "Bully"},
    {"135", "Hero's Charge"},
    {"144", "Exploitation"},
    {"145", "Scouting Party"},
    {"155", "Discretion"},
    {"222", "Tri-disaster"},
    {"223", "Malevolence"},
    {"224", "Smart Bomb"},
    {"225", "Thaumaturgy"},
    {"233", "Supernatural"},
    {"234", "Guerilla"},
    {"235", "Coordination"},
    {"244", "Assassination"},
    {"245", "Variety"},
    {"255", "Perpetual Magic"},
    {"333", "Rapid Growth"},
    {"334", "Superiority"},
    {"335", "Recuperation"},
    {"344", "Espionage"},
    {"345", "Evened Odds"},
    {"355", "Convalescence"},
    {"444", "Infiltration"},
    {"445", "Safe Subversion"},
    {"455", "Perseverance"},
    {"555", "Salvation"},
};

// The battle's own window with the paradigms in it; null outside battle.
constexpr uint32_t kBattleWindow = 0x82C01CB8;
constexpr uint32_t kActiveParadigm = 0xDBC;

void AddParadigms(std::string& out, int32_t active) {
  const auto save = U32(kSave);
  if (!save) return;
  const auto in_use = U32(*save + kPartyInUse);
  if (!in_use || *in_use >= kPartyCount) return;
  const uint32_t party = *save + kParties + kPartySize * *in_use;
  int8_t members;
  if (!Copy(party + kMemberCount, &members, 1) || members < 1 || members > 3) return;
  std::string deck;
  for (uint32_t i = 0; i < kParadigms; ++i) {
    std::string roles, key;
    for (int32_t slot = 0; slot < members; ++slot) {
      const auto role = U32(party + kDeck + kParadigmSize * i + 4 + 4 * slot);
      if (!role) return;
      if (*role >= kRoles.size()) {
        roles.clear();
        break;  // An empty place in the deck.
      }
      if (slot) roles += ',';
      roles += kRoles[*role];
      key += char('0' + *role);
    }
    if (roles.empty()) continue;
    std::sort(key.begin(), key.end());
    const auto name = kParadigmNames.find(key);
    deck += "paradigm\t" + std::to_string(i) + '\t' + (name == kParadigmNames.end() ? "" : name->second) + '\t' +
            roles + (int32_t(i) == active ? "\t1\n" : "\t0\n");
  }
  out += deck;
}

std::string State() {
  // No party yet: the title screen.
  std::string deck;
  const auto window = U32(kBattleWindow);
  const bool battle = window && *window;
  const auto active = battle ? U32(*window + kActiveParadigm) : std::nullopt;
  AddParadigms(deck, active ? int32_t(*active) : -1);
  if (deck.empty()) return deck;
  return (battle ? "mode\tbattle\n" : "mode\tfield\n") + deck;
}

}  // namespace

void SetCompanionMemory(uint8_t* base) { g_base.store(base, std::memory_order_release); }

void DumpGameMemory(const std::string& label) {
  auto* kernel_state = REX_KERNEL_STATE();
  auto* memory = kernel_state ? kernel_state->memory() : nullptr;
  uint8_t* base = g_base.load(std::memory_order_acquire);
  const char* folder = std::getenv("REX_ANDROID_APP_DIR");
  if (!memory || !base || !folder) return;
  std::string name;
  for (char c : label) {
    if (std::isalnum(uint8_t(c)) || c == '_' || c == '-') name += c;
  }
  if (name.empty()) return;
  std::error_code error;
  std::filesystem::create_directories(std::string(folder) + "dumps", error);
  const std::string path = std::string(folder) + "dumps/" + name + ".gmem";
  FILE* file = std::fopen((path + ".part").c_str(), "wb");
  if (!file) {
    REXLOG_WARN("memory snapshot: cannot write {}", path);
    return;
  }
  std::vector<uint8_t> block(1 << 20);
  uint64_t total = 0;
  bool complete = true;
  // 0xC0000000 and up show the same physical memory as 0xA0000000 again.
  for (uint64_t at = 0x10000; at < 0xC0000000ull;) {
    auto* heap = memory->LookupHeap(uint32_t(at));
    rex::memory::HeapAllocationInfo info{};
    if (!heap || !heap->QueryRegionInfo(uint32_t(at), &info) || !info.region_size) {
      at = (at + 0x10000) & ~0xFFFFull;
      continue;
    }
    const uint64_t end = std::max<uint64_t>(uint64_t(info.base_address) + info.region_size, at + 0x1000);
    if (info.state & rex::memory::kMemoryAllocationCommit) {
      for (uint64_t from = at; from < end; from += block.size()) {
        const uint32_t size = uint32_t(std::min<uint64_t>(block.size(), end - from));
        if (!Copy(uint32_t(from), block.data(), size)) continue;
        const uint32_t header[2] = {__builtin_bswap32(uint32_t(from)), __builtin_bswap32(size)};
        complete &= std::fwrite(header, sizeof(header), 1, file) == 1;
        complete &= std::fwrite(block.data(), size, 1, file) == 1;
        total += size;
      }
    }
    at = end;
  }
  complete &= std::fclose(file) == 0;
  if (complete) std::filesystem::rename(path + ".part", path, error);
  REXLOG_WARN("memory snapshot {}: {} MB{}", name, total >> 20, complete ? "" : ", INCOMPLETE");
}

}  // namespace xiii

extern "C" JNIEXPORT jstring JNICALL Java_io_github_xiiidroid_RuntimeActivity_nativeCompanionState(JNIEnv* env,
                                                                                                  jclass) {
  return env->NewStringUTF(xiii::State().c_str());
}

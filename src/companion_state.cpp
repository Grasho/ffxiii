// What the second screen shows, worked out from the game's memory. Only reading and arithmetic, so
// that tests/companion_test.cpp can run it on a PC against a snapshot of the memory.
//
// How the game packs its texts (LoadNames) is adapted from fnxf_xiii's tools/ztr_to_texts.py
// (GPL-3.0). The addresses are FFXIII's own.

#include "companion_state.h"

#include <algorithm>
#include <array>
#include <cctype>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <optional>
#include <vector>

namespace xiii {
namespace {

// The game is big-endian.
uint32_t Word(const uint8_t* at) {
  return uint32_t(at[0]) << 24 | uint32_t(at[1]) << 16 | uint32_t(at[2]) << 8 | at[3];
}

std::optional<uint32_t> U32(const CompanionRead& read, uint32_t address) {
  uint8_t raw[4];
  if (!read(address, raw, sizeof(raw))) return std::nullopt;
  return Word(raw);
}

// The game's party data: *kSave. Four parties of kPartySize bytes, one of them in use.
constexpr uint32_t kSave = 0x82BF9CC0;
constexpr uint32_t kPartyInUse = 0xBC0;
constexpr uint32_t kParties = 0x3C, kPartySize = 508, kPartyCount = 4;
// In a party: the members' ids, how many there are, then the paradigm deck.
constexpr uint32_t kMembers = 0x44, kMemberCount = 0x59, kParadigmSet = 0x5C;
constexpr uint32_t kDeck = 0x7C, kParadigmSize = 48, kParadigms = 6;

// Everybody the game knows; a member's id is a number of this list, times 65536.
constexpr uint32_t kPeople = 0x8BE0, kPersonSize = 0xF30, kPersonId = 0xC58, kPersonName = 0x30;
constexpr int32_t kPeopleCount = 18;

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

// The battle's own window. It keeps the last battle's values, the paradigm too, so whether there is
// a battle now shows in the list of who is in it: the game empties that when a battle ends.
constexpr uint32_t kBattleWindow = 0x82C01CB8;
constexpr uint32_t kTarget = 0xBA0, kActiveParadigm = 0xDBC;

// Everyone in the battle: *(*kActors + kActorTable) lists them.
constexpr uint32_t kActors = 0x82BBF044, kActorTable = 316, kActorCount = 19;
// In an actor: the handle that kTarget holds, health (in one of two places), what it is, its
// record in the game's table of characters, and the chain above 100% in hundredths of a percent.
constexpr uint32_t kHandle = 4, kFlags = 606, kPlace = 632, kHealth = 672, kOtherHealth = 680, kFullHealth = 1752;
constexpr uint32_t kRecord = 0x1A54, kChain = 0x20D4;
// What the player knows about it: a bit for each line of the game's enemy page, at *kKnown + kKnownLines
// (sub_8264D380). The game shows "???" for the rest.
constexpr uint32_t kKnown = 720, kKnownLines = 60, kStaggerLine = 6, kElementLine = 10;
// What each element does to it (sub_8225FAF0). While kWeakened is set, all are one step weaker.
// With kReplaced the game takes the effects from elsewhere.
constexpr uint32_t kElements = 2340, kWeakened = 2402, kReplaced = 615;
// In a record: the key of the name among the texts, and the stagger point in percent (low half).
constexpr uint32_t kNameKey = 8, kStaggerPoint = 292;
// The resident texts, in the player's language, still packed: *(*kTexts + kPackedTexts).
constexpr uint32_t kTexts = 0x82AF3328, kPackedTexts = 0x30;

// The game's own small map, one of its windows. sub_824D2250 finds a window by its number in the
// list at *kWindows; the walk here has an end, as it does not hold the game's lock.
constexpr uint32_t kWindows = 0x82BF645C, kMapNumber = 3348, kFirstWindow = 1016;
constexpr uint32_t kNextWindow = 16, kWindowNumber = 76, kMapTable = 0x82096488;
constexpr int kMostWindows = 256;
// In that window: the zone, the middle of the map, the turn of the camera, the pieces and marks.
constexpr uint32_t kZone = 0x90, kMapX = 0xC0, kMapZ = 0xC4, kTurn = 0xD0;
constexpr uint32_t kPieces = 7472, kPieceCount = 54, kMarks = 0x1FE4, kMarkCount = 150;
// In a piece: its corner and its picture (0 when unused), which has its name at kPictureName.
constexpr uint32_t kCornerX = 0x120, kCornerZ = 0x124, kPicture = 0x130, kPictureName = 0x10;
// In a mark: how it is turned on the screen, its place, what it is, and whether the game shows it.
constexpr uint32_t kMarkTurn = 0x40, kMarkX = 0xC0, kMarkZ = 0xC4, kMarkKind = 0x100, kMarkShown = 0x109;
// Another reason not to draw it: bit 4 is set on save points that are not there yet.
constexpr uint32_t kMarkOff = 0x10A;
constexpr uint32_t kMarkSize = 0x10C;
constexpr uint32_t kLeader = 0, kFollower = 2, kFoe = 4, kSavePoint = 8, kGoal = 10;
// The game tilts its map away from the player by this much.
constexpr float kTilt = 0.70710678f, kPi = 3.14159265f;

// Where the player is: *(*kPlaces + 8), with the key of the place's name at kPlaceKey.
constexpr uint32_t kPlaces = 0x82BF6430, kPlaceNow = 8, kPlaceKey = 8;

struct Actor {
  uint32_t handle = 0, record = 0;
  int32_t health = 0, full = 0, chain = 0;
  uint32_t at = 0;
  int place = 0, kind = 0;  // Kind 0 is the party, in the order on screen, and 1 the enemies.
};

std::vector<Actor> Actors(const CompanionRead& read) {
  std::vector<Actor> actors;
  const auto root = U32(read, kActors);
  const auto table = root && *root ? U32(read, *root + kActorTable) : std::nullopt;
  if (!table || !*table) return actors;
  for (uint32_t i = 0; i < kActorCount; ++i) {
    const auto at = U32(read, *table + 4 * i);
    if (!at || !*at) continue;
    uint8_t flags;
    const auto handle = U32(read, *at + kHandle), place = U32(read, *at + kPlace), full = U32(read, *at + kFullHealth);
    const auto record = U32(read, *at + kRecord), chain = U32(read, *at + kChain);
    if (!read(*at + kFlags, &flags, 1) || !handle || !place || !full || !record || !chain) continue;
    const auto health = U32(read, *at + (flags & 0x80 ? kOtherHealth : kHealth));
    if (!health || !*record) continue;
    Actor actor{*handle, *record, int32_t(*health), int32_t(*full), int32_t(*chain)};
    actor.at = *at;
    actor.place = int(*place >> 24 & 15);
    actor.kind = int(*place >> 16 & 15);
    if (actor.full <= 0 || actor.health < 0 || actor.health > actor.full) continue;
    actors.push_back(actor);
  }
  return actors;
}

// Reads the packed texts one byte at a time; Ok() is false once something did not make sense.
class Packed {
 public:
  Packed(const CompanionRead& read, uint32_t at) : read_(read), at_(at) {}
  bool Ok() const { return ok_; }
  uint32_t At() const { return at_; }
  uint8_t Byte() {
    if (at_ - from_ >= have_) {
      // Up to the end of a page: the next one may not be there.
      from_ = at_;
      have_ = 0x1000 - (at_ & 0xFFF);
      if (!ok_ || !read_(from_, page_.data(), have_)) {
        ok_ = false;
        have_ = 0;
        return 0;
      }
    }
    return page_[at_++ - from_];
  }
  uint32_t Long() {
    uint32_t value = 0;
    for (int i = 0; i < 4; ++i) value = value << 8 | Byte();
    return value;
  }

 private:
  const CompanionRead& read_;
  uint32_t at_, from_ = 0, have_ = 0;
  bool ok_ = true;
  std::array<uint8_t, 0x1000> page_{};
};

// A page starts with the pairs of bytes that some of its bytes stand for.
struct Pairs {
  std::array<bool, 256> used{};
  std::array<std::array<uint8_t, 2>, 256> pair{};
  bool Load(Packed& in) {
    const uint32_t size = in.Long();
    if (size % 3 || size > 3 * 256) return false;
    for (uint32_t i = 0; i < size / 3; ++i) {
      const uint8_t code = in.Byte();
      used[code] = true;
      pair[code][0] = in.Byte();
      pair[code][1] = in.Byte();
    }
    return in.Ok();
  }
  bool Expand(uint8_t code, std::string& out, int depth = 0) const {
    if (!used[code]) {
      out += char(code);
      return true;
    }
    // Deeper than there are codes would be a circle.
    return depth < 256 && out.size() < (1u << 21) && Expand(pair[code][0], out, depth + 1) && Expand(pair[code][1], out, depth + 1);
  }
};

// The game's letters as UTF-8. 0x85 starts a letter of Windows-1252; its other codes (colours,
// button pictures, plurals) are no part of a name.
std::string Utf8(const std::string& text) {
  std::string out;
  for (size_t i = 0; i < text.size(); ++i) {
    const uint8_t c = uint8_t(text[i]);
    if (c >= 0x20 && c < 0x7F) {
      out += char(c);
    } else if (c == 0) {
      break;
    } else if (c >= 0x80 && ++i < text.size() && c == 0x85) {
      const uint8_t x = uint8_t(text[i]);
      uint32_t letter = x >= 0x9F ? x + 0x21u : x == 0x80 ? 0xBFu : x + 0x40u;
      if (letter == 0x8C) letter = 0x152;       // OE
      else if (letter == 0x9C) letter = 0x153;  // oe
      else if (letter == 0x92) letter = 0x2019; // '
      else if (letter < 0xA0 || letter > 0xFF) continue;
      if (letter >= 0x800) out += char(0xE0 | letter >> 12);
      out += char(letter >= 0x800 ? 0x80 | (letter >> 6 & 63) : 0xC0 | letter >> 6);
      out += char(0x80 | (letter & 63));
    }
  }
  return out;
}

using Names = std::map<std::string, std::string, std::less<>>;

// The names of characters and enemies among the texts at an address.
Names LoadNames(const CompanionRead& read, uint32_t start) {
  Names names;
  Packed head(read, start);
  if (head.Long() != 0 || head.Long() != 1) return names;
  const uint32_t lines = head.Long(), key_bytes = head.Long(), chunks = head.Long();
  if (!head.Ok() || !lines || lines > 20000 || key_bytes > (1u << 20) || !chunks || chunks > 1000) return names;
  std::vector<uint32_t> starts(chunks);
  for (uint32_t& chunk : starts) chunk = head.Long();

  Packed in(read, head.At() + 4 * lines);
  std::string keys;
  while (keys.size() < key_bytes) {
    Pairs pairs;
    if (!pairs.Load(in)) return names;
    const size_t end = std::min<size_t>(keys.size() + 4096, key_bytes);
    while (keys.size() < end) {
      if (!pairs.Expand(in.Byte(), keys) || !in.Ok()) return names;
    }
  }
  const uint32_t texts_at = in.At();

  // Texts run on from one chunk to the next, each ended by two zeros, in the order of the keys.
  std::string text;
  size_t key = 0, scanned = 0;
  // The last start is where the last chunk ends.
  for (uint32_t i = 0; i + 1 < chunks && key < keys.size(); ++i) {
    Packed chunk(read, texts_at + starts[i]);
    Pairs pairs;
    if (!pairs.Load(chunk)) return names;
    while (chunk.At() < texts_at + starts[i + 1] && key < keys.size()) {
      if (!pairs.Expand(chunk.Byte(), text) || !chunk.Ok() || text.size() > (1u << 16)) return names;
      for (size_t end; key < keys.size() && (end = text.find(std::string_view("\0\0", 2), scanned)) != std::string::npos;) {
        const std::string name = keys.c_str() + key;
        key += name.size() + 1;
        if (name.rfind("$m_", 0) == 0 || name.rfind("$pc_", 0) == 0) names.emplace(name, Utf8(text.substr(0, end)));
        text.erase(0, end + 2);
        scanned = 0;
      }
      scanned = text.empty() ? 0 : text.size() - 1;
    }
  }
  return names;
}

std::string Text(const CompanionRead& read, std::string_view key) {
  static Names names;
  static uint32_t loaded = 0;
  const auto root = U32(read, kTexts);
  const auto texts = root && *root ? U32(read, *root + kPackedTexts) : std::nullopt;
  if (texts && *texts && *texts != loaded) {
    loaded = *texts;
    names = LoadNames(read, *texts);
  }
  const auto name = names.find(key);
  return name == names.end() ? std::string() : name->second;
}

std::string Name(const CompanionRead& read, uint32_t record) {
  const auto at = U32(read, record + kNameKey);
  char key[24] = {};
  if (!at || !*at || !read(*at, key, sizeof(key) - 1)) return {};
  return Text(read, key);
}

// Hundredths of a percent as "110.10".
std::string Percent(int32_t hundredths) {
  const std::string part = std::to_string(hundredths % 100);
  return std::to_string(hundredths / 100) + (part.size() < 2 ? ".0" : ".") + part;
}

void AddElements(std::string& out, const CompanionRead& read, uint32_t at, uint32_t known) {
  // The first two of the game's list are kinds of damage, not elements.
  constexpr std::array<const char*, 6> kNames = {"Fire", "Ice", "Lightning", "Water", "Wind", "Earth"};
  constexpr std::array<const char*, 6> kEffects = {"normal", "weak", "halves", "resists", "immune", "absorbs"};
  constexpr std::array<uint32_t, 6> kOneStepWeaker = {1, 1, 0, 2, 3, 4};
  uint8_t replaced, weakened;
  if (!read(at + kReplaced, &replaced, 1) || !read(at + kWeakened, &weakened, 1) || replaced & 0x10) return;
  std::string lines;
  for (uint32_t i = 0; i < kNames.size(); ++i) {
    auto effect = U32(read, at + kElements + 4 * (i + 2));
    if (!effect || *effect >= kEffects.size()) return;
    if (weakened & 0x80) effect = kOneStepWeaker[*effect];
    const bool shown = known >> (kElementLine + 2 + i) & 1;
    lines += std::string("element\t") + kNames[i] + '\t' + (shown ? kEffects[*effect] : "unknown") + '\n';
  }
  out += lines;
}

void AddEnemy(std::string& out, const CompanionRead& read, const std::vector<Actor>& actors, uint32_t target) {
  // Without a target, as while healing: the enemy with the highest chain, or else the first.
  const Actor* shown = nullptr;
  for (const Actor& actor : actors) {
    if (actor.kind != 1 || actor.health == 0) continue;
    if (actor.handle == target) {
      shown = &actor;
      break;
    }
    if (!shown || actor.chain > shown->chain) shown = &actor;
  }
  if (!shown) return;
  const auto word = U32(read, shown->record + kStaggerPoint);
  const std::string name = Name(read, shown->record);
  const int32_t point = word ? int32_t(*word & 0xFFFF) * 100 : 0;
  if (name.empty() || point <= 10000 || shown->chain < 0 || shown->chain > 99900) return;
  const auto page = U32(read, shown->at + kKnown);
  const uint32_t known = page && *page ? U32(read, *page + kKnownLines).value_or(0) : 0;
  // The chain only gets to the stagger point by staggering, and falls back to 100% when that ends.
  const int32_t chain = 10000 + shown->chain;
  out += "enemy\t" + name + '\t' + std::to_string(shown->health) + '\t' + std::to_string(shown->full) + '\t' +
         Percent(chain) + '\t' + (known >> kStaggerLine & 1 ? Percent(point) : "") +
         (chain >= point ? "\t1\n" : "\t0\n");
  AddElements(out, read, shown->at, known);
}

void AddParty(std::string& out, const CompanionRead& read, std::vector<Actor> actors) {
  std::stable_sort(actors.begin(), actors.end(), [](const Actor& a, const Actor& b) { return a.place < b.place; });
  for (const Actor& actor : actors) {
    if (actor.kind != 0 || actor.place > 2) continue;
    const std::string name = Name(read, actor.record);
    if (name.empty()) continue;
    out += "member\t" + name + '\t' + std::to_string(actor.health) + '\t' + std::to_string(actor.full) + '\n';
  }
}

// Everyone the party fights now, those already beaten too, by the ids of monster_book.wdb.
void AddFoes(std::string& out, const CompanionRead& read, const std::vector<Actor>& actors) {
  std::string foes;
  for (const Actor& actor : actors) {
    const auto at = actor.kind == 1 ? U32(read, actor.record) : std::nullopt;
    char id[16] = {};
    if (!at || !*at || !read(*at, id, sizeof(id) - 1)) continue;
    const std::string name = id;
    if (name.empty() || !std::all_of(name.begin(), name.end(), [](unsigned char c) { return std::isalnum(c) || c == '_'; })) continue;
    foes += '\t' + name;
  }
  if (!foes.empty()) out += "foes" + foes + '\n';
}

// Who plays the roles of a paradigm, in the order of the roles; empty if the game says something else.
std::string Team(const CompanionRead& read, uint32_t save, uint32_t party, int members) {
  constexpr std::array<std::pair<const char*, const char*>, 8> kNames{{{"lightning", "$pc_000"}, {"snow", "$pc_001"},
      {"sazz", "$pc_002"}, {"hope", "$pc_003"}, {"vanira", "$pc_004"}, {"fang", "$pc_005"}, {"gado", "$pc_006"},
      {"lebro", "$pc_007"}}};
  std::string team = "team";
  for (int slot = 0; slot < members; ++slot) {
    const auto id = U32(read, party + kMembers + 4 * slot);
    if (!id || *id & 0xFFFF || int32_t(*id >> 16) >= kPeopleCount) return {};
    const uint32_t person = save + kPeople + kPersonSize * (*id >> 16);
    char key[16] = {};
    if (U32(read, person + kPersonId) != id || !read(person + kPersonName, key, sizeof(key) - 1)) return {};
    const auto known = std::find_if(kNames.begin(), kNames.end(), [&](const auto& name) { return std::string_view(name.first) == key; });
    const std::string name = known == kNames.end() ? std::string() : Text(read, known->second);
    if (name.empty()) return {};
    team += '\t' + name;
  }
  return team + '\n';
}

// active: the one in use in a battle, or -1 outside it, where the party's own setting counts.
void AddParadigms(std::string& out, const CompanionRead& read, int32_t active) {
  const auto save = U32(read, kSave);
  if (!save || !*save) return;
  const auto in_use = U32(read, *save + kPartyInUse);
  if (!in_use || *in_use >= kPartyCount) return;
  const uint32_t party = *save + kParties + kPartySize * *in_use;
  int8_t members;
  if (!read(party + kMemberCount, &members, 1) || members < 1 || members > 3) return;
  if (int8_t set; active < 0 && read(party + kParadigmSet, &set, 1)) active = set;
  std::string deck;
  int filled = 0;
  for (uint32_t i = 0; i < kParadigms; ++i) {
    std::string roles, key;
    for (int32_t slot = 0; slot < members; ++slot) {
      const auto role = U32(read, party + kDeck + kParadigmSize * i + 4 + 4 * slot);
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
    ++filled;
    std::sort(key.begin(), key.end());
    const auto name = kParadigmNames.find(key);
    deck += "paradigm\t" + std::to_string(i) + '\t' + (name == kParadigmNames.end() ? "" : name->second) + '\t' +
            roles + (int32_t(i) == active ? "\t1\n" : "\t0\n");
  }
  // The game sets one up before chapter 3 explains paradigms, and does not show it: there is
  // nothing to shift to.
  if (filled > 1) out += deck + Team(read, *save, party, members);
}

// A place on the map; nothing for what cannot be one.
std::optional<float> Coordinate(const uint8_t* at) {
  const uint32_t word = Word(at);
  float value;
  std::memcpy(&value, &word, sizeof(value));
  if (!(std::fabs(value) < 1e6f)) return std::nullopt;
  return value;
}

uint32_t MapWindow(const CompanionRead& read) {
  const auto windows = U32(read, kWindows);
  if (!windows || !*windows) return 0;
  const auto number = U32(read, *windows + kMapNumber);
  auto window = U32(read, *windows + kFirstWindow);
  if (!number || *number == ~0u) return 0;
  for (int i = 0; i < kMostWindows && window && *window; ++i) {
    if (U32(read, *window + kWindowNumber) == number) return U32(read, *window) == kMapTable ? *window : 0;
    window = U32(read, *window + kNextWindow);
  }
  return 0;
}

void AddPlace(std::string& out, const CompanionRead& read) {
  const auto places = U32(read, kPlaces);
  const auto place = places && *places ? U32(read, *places + kPlaceNow) : std::nullopt;
  char key[16] = {};
  if (!place || !*place || !read(*place + kPlaceKey, key, sizeof(key) - 1)) return;
  // "$m_res_mn_s0105" is a part of the area "$m_res_mn_m01".
  if (std::strncmp(key, "$m_res_mn_s", 11) != 0) return;
  const std::string part = Text(read, key);
  const std::string area = Text(read, std::string("$m_res_mn_m") + key[11] + key[12]);
  if (!area.empty()) out += "area\t" + area + '\t' + part + '\n';
}

// The map in the world's own directions, x to the right and z down; the game turns its own.
void AddMap(std::string& out, const CompanionRead& read) {
  const uint32_t window = MapWindow(read);
  uint8_t head[kTurn + 4 - kZone];
  if (!window || !read(window + kZone, head, sizeof(head))) return;
  const uint32_t zone = Word(head);
  // What the camera looks at; the leader stands next to it.
  auto x = Coordinate(head + kMapX - kZone), z = Coordinate(head + kMapZ - kZone);
  const auto turn = Coordinate(head + kTurn - kZone);
  if (zone > 999 || !x || !z || !turn) return;

  std::string pieces;
  std::array<uint8_t, 4 * kPieceCount> piece_list;
  if (!read(window + kPieces, piece_list.data(), piece_list.size())) return;
  for (uint32_t i = 0; i < kPieceCount; ++i) {
    const uint32_t piece = Word(&piece_list[4 * i]);
    uint8_t raw[kPicture + 4 - kCornerX];
    if (!piece || !read(piece + kCornerX, raw, sizeof(raw))) continue;
    const uint32_t picture = Word(raw + kPicture - kCornerX);
    const auto left = Coordinate(raw), top = Coordinate(raw + kCornerZ - kCornerX);
    // "0000012_0000001": the map and the piece of it.
    char name[16] = {};
    if (!picture || !left || !top || !read(picture + kPictureName, name, 15)) continue;
    if (std::strspn(name, "0123456789abcdef") != 7 || name[7] != '_' || std::strspn(name + 8, "0123456789abcdef") != 7) continue;
    pieces += std::string("piece\t") + name + '\t' + std::to_string(std::lround(*left)) + '\t' + std::to_string(std::lround(*top)) + '\n';
  }
  if (pieces.empty()) return;

  std::string marks;
  std::optional<long> facing;
  std::array<uint8_t, 4 * kMarkCount> mark_list;
  if (!read(window + kMarks, mark_list.data(), mark_list.size())) mark_list.fill(0);
  for (uint32_t i = 0; i < kMarkCount; ++i) {
    const uint32_t mark = Word(&mark_list[4 * i]);
    uint8_t raw[kMarkSize];
    if (!mark || !read(mark, raw, sizeof(raw))) continue;
    const uint32_t kind = Word(raw + kMarkKind);
    const bool shown = raw[kMarkShown] != 0;
    const auto mark_x = Coordinate(raw + kMarkX), mark_z = Coordinate(raw + kMarkZ);
    if (!mark_x || !mark_z) continue;
    if (kind == kLeader && shown && !facing) {
      const auto across = Coordinate(raw + kMarkTurn), down = Coordinate(raw + kMarkTurn + 4);
      x = mark_x;
      z = mark_z;
      if (!across || !down || (*across == 0 && *down == 0)) continue;
      const float angle = std::atan2(*down / kTilt, *across) - *turn - kPi;
      facing = std::lround(std::remainder(angle, 2 * kPi) * 180 / kPi);
      continue;
    }
    // The goal counts as hidden while it is off the game's map, where the game points at it.
    const char* what = kind == kGoal ? "goal" : !shown ? nullptr : kind == kFollower ? "party" : kind == kFoe ? "foe"
                       : kind == kSavePoint && !(raw[kMarkOff] & 4) ? "save" : nullptr;
    if (!what || (kind == kGoal && *mark_x == 0 && *mark_z == 0)) continue;
    marks += std::string("mark\t") + what + '\t' + std::to_string(std::lround(*mark_x)) + '\t' + std::to_string(std::lround(*mark_z)) + '\n';
  }
  // Tenths are finer than a dot of the screen; more would redraw a map that stands still.
  char line[96];
  std::snprintf(line, sizeof(line), "map\t%u\t%.1f\t%.1f\t", unsigned(zone), *x, *z);
  out += line + (facing ? std::to_string(*facing) : std::string()) + '\n' + pieces + marks;
  AddPlace(out, read);
}

// What the player has unlocked in the game's own datalog: one bit for each entry of
// auto_clip.wdb, and what Libra and the fights have shown of each entry of monster_book.wdb.
constexpr uint32_t kBook = 0x82BF9CA4, kBookEntries = 4 * 41, kBookWords = 28;
constexpr uint32_t kBookFoes = 14284, kBookFoeCount = 322;

// False while no game is loaded: a new game starts with its first entry.
bool AddBook(std::string& out, const CompanionRead& read) {
  const auto book = U32(read, kBook);
  if (!book || !*book) return false;
  std::array<uint8_t, 4 * kBookWords> entries;
  std::array<uint8_t, 8 * kBookFoeCount> foes;
  if (!read(*book + kBookEntries, entries.data(), entries.size())) return false;
  if (std::all_of(entries.begin(), entries.end(), [](uint8_t byte) { return byte == 0; })) return false;
  char part[40];
  out += "book\t";
  for (uint32_t i = 0; i < kBookWords; ++i) {
    std::snprintf(part, sizeof(part), "%08x", unsigned(Word(&entries[4 * i])));
    out += part;
  }
  out += '\n';
  if (!read(*book + kBookFoes, foes.data(), foes.size())) return true;
  out += "known";
  for (uint32_t i = 0; i < kBookFoeCount; ++i) {
    const uint32_t high = Word(&foes[8 * i]), low = Word(&foes[8 * i + 4]);
    if (!(high | low)) continue;
    std::snprintf(part, sizeof(part), "\t%u:%08x%08x", unsigned(i), unsigned(high), unsigned(low));
    out += part;
  }
  out += '\n';
  return true;
}

}  // namespace

std::string CompanionStateText(const CompanionRead& read) {
  const auto window = U32(read, kBattleWindow);
  const auto active = window && *window ? U32(read, *window + kActiveParadigm) : std::nullopt;
  const auto actors = Actors(read);
  const bool battle = active && *active < kParadigms && !actors.empty();
  std::string out;
  if (battle) {
    AddEnemy(out, read, actors, U32(read, *window + kTarget).value_or(0));
    AddParty(out, read, actors);
    AddFoes(out, read, actors);
  } else {
    AddMap(out, read);
  }
  AddParadigms(out, read, battle ? int32_t(*active) : -1);
  const bool playing = !out.empty();
  // A movie has no map, but it can be photographed and the book stays open.
  if (!AddBook(out, read) && !playing) return out;
  return (battle ? "mode\tbattle\n" : playing ? "mode\tfield\n" : "mode\tscene\n") + out;
}

}  // namespace xiii

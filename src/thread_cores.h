#pragma once

namespace xiii {

// Keeps the game's threads on the cores ffxiii_cores asks for (Android).
void StartCoreKeeper();
// Called by the game's main thread.
void NoteMainThread();

}  // namespace xiii

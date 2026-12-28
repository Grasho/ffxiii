// Prerendered movies: what else changes while one is open (src/frame_rate.cpp counts them).

#pragma once

#include <functional>

namespace xiii {

// The sharpness reduction the picture should have now, in stops (0 to 2), or a negative number for
// the normal one.
double MovieSharpnessReduction();

// Called on a game thread when the first movie opens and when the last one closes. Set it before
// the game starts.
void SetMovieCallback(std::function<void()> callback);

}  // namespace xiii

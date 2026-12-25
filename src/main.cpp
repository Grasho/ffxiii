// Entry point. On Android, REX_DEFINE_APP exports SDL_main for libmain.so.

#include "generated/default/ffxiii_init.h"

#include "ffxiii_app.h"

REX_DEFINE_APP(ffxiii, FfxiiiApp::Create)

// Final Fantasy XIII host application. Game fixes go in the ReXApp hooks here.

#pragma once

#include <memory>

#include <rex/rex_app.h>

class FfxiiiApp : public rex::ReXApp {
 public:
  using rex::ReXApp::ReXApp;

  static std::unique_ptr<rex::ui::WindowedApp> Create(rex::ui::WindowedAppContext& ctx) {
    return std::unique_ptr<FfxiiiApp>(new FfxiiiApp(ctx, "ffxiii", PPCImageConfig));
  }
};

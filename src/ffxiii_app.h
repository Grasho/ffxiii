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

  // Without a GPU plugin nothing is drawn. The Android launcher passes --gpu_plugin=xenos;
  // make it the default so the host build also runs with no arguments for it.
  void OnPreSetup(rex::RuntimeConfig& config) override {
    if (config.gpu_plugin.empty()) config.gpu_plugin = "xenos";
  }
};

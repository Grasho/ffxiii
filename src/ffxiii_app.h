// Final Fantasy XIII host application. Game fixes go in the ReXApp hooks here.

#pragma once

#include <memory>

#include <rex/input/device_assignment.h>
#include <rex/input/input_system.h>
#include <rex/rex_app.h>
#include <rex/system/interfaces/graphics.h>
#include <rex/ui/presenter.h>

#include "live_tune.h"
#include "thread_cores.h"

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

  // Single-player game: every controller drives player 1. Handhelds such as the AYN Thor list
  // their built-in pad twice, which would otherwise leave the pad in use on player 2.
  void OnPostSetup() override {
#if defined(__ANDROID__)
    xiii::StartLiveTuning([this] {
      app_context().CallInUIThread([this] {
        auto* graphics = runtime() ? runtime()->graphics_system() : nullptr;
        if (graphics && graphics->presenter()) {
          graphics->presenter()->ReloadGuestOutputPaintConfigFromUIThread();
        }
      });
    });
    xiii::StartCoreKeeper();
#endif
    if (auto* input = static_cast<rex::input::InputSystem*>(runtime()->input_system())) {
      input->SetDeviceAssignment(std::make_unique<rex::input::SharedAssignment>());
    }
  }
};

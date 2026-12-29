// Final Fantasy XIII host application. Game fixes go in the ReXApp hooks here.

#pragma once

#include <memory>
#include <string>

#include <rex/cvar.h>
#include <rex/input/device_assignment.h>
#include <rex/input/input_system.h>
#include <rex/rex_app.h>
#include <rex/system/interfaces/graphics.h>
#include <rex/ui/presenter.h>

#include "companion.h"
#include "live_tune.h"
#include "movies.h"
#include "shader_seed.h"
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
    auto reload_present = [this] {
      app_context().CallInUIThread([this] {
        auto* graphics = runtime() ? runtime()->graphics_system() : nullptr;
        if (graphics && graphics->presenter()) {
          UseMovieSharpness();
          graphics->presenter()->ReloadGuestOutputPaintConfigFromUIThread();
        }
      });
    };
    xiii::SetMovieCallback(reload_present);
    xiii::StartLiveTuning(reload_present);
    xiii::StartCoreKeeper();
#endif
    if (auto* input = static_cast<rex::input::InputSystem*>(runtime()->input_system())) {
      input->SetDeviceAssignment(std::make_unique<rex::input::SharedAssignment>());
    }
  }

#if defined(__ANDROID__)
  // The executable is loaded and the SDK opens the shader storage right after this.
  void OnPreLaunchModule() override {
    xiii::SetCompanionMemory(runtime()->virtual_membase());
    xiii::SeedShaderStorage(game_data_root(), cache_root(), 0x535107E4,
                            runtime()->virtual_membase() + REX_IMAGE_BASE, REX_IMAGE_SIZE);
  }
#endif

 private:
  // On the UI thread. Through the setting, not the presenter's config object: parts of that
  // object only exist inside the SDK's own build.
  void UseMovieSharpness() {
    constexpr const char* kName = "present_fsr_sharpness_reduction";
    const double reduction = xiii::MovieSharpnessReduction();
    if (reduction >= 0) {
      if (normal_sharpness_.empty()) normal_sharpness_ = rex::cvar::GetFlagByName(kName);
      rex::cvar::SetFlagByName(kName, std::to_string(reduction));
    } else if (!normal_sharpness_.empty()) {
      rex::cvar::SetFlagByName(kName, normal_sharpness_);
      normal_sharpness_.clear();
    }
  }

  std::string normal_sharpness_;  // set while a movie has its own
};

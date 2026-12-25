// Custom Vulkan driver (Turnip) loading, adapted from ff13-lr-recomp's
// src/android/android_glue.cpp (GPL-3.0).
#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>

#include <cstdlib>

#include <adrenotools/driver.h>
#include <rex/ui/vulkan/loader_override.h>  // SDK patch: process-wide loader override

extern "C" JNIEXPORT jboolean JNICALL Java_io_github_xiiidroid_RuntimeActivity_nativeLoadDriver(
    JNIEnv* env, jclass, jstring hook_dir, jstring driver_dir, jstring library) {
  const char* hooks = env->GetStringUTFChars(hook_dir, nullptr);
  const char* dir = env->GetStringUTFChars(driver_dir, nullptr);
  const char* name = env->GetStringUTFChars(library, nullptr);

  // Turnip reserves an Adreno 6xx bindless set for dynamic offsets unless told not to.
  setenv("tu_dont_reserve_descriptor_set", "true", 0);

  void* handle = adrenotools_open_libvulkan(RTLD_NOW, ADRENOTOOLS_DRIVER_CUSTOM, nullptr, hooks,
                                            dir, name, nullptr, nullptr);
  void* gipa = handle ? dlsym(handle, "vkGetInstanceProcAddr") : nullptr;
  if (gipa) {
    rex::ui::vulkan::SetInstanceProcAddrOverride(gipa);
    __android_log_print(ANDROID_LOG_INFO, "xiii", "vulkan: custom driver '%s'", name);
  } else {
    const char* error = dlerror();
    __android_log_print(ANDROID_LOG_ERROR, "xiii", "vulkan: driver '%s' failed to load (%s)", name,
                        error ? error : "no dlerror");
  }

  env->ReleaseStringUTFChars(hook_dir, hooks);
  env->ReleaseStringUTFChars(driver_dir, dir);
  env->ReleaseStringUTFChars(library, name);
  return gipa ? JNI_TRUE : JNI_FALSE;
}

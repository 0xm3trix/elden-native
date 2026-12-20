// Use only the interface from the pinned Daedalus build, after SDL loads libmain.
#include <jni.h>
#include <dlfcn.h>
#include "bbport_settings.h"

namespace {
BbSettings::Values& (*settings)();
void (*save)();
bool (*captured)();
}

#define HUD(name) Java_dev_nxnative_android_Ps4Overlay_##name
extern "C" JNIEXPORT jboolean JNICALL HUD(bind)(JNIEnv*, jclass) {
    void* main = dlopen("libmain.so", RTLD_NOW | RTLD_NOLOAD);
    if (!main) return false;
    settings = reinterpret_cast<decltype(settings)>(dlsym(main, "_ZN10BbSettings3GetEv"));
    save = reinterpret_cast<decltype(save)>(dlsym(main, "_ZN10BbSettings4SaveEv"));
    captured = reinterpret_cast<decltype(captured)>(dlsym(main, "_ZN9BbOverlay13CapturesInputEv"));
    dlclose(main);
    return settings && save && captured;
}

extern "C" JNIEXPORT jboolean JNICALL HUD(busy)(JNIEnv*, jclass) {
    return captured();
}

extern "C" JNIEXPORT void JNICALL HUD(sample)(JNIEnv* env, jclass, jintArray out) {
    auto& s = settings();
    // menu_fps is packed by NotePresentedFrame, high 16 bits are original frames.
    const jint data[] = {static_cast<jint>(s.menu_fps.load()), s.zero_factor.load(),
        s.zero_unavailable.load(), s.fullscreen.load(), s.hud_mode.load(),
        s.active_render_width.load(), s.active_render_height.load(), s.touch_pad.load()};
    if (env->GetArrayLength(out) == 8) env->SetIntArrayRegion(out,0,8,data);
}

extern "C" JNIEXPORT void JNICALL HUD(change)(JNIEnv*, jclass, jint key, jint value) {
    auto& s = settings();
    switch (key) {
        case 1:
            if (value < 1 || value > 4) return;
            s.zero_factor = value;
            s.zero_unavailable = false;
            s.menu_fps = 0;
            break;
        case 2: s.fullscreen = value != 0; break;
        case 3:
            if (value < 0 || value > 2) return;
            s.hud_mode = value;
            break;
        case 4: s.touch_pad = value; return; // session only
        default: return;
    }
    save();
}

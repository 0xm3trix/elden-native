// PS4 touch input uses the same hit testing, stick curves and camera gestures as Switch 2.
// Only the Android UI thread calls this bridge. The runtime locks its own pad snapshot.
#include "input_map.h"
#include <jni.h>
#include <dlfcn.h>
#include <stdbool.h>
#include <math.h>
#include <time.h>

#define JNI(name) Java_dev_nxnative_android_Ps4Touch_##name
static void (*submit)(uint32_t, const int *, uint8_t, uint8_t);
static int (*connected)(void);
static bool (*captured)(void), (*native_pad)(void);
static nxin_touch pad;
static uint64_t deadlines[16];
static const uint32_t ps_bits[16] = {
    0x2000,0x4000,0x1000,0x8000, // dodge, jump, interact, item
    2,4,0x400,0x800,0x100,0x200, // L3/R3, L1/R1, L2/R2
    8,0x100000,0x80,0x10,0x20,0x40 // Options, touchpad, left/up/right/down
};

static uint64_t now_ns(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000 + ts.tv_nsec;
}

JNIEXPORT jboolean JNICALL JNI(bindPad)(JNIEnv *env, jclass cls) {
    // Never initialize the game library here. SDL must have loaded the runtime first.
    void *main = dlopen("libmain.so", RTLD_NOW | RTLD_NOLOAD);
    if (!main) return JNI_FALSE;
    submit = dlsym(main, "runtime_touch_pad");
    connected = dlsym(main, "runtime_gamepad_connected");
    captured = dlsym(main, "_ZN9BbOverlay13CapturesInputEv");
    native_pad = dlsym(main, "_ZN9BbOverlay14TouchPadActiveEv");
    dlclose(main);
    return submit && connected && captured && native_pad;
}

JNIEXPORT jboolean JNICALL JNI(suspended)(JNIEnv *env, jclass cls, jboolean automatic) {
    return captured() || native_pad() || (automatic && connected());
}

static void clear_pad(void) {
    for (int i=0; i<16; ++i) deadlines[i]=0;
    submit(0, NULL, 0, 0);
}

JNIEXPORT jint JNICALL JNI(setLayout)(JNIEnv *env, jclass cls, jfloatArray data, jint w, jint h, jfloat gain) {
    int n=(*env)->GetArrayLength(env,data)/6;
    if(n<1 || n>NXT_MAX || w<=0 || h<=0) return -1;
    jfloat rows[NXT_MAX*6];
    (*env)->GetFloatArrayRegion(env,data,0,n*6,rows);
    nxhost_touch_control controls[NXT_MAX]={0};
    for(int i=0;i<n;i++) {
        const float *p=rows+6*i;
        controls[i]=(nxhost_touch_control){(int)p[0],(uint64_t)p[1],(int)p[2],p[3],p[4],p[5],{0}};
    }
    clear_pad();
    nxin_touch_init(&pad);
    pad.sw=w; pad.sh=h;
    int kept=0;
    nxin_touch_set_layout(&pad,controls,n,&kept);
    nxin_touch_event(&pad,AM_LOOK_CONFIG,0,gain,0);
    return kept;
}

JNIEXPORT void JNICALL JNI(sendPad)(JNIEnv *env, jclass cls, jint action, jint id, jfloat x, jfloat y) {
    pad.event_ns=now_ns();
    if(action>=0) nxin_touch_event(&pad,action,id,x,y);
    if(action==AM_CANCEL) { clear_pad(); return; }
    uint64_t bits=0;
    for(int i=0;i<pad.n;i++) bits |= pad.pressed[i];
    uint32_t buttons=0;
    for(int i=0;i<16;i++) {
        // A short finger tap must survive a slow game frame.
        if(bits & (1u<<i)) {
            if(!deadlines[i]) deadlines[i]=pad.event_ns+75000000;
            buttons|=ps_bits[i];
        } else if(deadlines[i]>pad.event_ns) buttons|=ps_bits[i];
        else deadlines[i]=0;
    }
    int axes[4]={-1,-1,-1,-1};
    for(int i=0;i<2;i++) {
        if(pad.sx[i]==0 && pad.sy[i]==0) continue;
        axes[i*2]=(int)lroundf(127.5f*(1+pad.sx[i]));
        axes[i*2+1]=(int)lroundf(127.5f*(1-pad.sy[i]));
    }
    submit(buttons,axes,(buttons&0x100)?255:0,(buttons&0x200)?255:0);
}

JNIEXPORT void JNICALL JNI(readPad)(JNIEnv *env, jclass cls, jlongArray pressed, jfloatArray sticks) {
    jlong held[NXT_MAX];
    for (int i=0;i<pad.n;i++) held[i]=(jlong)pad.pressed[i];
    jfloat axes[]={pad.sx[0],pad.sy[0],pad.sx[1],pad.sy[1]};
    (*env)->SetLongArrayRegion(env,pressed,0,pad.n,held);
    (*env)->SetFloatArrayRegion(env,sticks,0,4,axes);
}

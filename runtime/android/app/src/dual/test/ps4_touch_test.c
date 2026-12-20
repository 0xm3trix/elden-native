// Android NDK test. Replace only the final runtime callback with a recorder.
#include "../cpp/ps4_touch.c"
#include <assert.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>

static uint32_t buttons;
static int axes[4], left, right;
static void record(uint32_t value, const int *sticks, uint8_t l, uint8_t r) {
    buttons=value;
    for (int i=0;i<4;i++) axes[i]=sticks ? sticks[i] : -1;
    left=l; right=r;
}
static void event(int action,int id,float x,float y) {
    JNI(sendPad)(NULL,NULL,action,id,x,y);
}
int main(void) {
    submit=record;
    nxin_touch_init(&pad);
    nxhost_touch_control layout[]={
        {NXT_BUTTON,DM_BTN_A,0,.8f,.5f,.07f,{0}},
        {NXT_STICK,0,0,.2f,.7f,.12f,{0}},
        {NXT_DPAD,DM_BTN_UP|DM_BTN_DOWN|DM_BTN_LEFT|DM_BTN_RIGHT,0,.2f,.3f,.09f,{0}}
    };
    int kept;
    nxin_touch_set_layout(&pad,layout,3,&kept);
    assert(kept==3);
    const int expected[]={0x2000,0x4000,0x1000,0x8000,2,4,0x400,0x800,0x100,0x200,8,0x100000};
    for(int i=0;i<12;i++){
        pad.c[0].buttons=1u<<i;
        event(AM_LOOK_DOWN,0,.8f,.5f);
        assert(buttons==expected[i]);
        assert(left==(i==8?255:0) && right==(i==9?255:0));
        event(AM_UP,0,.8f,.5f);
        assert(buttons==expected[i]);
        event(AM_CANCEL,0,0,0);
        assert(!buttons && !left && !right);
    }
    const int dirs[]={0x10,0x20,0x40,0x80};
    const float dx[]={0,.04f,0,-.04f},dy[]={-.07f,0,.07f,0};
    for(int i=0;i<4;i++){
        event(AM_LOOK_DOWN,0,.2f+dx[i],.3f+dy[i]);
        assert(buttons==dirs[i]);
        event(AM_CANCEL,0,0,0);
    }
    event(AM_LOOK_CONFIG,0,1,0);
    event(AM_LOOK_DOWN,0,.2f,.64f);
    event(AM_LOOK_DOWN,1,.5f,.5f);
    event(AM_MOVE,1,.55f,.45f);
    event(AM_LOOK_DOWN,2,.8f,.5f);
    assert(axes[1]<100 && axes[2]>128 && axes[3]<128 && buttons==0x100000);
    event(AM_LOOK_IDLE,0,0,0);
    assert(axes[1]<100 && axes[2]==-1 && axes[3]==-1);
    event(AM_POINTER_UP,2,.8f,.5f);
    usleep(90000);
    event(-1,0,0,0);
    assert(!buttons && axes[1]<100);
    event(AM_CANCEL,0,0,0);
    for (int i=0;i<4;i++) assert(axes[i]==-1);
    puts("PASS: PS4 buttons, triggers, D-pad, left stick, camera swipe, simultaneous touches, hold and release");
}

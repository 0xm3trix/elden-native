#include <asm/hwcap.h>
#include <jni.h>
#include <sys/auxv.h>

// The pinned PS4 runtime uses LDAPRB during initialization of libmain.so.
// Check the process capabilities before loading any of its C++ constructors.
JNIEXPORT jboolean JNICALL
Java_com_daedalus_eldenring_Ps4Platform_hasRcpc(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    return (getauxval(AT_HWCAP) & HWCAP_LRCPC) != 0;
}

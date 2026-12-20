#ifndef VKA_ER_LOAD_H
#define VKA_ER_LOAD_H
#include <stdint.h>

// Reuse the HUD's warning threshold with a lower recovery point. Only
// extend the deadline on a valid sample, so disabled profiling or a device
// that stops reporting headroom cannot leave a stale warning latched.
static inline uint64_t er_warm_until(uint64_t previous, uint64_t now, float headroom) {
    if (!(headroom >= 0)) return previous;
    if (headroom >= 0.85f || (previous > now && headroom >= 0.80f))
        return now + 15000000000ull;
    return 0;
}

typedef struct {
    unsigned light, heavy, missing;
    int idle, hot;
} er_load;

// The POCO KGSL path has a binary constraint. Zero returns control to Android.
// Demand can change much faster than the temperature. Keep the two decisions independent.
static inline int er_release_floor(er_load *s, double busy_ms, int cap, int thermal) {
    if (thermal >= 0) s->hot = thermal >= 2;
    double budget = 1000.0 / (cap >= 20 && cap <= 60 ? cap : 60);
    if (!(busy_ms > 0)) {
        s->light = s->heavy = 0;
        if (s->missing < 8) ++s->missing;
        if (s->missing >= 8) s->idle = 0;
    } else {
        s->missing = 0;
        if (busy_ms < budget * 0.25) {
            if (s->light < 45) ++s->light;
        } else s->light = 0;
        if (busy_ms >= budget * 0.5) {
            if (s->heavy < 2) ++s->heavy;
        } else s->heavy = 0;
        if (s->light >= 45) s->idle = 1;
        if (s->heavy >= 2) s->idle = 0;
    }
    return s->idle || s->hot;
}

// Split only after a sustained run with all three high color slots masked.
// Existing render-pass code restores every target before a subsequent write.
static inline int er_masked_run(unsigned *run, uint32_t mask, unsigned threshold) {
    if (mask & 0xfff000u) *run = 0;
    else if (*run < threshold) ++*run;
    return threshold && *run >= threshold;
}
#endif

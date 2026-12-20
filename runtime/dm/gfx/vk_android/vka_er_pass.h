#ifndef VKA_ER_PASS_H
#define VKA_ER_PASS_H
#include <stdint.h>

// Six consecutive geometry targets. Keep a prefix so shader output indices
// never move. A clear needs its target even if the first draw doesn't.
static inline unsigned er_color_count(uint32_t channels, uint32_t outputs, unsigned clear_count) {
    for (unsigned i = 6; i > clear_count; --i)
        if ((outputs & (1u << (i - 1))) && ((channels >> (4 * (i - 1))) & 15u)) return i;
    return clear_count;
}
// Only trailing unbound slots may disappear. Keep all attachment indices,
// including any color target masked by an earlier geometry split.
static inline unsigned er840_slots(unsigned flags, unsigned kind, unsigned n,
                                   unsigned bound, unsigned clears) {
    if (!(flags & kind) || !(flags & 4) || n != 8) return n;
    if (kind == 2 && !bound && !clears) return 0;
    if (kind == 1 && bound == 63 && !(clears & ~63u)) return 6;
    return n;
}
#endif

// Structural tests for the Android foliage mask rewrite. No shader pack required.
#include "../../gfx/vk_android/vka_er_foliage.h"
#include <assert.h>

int main(void) {
    assert(er_foliage_key(UINT64_C(0x77661a7c47f3ab90)));
    assert(er_foliage_key(UINT64_C(0xc9f357c54e529405)));
    assert(!er_foliage_key(UINT64_C(0xf985710a48af7e9e))); // fog
    // Minimal instruction stream for the recognizer, not a complete shader.
    uint32_t words[] = {
        0x07230203, 0x10300, 0, 32, 0,
        4u<<16|21, 1, 32, 0, 3u<<16|22, 2, 32,
        4u<<16|43, 2, 3, 0x3f000000, 4u<<16|43, 2, 4, 0x3e000000,
        5u<<16|54, 2, 5, 0, 6,
        4u<<16|61, 2, 7, 10, 5u<<16|136, 2, 8, 11, 12,
        3u<<16|247, 13, 0,
        5u<<16|133, 2, 14, 7, 4, 5u<<16|133, 2, 15, 8, 4,
        5u<<16|133, 2, 16, 7, 4, 5u<<16|133, 2, 17, 8, 4
    };
    const size_t n = sizeof(words) / sizeof(words[0]);
    size_t size = 0;
    for (size_t pairs = 1; pairs <= 2; pairs++) {
        uint32_t *out = er_foliage_spv(words, n - (2-pairs)*10, &size);
        assert(out && size > n && out[3] > words[3]);
        uint32_t x = out[size-7], y = out[size-2];
        assert(x >= words[3] && x < out[3] && y >= words[3] && y < out[3] && x != y);
        if (pairs == 2) {
            assert(out[size-17] == x && out[size-12] == y);
        }
        // Running the pass on its own output must not apply a second permutation.
        size_t ignored;
        assert(!er_foliage_spv(out, size, &ignored));
        free(out);
    }
    assert(!er_foliage_spv(words, n-1, &size));
    words[n-2] = 7; // inconsistent Y between branches
    assert(!er_foliage_spv(words, n, &size));
    words[5] = 0; // malformed instruction
    assert(!er_foliage_spv(words, n, &size));
    return 0;
}

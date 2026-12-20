#include "../../gfx/vk_android/vka_er_840.h"
#include "../../gfx/vk_android/vka_er_spv.h"
#include "../../gfx/vk_android/vka_er_stride.h"
#include "../../gfx/vk_android/vka_er_pass.h"
#include <stdio.h>
#include <assert.h>
#include "../../gfx/vk_android/vka_er_load.h"

static void test_load(void) {
    uint64_t expiry = er_warm_until(0, 100, 0.85f);
    assert(expiry == 15000000100ull);
    assert(!er_warm_until(0, 100, 0.84f));
    assert(er_warm_until(expiry, 200, 0.8f) == 15000000200ull);
    assert(er_warm_until(expiry, 200, __builtin_nanf("")) == expiry);
    assert(!er_warm_until(expiry, 200, 0.79f));
    assert(!er_warm_until(expiry, expiry, 0.83f));
    er_load s = {0};
    for (int i = 0; i < 44; i++) assert(!er_release_floor(&s, 5, 30, 0));
    assert(er_release_floor(&s, 5, 30, 0));
    assert(er_release_floor(&s, 14, 30, 0));
    assert(er_release_floor(&s, 22, 30, 0));
    assert(!er_release_floor(&s, 22, 30, 0));
    assert(er_release_floor(&s, 22, 30, 2));
    assert(er_release_floor(&s, 22, 30, -1));
    assert(!er_release_floor(&s, 22, 30, 1));
    for (int i = 0; i < 50; i++) assert(!er_release_floor(&s, 5, 60, 0));
    for (int i = 0; i < 45; i++) er_release_floor(&s, 2, 0, 0);
    for (int i = 0; i < 7; i++) assert(er_release_floor(&s, -1, 0, 0));
    assert(!er_release_floor(&s, -1, 0, 0));
    // POCO Limgrave: a brief two-draw mask precedes a high-slot write.
    // The 12th draw of the long masked run is the first safe candidate.
    unsigned run = 0;
    for (unsigned draw = 0; draw < 52; ++draw) {
        unsigned mask = (draw < 37 || draw == 39) ? 0xffffff : 0xfff;
        assert(er_masked_run(&run, mask, 12) == (draw == 51));
    }
    run = 0;
    assert(!er_masked_run(&run, 0xfff, 2));
    assert(!er_masked_run(&run, 0x800000, 2));
    assert(!er_masked_run(&run, 0xfff, 2));
    assert(er_masked_run(&run, 0xfff, 2));
    assert(!er_masked_run(&run, 0x1000, 1));
    assert(!er_masked_run(&run, 0, 0));
    for (unsigned bit = 12; bit < 24; ++bit) {
        for (int i = 0; i < 11; ++i) assert(!er_masked_run(&run, 0xff000fff, 12));
        assert(!er_masked_run(&run, 1u << bit, 12));
        assert(run == 0);
    }
    for (int i = 0; i < 11; ++i) assert(!er_masked_run(&run, 0xfff, 12));
    assert(er_masked_run(&run, 0xfff, 12));
}


static void check_bits(er_low_bits predicted, uint32_t actual) {
    assert((predicted.mask & (predicted.mask + 1)) == 0);
    assert(((predicted.value ^ actual) & predicted.mask) == 0);
}

static void test_bits(void) {
    // Perturb every unknown bit. Any bit we report as known must still
    // match the concrete result, including at unsigned wraparound.
    uint32_t x = 0x80000001u;
    for (unsigned bits = 0; bits <= 32; ++bits) {
        uint32_t mask = bits == 32 ? UINT32_MAX : (1u << bits) - 1;
        for (unsigned k = 0; k < 32; ++k) {
            x = x * 1664525u + 1013904223u;
            er_low_bits a = {x ^ ~mask, mask}, b = {k, UINT32_MAX};
            check_bits(er_bits(ER_SPV_ADD, a, b), x + k);
            check_bits(er_bits(ER_SPV_SUB, a, b), x - k);
            check_bits(er_bits(ER_SPV_MUL, b, a), x * k);
            check_bits(er_bits(ER_SPV_AND, a, b), x & k);
            check_bits(er_bits(ER_SPV_SHR, a, b), x >> k);
            check_bits(er_bits(ER_SPV_ASR, a, b), (uint32_t)((int32_t)x >> k));
            check_bits(er_bits(ER_SPV_SHL, a, b), x << k);
        }
    }
}

static void test_components(void) {
    // Scalar result IDs 1..8. The unknown vertex index is ID 2.
    uint32_t code[] = {
        0x07230203, 0x10000, 0, 16, 0,
        (4<<16)|ER_SPV_TYPE_INT, 1, 32, 0,
        (4<<16)|ER_SPV_CONSTANT, 1, 3, 48,
        (4<<16)|ER_SPV_CONSTANT, 1, 4, 2,
        (4<<16)|ER_SPV_CONSTANT, 1, 5, 3,
        (4<<16)|ER_SPV_CONSTANT, 1, 6, 0,
        (5<<16)|ER_SPV_MUL, 1, 7, 2, 3,
        (5<<16)|ER_SPV_SHR, 1, 8, 7, 4,
        (5<<16)|ER_SPV_AND, 1, 9, 8, 5,
        (6<<16)|ER_SPV_ACCESS, 10, 11, 12, 8, 9
    };
    size_t n = sizeof code / sizeof *code;
    assert(er_spv_components(code, n - 1) == 0 && code[n-1] == 9);
    assert(er_spv_components(code, n) == 1 && code[n-1] == 6 && code[n-2] == 8);
    assert(er_spv_components(code, n) == 0);
    code[12] = 12; // stride 12 permits multiple components
    code[n-1] = 9;
    assert(er_spv_components(code, n) == 0 && code[n-1] == 9);
    code[12] = 48; code[9] = (4<<16) | 50; // a specialization constant
    assert(er_spv_components(code, n) == 0 && code[n-1] == 9);
}

// A synthetic SSA chain. Include a layout with the wrong reciprocal,
// mismatched operands, a different GLSL import and a broken final word.
static void test_stride(void) {
#define OP(n, op) (((n) << 16) | (op))
#define UN(op, t, id, a) OP(4, op), t, id, a
#define BIN(op, t, id, a, b) OP(5, op), t, id, a, b
#define EXT(t, id, op, a) OP(6, 12), t, id, 5, op, a
    uint32_t code[] = {
        0x07230203, 0, 0, 64, 0,
        OP(6,11), 5, 0x4c534c47, 0x6474732e, 0x3035342e, 0,
        OP(4,21), 1, 32, 1, OP(4,21), 2, 32, 0, OP(3,22), 3, 32, OP(2,20), 4,
        UN(43,1,7,13), UN(43,1,8,-13u), UN(43,3,9,0x3d9d89d7),
        UN(43,1,10,31), UN(43,1,11,1), UN(43,1,12,0), UN(43,1,13,UINT32_MAX),
        UN(43,3,14,0), UN(43,2,15,13),
        EXT(1,20,5,6), BIN(198,1,21,6,7), UN(124,2,22,20), UN(112,3,23,22),
        BIN(194,1,24,21,10), UN(124,2,25,24), BIN(133,3,26,23,9), UN(124,1,27,25),
        UN(200,1,28,27), BIN(128,1,29,28,11), EXT(3,30,3,26), OP(7,12),3,31,5,80,30,14,
        UN(109,2,32,31), UN(124,1,33,32), BIN(132,1,34,33,8), BIN(128,1,35,34,20),
        UN(124,2,36,35), UN(112,3,37,36), BIN(133,3,38,37,9), EXT(3,39,3,38),
        OP(7,12),3,40,5,80,39,14, UN(109,2,41,40), UN(124,1,42,32), UN(124,1,43,41),
        BIN(128,1,44,42,43), BIN(132,1,45,44,8), BIN(128,1,46,45,20), UN(124,2,47,46),
        BIN(174,4,48,47,15), UN(168,4,49,48), OP(6,169),1,50,49,12,13, UN(200,1,51,50),
        BIN(128,1,52,44,51), BIN(128,1,53,52,11), BIN(198,1,54,53,29), UN(200,1,55,29),
        BIN(128,1,56,55,54), BIN(128,1,57,56,11)
    };
    size_t n = sizeof code / sizeof *code;
    assert(!er_spv_stride(code, n - 1));
    code[7]++;
    assert(!er_spv_stride(code, n));
    code[7]--;
    code[35]++;
    assert(!er_spv_stride(code, n));
    code[35]--;
    code[n-1] = 12;
    assert(!er_spv_stride(code, n));
    code[n-1] = 11;
    uint32_t copy[sizeof code / sizeof *code + 3];
    memcpy(copy, code, sizeof code);
    copy[n] = OP(3,71); copy[n+1] = 26; copy[n+2] = 0; // RelaxedPrecision
    assert(!er_spv_stride(copy, n+3));
    copy[27] = 17; copy[31] = -17u; copy[35] = 0x3d70f0ef;
    assert(!er_spv_stride(copy, n)); // unsigned correction still uses 13
    copy[59] = 17;
    assert(er_spv_stride(copy, n) == 1 && copy[n-5] == OP(5,135));
    assert(er_spv_stride(code, n) == 1);
    assert(code[n-5] == OP(5,135) && code[n-3] == 57 && code[n-2] == 6 && code[n-1] == 7);
    assert(!er_spv_stride(code, n));
#undef EXT
#undef BIN
#undef UN
#undef OP
}

static void test_840_slots(void) {
    // No skipped slot may be bound or cleared, even with sparse bindings.
    for (unsigned mode = 0; mode < 8; ++mode)
        for (unsigned kind = 0; kind <= 2; ++kind)
            for (unsigned bound = 0; bound < 256; ++bound)
                for (unsigned clears = 0; clears < 256; ++clears) {
                    unsigned n = er840_slots(mode, kind, 8, bound, clears);
                    assert(n <= 8 && ((bound | clears) >> n) == 0);
                    if (!(mode & 4) || !(mode & kind)) assert(n == 8);
                }
    assert(er840_slots(5, 1, 8, 63, 63) == 6);
    assert(er840_slots(7, 1, 3, 63, 0) == 3);
    assert(er840_slots(6, 2, 8, 0, 0) == 0);
    assert(er840_slots(7, 2, 8, 0, 1) == 8);
    assert(er840_slots(7, 1, 8, 31, 0) == 8);
}

static void test_840_shaders(void) {
    for (int kind = 1; kind <= 3; ++kind) {
        for (int alpha = 0; alpha < 8; ++alpha) {
            assert(er840_needs_late(kind, 1, alpha));
            assert(er840_needs_late(kind, 0, alpha) == (kind != 1 && alpha != 0));
        }
    }
    // Matching the word count alone must never opt a different shader in.
    static const uint32_t other[13275] = {0x07230203u, 0x00010000u, 0, 8, 0};
    const size_t sizes[] = {0, 2224, 6883, 13275, 2805, 5932, 5429};
    for (size_t i = 0; i < sizeof sizes / sizeof *sizes; ++i) {
        size_t n = 0;
        unsigned rows = 0;
        assert(!er840_rows(other, sizes[i], &n, &rows));
        assert(!er840_early(other, sizes[i], &n));
        assert(!n && !rows);
    }
}

int main(void) {
    test_840_shaders();
    test_840_slots();
    test_bits();
    test_stride();
    test_components();
    test_load();
    unsigned cases = 0;
    for (unsigned bit = 0; bit < 4; ++bit)
    for (unsigned enabled = 0; enabled < 64; ++enabled)
    for (unsigned outputs = 0; outputs < 64; ++outputs)
    for (unsigned clears = 0; clears <= 6; ++clears) {
        uint32_t mask = 0xff000000u;
        unsigned expected = clears;
        for (unsigned i = 0; i < 6; ++i) {
            if (enabled & (1u << i)) mask |= 1u << (4 * i + bit);
            if ((outputs & enabled & (1u << i)) && i >= clears) expected = i + 1;
        }
        unsigned actual = er_color_count(mask, outputs | 0xc0u, clears);
        if (actual != expected) {
            printf("mask %x outputs %x clears %u expected %u got %u\n", mask, outputs, clears, expected, actual);
            return 1;
        }
        ++cases;
    }
    printf("ER attachment selection: %u cases passed\n", cases);
    return 0;
}

#ifndef VKA_ER_STRIDE_H
#define VKA_ER_STRIDE_H
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

// A translated signed division used to choose rows in the instance tables.
// Match the complete expression by SSA dependencies, even if other loads
// are scheduled between its instructions. Only the final result is replaced.
// The two reciprocal constants underestimate 1/d even after both roundings.
// For |x| <= 2^31 the first remainder is below 1024. The second estimate is
// then exact or low by one, which the final unsigned comparison corrects.
static inline int er_stride_match(uint32_t **def, uint32_t bound, uint32_t *last, uint32_t glsl,
                                  uint32_t sint, uint32_t uint, uint32_t flt, uint32_t boolean) {
    enum { S, U, F, B, SOURCE = 38, DIV, NEG, RECIP, SHIFT, ONE, ZERO, MINUS, FZERO, UDIV, COUNT, NO = 255 };
    enum { EXT = 12, CAST = 124, TO_FLOAT = 112, TO_UINT = 109, ADD = 128, MUL = 132, FMUL = 133,
           S_DIV = 135, NOT_BOOL = 168, SELECT = 169, GE = 174, SHR = 194, XOR = 198, NOT = 200 };
    // op, result type, operand references, optional GLSL.std.450 opcode
    static const uint8_t rules[38][6] = {
        {EXT,S,SOURCE,NO,NO,5}, {XOR,S,SOURCE,DIV}, {CAST,U,0,NO}, {TO_FLOAT,F,2,NO},
        {SHR,S,1,SHIFT}, {CAST,U,4,NO}, {FMUL,F,3,RECIP}, {CAST,S,5,NO},
        {NOT,S,7,NO}, {ADD,S,8,ONE}, {EXT,F,6,NO,NO,3}, {EXT,F,10,FZERO,NO,80},
        {TO_UINT,U,11,NO}, {CAST,S,12,NO}, {MUL,S,13,NEG}, {ADD,S,14,0},
        {CAST,U,15,NO}, {TO_FLOAT,F,16,NO}, {FMUL,F,17,RECIP}, {EXT,F,18,NO,NO,3},
        {EXT,F,19,FZERO,NO,80}, {TO_UINT,U,20,NO}, {CAST,S,12,NO}, {CAST,S,21,NO},
        {ADD,S,22,23}, {MUL,S,24,NEG}, {ADD,S,25,0}, {CAST,U,26,NO},
        {GE,B,27,UDIV}, {NOT_BOOL,B,28,NO}, {SELECT,S,29,ZERO,MINUS}, {NOT,S,30,NO},
        {ADD,S,24,31}, {ADD,S,32,ONE}, {XOR,S,33,9}, {NOT,S,9,NO}, {ADD,S,35,34}, {ADD,S,36,ONE}
    };
    uint32_t types[] = {sint,uint,flt,boolean};
    uint32_t id[COUNT] = {0};
    id[37] = last[2];
    for (int i = 37; i >= 0; --i) {
        const uint8_t *rule = rules[i];
        const uint32_t *p = def[id[i]];
        unsigned args = rule[0] == SELECT ? 3 : rule[3] == NO ? 1 : 2;
        unsigned off = rule[0] == EXT ? 5 : 3;
        if (!p || p[0] != (((off + args) << 16) | rule[0]) || p[1] != types[rule[1]]) return 0;
        if (off == 5 && (p[3] != glsl || p[4] != rule[5])) return 0;
        for (unsigned j = 0; j < args; ++j) {
            uint32_t *v = &id[rule[2 + j]], value = p[off + j];
            if (!value || value >= bound || (*v && *v != value)) return 0;
            *v = value;
        }
    }
    for (int i = DIV; i <= UDIV; ++i) {
        const uint32_t *p = def[id[i]];
        uint32_t type = i == UDIV ? uint : i == FZERO || i == RECIP ? flt : sint;
        if (!p || p[0] != ((4u<<16)|43u) || p[1] != type) return 0;
    }
    uint32_t d = def[id[DIV]][3];
    if (d != 13 && d != 17) return 0;
    uint32_t expected[] = {d, 0u-d, d == 13 ? 0x3d9d89d7u : 0x3d70f0efu, 31, 1, 0, UINT32_MAX, 0, d};
    for (int i = DIV; i <= UDIV; ++i)
        if (def[id[i]][3] != expected[i-DIV]) return 0;
    last[0] = (5u<<16) | S_DIV;
    last[3] = id[SOURCE];
    last[4] = id[DIV];
    return 1;
}

static inline unsigned er_spv_stride(uint32_t *words, size_t len) {
    if (len < 5 || words[0] != 0x07230203u || !words[3] || words[3] > 131072) return 0;
    uint32_t bound = words[3], glsl = 0, si = 0, ui = 0, fp = 0, bl = 0;
    // Reject a malformed stream before changing any instruction. The
    // reciprocal calculation assumes full precision throughout.
    for (size_t i = 5; i < len; i += words[i] >> 16) {
        unsigned n = words[i] >> 16;
        if (!n || n > len - i) return 0;
        if ((words[i] & 65535u) == 71 && n >= 3 && words[i + 2] == 0) return 0;
    }
    uint32_t **def = calloc(bound, sizeof *def);
    if (!def) return 0;
    unsigned changed = 0;
    for (size_t i = 5; i < len; i += words[i] >> 16) {
        uint32_t *p = words + i, n = *p >> 16, op = *p & 65535u;
        if (op == 11 && n == 6 && !memcmp(p+2, "GLSL.std.450", 13)) glsl = p[1];
        if (op == 20 && n == 2) bl = p[1];
        if (op == 21 && n == 4 && p[2] == 32) { if (p[3]) si = p[1]; else ui = p[1]; }
        if (op == 22 && n == 3 && p[2] == 32) fp = p[1];
        if (n < 4 || p[2] >= bound || !(op == 43 || op == 12 || (op >= 109 && op <= 200))) continue;
        def[p[2]] = p;
        if (op == 128 && n == 5 && p[1] == si && glsl && ui && fp && bl)
            changed += er_stride_match(def, bound, p, glsl, si, ui, fp, bl);
    }
    free(def);
    return changed;
}
#endif

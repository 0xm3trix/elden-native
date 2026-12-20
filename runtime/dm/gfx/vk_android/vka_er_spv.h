#ifndef VKA_ER_SPV_H
#define VKA_ER_SPV_H
#include <stdint.h>
#include <stdlib.h>

// Translated shaders address uniform vec4 rows in bytes. A multiple
// of 16 plus a constant has a fixed component even if the row is dynamic.
// Track a contiguous suffix of known bits. Unhandled instructions, including
// loads, specialization constants and Phi, have no known bits.
typedef struct { uint32_t value, mask; } er_low_bits;
enum {
    ER_SPV_TYPE_INT = 21, ER_SPV_CONSTANT = 43, ER_SPV_ACCESS = 65, ER_SPV_IN_BOUNDS = 66,
    ER_SPV_COPY = 83, ER_SPV_BITCAST = 124, ER_SPV_ADD = 128, ER_SPV_SUB = 130, ER_SPV_MUL = 132,
    ER_SPV_SHR = 194, ER_SPV_ASR = 195, ER_SPV_SHL = 196, ER_SPV_AND = 199
};

static inline er_low_bits er_bits(uint32_t op, er_low_bits a, er_low_bits b) {
    er_low_bits none = {0, 0};
    if (op == ER_SPV_ADD || op == ER_SPV_SUB)
        return (er_low_bits){op == ER_SPV_ADD ? a.value + b.value : a.value - b.value, a.mask & b.mask};
    if ((op == ER_SPV_MUL || op == ER_SPV_AND) && a.mask == UINT32_MAX) {
        er_low_bits tmp = a; a = b; b = tmp;
    }
    if (b.mask != UINT32_MAX) return none;
    uint32_t k = b.value;
    if (op == ER_SPV_AND && !(k & ~a.mask)) return (er_low_bits){a.value & k, UINT32_MAX};
    if (op == ER_SPV_MUL) {
        if (!k) return (er_low_bits){0, UINT32_MAX};
        return (er_low_bits){a.value * k, ~(~a.mask << __builtin_ctz(k))};
    }
    if (k >= 32) return none;
    if (op == ER_SPV_SHL) return (er_low_bits){a.value << k, ~(~a.mask << k)};
    if (op == ER_SPV_SHR || op == ER_SPV_ASR) return (er_low_bits){a.value >> k, a.mask >> k};
    return none;
}

static inline unsigned er_spv_components(uint32_t *words, size_t len) {
    if (len < 5 || words[0] != 0x07230203u || !words[3] || words[3] > 131072) return 0;
    uint32_t bound = words[3];
    for (size_t i = 5; i < len;) {
        unsigned n = words[i] >> 16;
        if (!n || n > len - i) return 0;
        i += n;
    }
    typedef struct { er_low_bits bits; uint32_t type; } info;
    info *ids = calloc(bound, sizeof *ids);
    if (!ids) return 0;
    uint32_t types[2] = {0}, literal[2][4] = {{0}};
    unsigned changed = 0;
    for (size_t i = 5; i < len; i += words[i] >> 16) {
        uint32_t *p = words + i, n = *p >> 16, op = *p & 65535u;
        if (op == ER_SPV_TYPE_INT && n == 4 && p[2] == 32 && p[3] < 2 && p[1] < bound) {
            types[p[3]] = p[1];
            continue;
        }
        if ((op == ER_SPV_ACCESS || op == ER_SPV_IN_BOUNDS) && n >= 5) {
            uint32_t id = p[n-1];
            if (id >= bound || ids[id].bits.mask != UINT32_MAX || ids[id].bits.value > 3) continue;
            unsigned sign = ids[id].type == types[1];
            uint32_t c = literal[sign][ids[id].bits.value];
            if (c && c != id && ids[c].type == ids[id].type) { p[n-1] = c; ++changed; }
            continue;
        }
        if (n < 4 || p[2] >= bound || !p[1] || (p[1] != types[0] && p[1] != types[1])) continue;
        info *out = &ids[p[2]];
        if (op == ER_SPV_CONSTANT && n == 4) {
            out->bits = (er_low_bits){p[3], UINT32_MAX};
            if (p[3] < 4) literal[p[1] == types[1]][p[3]] = p[2];
        } else if ((op == ER_SPV_COPY || op == ER_SPV_BITCAST) && n == 4 && p[3] < bound) {
            out->bits = ids[p[3]].bits;
        } else if (n == 5 && p[3] < bound && p[4] < bound &&
                   (op == ER_SPV_ADD || op == ER_SPV_SUB || op == ER_SPV_MUL ||
                    op == ER_SPV_SHR || op == ER_SPV_ASR || op == ER_SPV_SHL || op == ER_SPV_AND)) {
            out->bits = er_bits(op, ids[p[3]].bits, ids[p[4]].bits);
        } else continue;
        out->type = p[1];
    }
    free(ids);
    return changed;
}
#endif

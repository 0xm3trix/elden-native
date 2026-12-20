#ifndef VKA_ER_840_H
#define VKA_ER_840_H
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

// Match reviewed translator output only. A different module or ABI stays on
// the ordinary path. Fingerprints cover whole modules, including decorations.
static inline uint64_t er840_tag(const uint32_t *w, size_t n) {
    uint64_t h = UINT64_C(14695981039346656037);
    for (size_t i = 0; i < n; ++i) h = (h ^ w[i]) * UINT64_C(1099511628211);
    return h;
}

// Kind 1 has no discard. Kinds 2 and 3 require an inactive alpha test.
static inline int er840_needs_late(int kind, int a2c, int alpha_func) {
    return a2c || ((kind == 2 || kind == 3) && alpha_func);
}

// The two direct-binding G-buffer shaders have no memory side effects or
// depth/sample-mask exports. Their sole kill is the SpecId 1 alpha test.
// Keep the original module for alpha testing and alpha-to-coverage.
static inline uint32_t *er840_early(const uint32_t *w, size_t n, size_t *out) {
    if (n != 5932 && n != 5429) return NULL;
    uint64_t tag = er840_tag(w, n);
    if (tag != UINT64_C(0x5ed36dab16f72965) && tag != UINT64_C(0x3cfb4909e2b943e4)) return NULL;
    for (size_t i = 5; i < n;) {
        unsigned len = w[i] >> 16;
        if (!len || len > n-i) return NULL;
        if ((w[i] & 65535) == 16 && len == 3 && w[i+2] == 7) { // OriginUpperLeft
            uint32_t *p = malloc((n+3)*sizeof *p);
            if (!p) return NULL;
            memcpy(p, w, i*4);
            p[i] = w[i]; p[i+1] = w[i+1]; p[i+2] = 9; // EarlyFragmentTests
            memcpy(p+i+3, w+i, (n-i)*4);
            *out = n+3;
            return p;
        }
        i += len;
    }
    return NULL;
}

// In these four vertex modules %4 is float, %5 vec4, %17 a Uniform
// pointer to a block containing an array of vec4s at member zero.
// Group only plain loads of all four constant lanes in one basic block.
// Preserve scalar result IDs and the order and precision of all math.
static inline uint32_t *er840_rows(const uint32_t *w, size_t n, size_t *out, unsigned *rows) {
    if (n != 2224 && n != 6883 && n != 13275 && n != 2805) return NULL;
    uint64_t tag = er840_tag(w, n);
    if (tag != UINT64_C(0xe84085af0d559fca) && tag != UINT64_C(0x2342cd15f30366ce) &&
        tag != UINT64_C(0xee28a8732c6f2362) && tag != UINT64_C(0x926504178e177791)) return NULL;
    typedef struct { unsigned block, buf, row, mask, id; } group;
    group g[64] = {0};
    unsigned ng = 0, block = 0, count = 0;
    if (!w[3] || w[3] > 65536) return NULL;
    uint8_t *ids = calloc(w[3], 1), *map = calloc(n, 1);
    uint32_t *p = NULL;
    if (!ids || !map) goto done;
    for (size_t i = 5; i < n;) {
        unsigned op = w[i] & 65535, len = w[i] >> 16;
        if (!len || len > n-i) goto done;
        if (op == 43 && len == 4 && w[i+2] < w[3] && w[i+3] < 4) ids[w[i+2]] = 1+w[i+3];
        if (op == 59 && len == 4 && w[i+1] == 17 && w[i+2] < w[3] && w[i+3] == 2) ids[w[i+2]] = 5;
        if (op == 248) block++;
        if (block && op == 65 && len == 7 && n-i >= 11 && w[i+7] == ((4u<<16)|61u) &&
            w[i+8] == 4 && w[i+10] == w[i+2] && w[i+3] < w[3] && ids[w[i+3]] == 5 &&
            w[i+4] < w[3] && ids[w[i+4]] == 1 && w[i+6] < w[3] &&
            ids[w[i+6]] && ids[w[i+6]] <= 4) {
            unsigned j = 0;
            while (j < ng && (g[j].block != block || g[j].buf != w[i+3] || g[j].row != w[i+5])) j++;
            if (j == 64) goto done;
            if (j == ng) g[ng++] = (group){block,w[i+3],w[i+5],0,0};
            g[j].mask |= 1u << (ids[w[i+6]]-1);
            map[i] = j+1;
        }
        i += len;
    }
    for (unsigned j = 0; j < ng; ++j) count += g[j].mask == 15;
    if (!count) goto done;
    // Retain the original access chains. Their result IDs may have other users.
    p = malloc((2*n + 4 + 10*count)*sizeof *p);
    if (!p) goto done;
    memcpy(p,w,20);
    size_t k = 5;
    uint32_t ptr = p[3]++;
    int declared = 0;
    for (size_t i = 5; i < n;) {
        unsigned len = w[i] >> 16;
        if (!declared && (w[i]&65535) == 54) {
            p[k++] = (4u<<16)|32; p[k++] = ptr; p[k++] = 2; p[k++] = 5;
            declared = 1;
        }
        memcpy(p+k,w+i,len*4); k+=len;
        if (map[i] && g[map[i]-1].mask == 15) {
            group *r = &g[map[i]-1];
            if (!r->id) {
                uint32_t addr = p[3]++;
                r->id = p[3]++;
                p[k++] = (6u<<16)|65; p[k++] = ptr; p[k++] = addr;
                p[k++] = r->buf; p[k++] = w[i+4]; p[k++] = r->row;
                p[k++] = (4u<<16)|61; p[k++] = 5; p[k++] = r->id; p[k++] = addr;
            }
            p[k++] = (5u<<16)|81; p[k++] = 4; p[k++] = w[i+9];
            p[k++] = r->id; p[k++] = ids[w[i+6]]-1;
            len += 4;
        }
        i += len;
    }
    *out = k; *rows = count;
done:
    free(ids); free(map);
    return p;
}
#endif

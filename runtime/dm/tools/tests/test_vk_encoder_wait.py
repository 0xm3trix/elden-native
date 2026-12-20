"""Run the production encoder ring and futex handshake on Linux; stub driver calls, Android hooks and AArch64 instructions.

By Nociif, from 71f6a73a on branch fix/mkw of inazuma2k8/BananaNative, without its DM_VK_ENC_WAKE part (not in this change).
"""
from pathlib import Path
import shutil
import sys
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]


class EncoderWait(unittest.TestCase):
    @unittest.skipUnless(shutil.which("cc"), "C compiler required")
    @unittest.skipUnless(sys.platform.startswith("linux"), "needs Linux (linux/futex.h, the encoder's futex)")
    def test_ring_sleep_flush_and_wrap(self):
        src = (ROOT / "dm/gfx/vk_android/vka_enc.c").read_text()
        ring = src[src.index("enum { RING ="):src.index("// ---------- The records:")]
        a = ring.index("static inline uint64_t wait_change(")
        b = ring.index("static uint64_t mono_ns(", a)
        # Linux x86 has no WFE: model an event-stream wake at 100 us. Keep all
        # production publication, flag/sequence ordering, futex and ring code.
        ring = ring[:a] + r'''
        static _Atomic unsigned monitor_waits;
        static inline uint64_t wait_change(_Atomic uint64_t *a, uint64_t old) {
            if (a == &g_head) atomic_fetch_add(&monitor_waits, 1);
            uint64_t v = atomic_load_explicit(a, memory_order_acquire);
            if (v == old) { struct timespec ts = {0, 100000}; nanosleep(&ts, NULL); }
            return v;
        }
        ''' + ring[b:]
        start = src.index("static void *enc_main(")
        worker = src[start:src.index("// ---------- Interface", start)]
        pre = r'''
        #define _GNU_SOURCE
        #include <assert.h>
        #include <errno.h>
        #include <linux/futex.h>
        #include <pthread.h>
        #include <sched.h>
        #include <stdatomic.h>
        #include <stdint.h>
        #include <stdio.h>
        #include <stdlib.h>
        #include <string.h>
        #include <sys/syscall.h>
        #include <time.h>
        #include <unistd.h>
        typedef void *VkCommandBuffer;
        enum { E_WRAP = 0, E_CALL = 1, E_vkCmdPipelineBarrier, E_N };
        #define VRED(...) do { fprintf(stderr, __VA_ARGS__); abort(); } while (0)
        static void vka_perf_thread(int nice) { (void)nice; }
        '''
        counters = src[src.index("static _Atomic uint32_t g_tail_every"):src.index("#define ENC_NAME")]
        counters += src[src.index("#define KADD("):start]
        driver = r'''
        static void vka_fp_host(const char *tag) { (void)tag; }
        static void crash_note(void *addr) { (void)addr; }
        static void dm_fault_explain_register(void (*fn)(void *)) { (void)fn; }
        static uint64_t enc_cnt(void) { return mono_ns(); }
        static uint64_t expected, barriers;

        static void run(const hdr *r) {
            if (r->id == E_vkCmdPipelineBarrier) { ++barriers; return; }
            const uint64_t *p = (const uint64_t *)(r + 1);
            assert(r->id == E_CALL && p[0] == expected++);
            for (unsigned i = 1; i < (r->size - sizeof *r) / sizeof *p; ++i)
                assert(p[i] == (p[0] ^ (UINT64_C(0x8123987654321000) + i)));
        }
        '''
        batch = r'''
        #define VKAPI_CALL
        typedef unsigned VkPipelineStageFlags, VkDependencyFlags;
        enum { VK_PIPELINE_STAGE_ALL_COMMANDS_BIT = 1, VK_ACCESS_MEMORY_WRITE_BIT = 2,
               VK_ACCESS_MEMORY_READ_BIT = 4, VK_STRUCTURE_TYPE_MEMORY_BARRIER = 8 };
        typedef struct { unsigned sType; void *pNext; unsigned srcAccessMask, dstAccessMask; }
            VkMemoryBarrier, VkBufferMemoryBarrier, VkImageMemoryBarrier;
        static void vka_enc_sync(void);
        #define VK_NULL_HANDLE NULL
        #define VKA_ENV(name, fallback) 1
        static struct {
            void (*vkCmdPipelineBarrier)(VkCommandBuffer, unsigned, unsigned, unsigned,
                uint32_t, const VkMemoryBarrier *, uint32_t, const VkBufferMemoryBarrier *,
                uint32_t, const VkImageMemoryBarrier *);
        } R;
        '''
        batch += src[src.index("#define CB_FIELD"):src.index("} r_bar;") + len("} r_bar;")]
        batch += "\n" + src[src.index("static inline int mine("):src.index("static void VKAPI_CALL e_vkCmdCopyBuffer(")]
        batch += src[src.index("static void er_finish_batch("):src.index("// The replay thread starts recording cb")]
        batch += src[src.index("void vka_enc_stop(void) {"):src.index("uint64_t vka_enc_total(void) {")]
        post = r'''
        static void idle(void) {
            uint64_t t0 = mono_ns();
            while (!atomic_load(&g_csleep)) {
                assert(mono_ns() - t0 < 2000000000);
                sched_yield();
            }
        }
        static void record(uint64_t seq) {
            size_t n = 64 + seq % 31 * 8;
            hdr *r = rec_alloc(E_CALL, n);
            uint64_t *p = (uint64_t *)(r + 1); p[0] = seq;
            for (unsigned i = 1; i < (n - sizeof *r) / sizeof *p; ++i)
                p[i] = seq ^ (UINT64_C(0x8123987654321000) + i);
            rec_done(n);
        }
        int main(void) {
            g_ring = malloc(RING); assert(g_ring);
            // Start at the last header in the ring. The first barrier needs wrap padding.
            VkCommandBuffer cb = g_ring;
            atomic_store(&g_ecb, cb);
            uint64_t origin = RING - sizeof(hdr);
            g_ph = g_pub = origin;
            atomic_store(&g_tail, origin);
            atomic_store(&g_head, origin);
            VkMemoryBarrier m = {8, NULL, 2, 6};
            #define BAR() e_vkCmdPipelineBarrier(cb, 1, 1, 0, 1, &m, 0, NULL, 0, NULL)
            assert(!er_full_barrier(1, 1, 1, 1, &m, 0, 0));
            assert(!er_full_barrier(1, 1, 0, 1, &m, 1, 0));
            assert(!er_full_barrier(1, 1, 0, 1, &m, 0, 1));
            assert(!er_full_barrier(1, 2, 0, 1, &m, 0, 0));
            assert(!er_full_barrier(1, 1, 0, 0, NULL, 0, 0));
            m.pNext = cb; assert(!er_full_barrier(1, 1, 0, 1, &m, 0, 0)); m.pNext = NULL;
            g_er_batch = 3;
            BAR(); BAR(); m.dstAccessMask = 4; BAR(); m.dstAccessMask = 6; BAR();
            assert(g_ph > RING);
            atomic_store(&g_tail, origin - 8);
            er_finish_batch(); assert(!barriers);
            atomic_store(&g_tail, origin);
            er_finish_batch(); vka_enc_sync();
            assert(barriers == 3 && g_ph == origin && g_pub == origin);
            assert(atomic_load(&g_head) == origin && atomic_load(&g_tail) == origin);
            g_er_batch = 0;
            BAR(); BAR(); er_finish_batch(); vka_enc_sync(); assert(barriers == 5);
            g_ph = g_pub = 0;
            atomic_store(&g_tail, 0);
            atomic_store(&g_head, 0);
            pthread_t th; assert(!pthread_create(&th, NULL, enc_main, NULL));
            idle();
            // A 200 us deadline cannot turn into 64 event-stream wakes.
            assert(atomic_load(&monitor_waits) <= 4);
            atomic_store_explicit(&g_spin_ns, 0, memory_order_relaxed);
            unsigned before = atomic_load(&monitor_waits);
            // A record below the normal batch threshold must be forced out by sync.
            g_er_batch = 3;
            BAR(); record(0); BAR(); er_finish_batch();
            assert(atomic_load(&g_head) == 0 && barriers == 5 && expected == 0);
            wait_tail(g_ph); idle();
            assert(atomic_load(&monitor_waits) == before);
            assert(barriers == 7 && expected == 1);
            // Wake a sleeping consumer with a run of batches; the flush at the wait stays mandatory.
            uint64_t seq = 1;
            for (; seq < 500; seq++) record(seq);
            wait_tail(g_ph); idle();
            // Publishing the end of a batch should park the worker there
            // even with a long spin deadline. A subsequent batch wakes it.
            atomic_store(&g_spin_ns, 100000000);
            record(seq++);
            atomic_store(&g_park_at, g_ph);
            before = atomic_load(&monitor_waits);
            wait_tail(g_ph); idle();
            assert(atomic_load(&monitor_waits) == before);
            atomic_store(&g_spin_ns, 0);
            // Many transitions between idle, publishing, and producer tail waits.
            g_batch = 0;
            for (; seq < 20000; seq++) {
                if (!(seq % 97)) atomic_store_explicit(&g_spin_ns, seq % 2 ? 200000 : 0, memory_order_relaxed);
                record(seq);
                if (!(seq % 7)) wait_tail(g_ph);
            }
            // Fill past ring capacity with pending unpublished data: rec_alloc must
            // flush before waiting for room. Unequal record sizes force wrap padding.
            g_batch = RING * 2;
            for (; seq < 250000; seq++) record(seq);
            wait_tail(g_ph); idle();
            assert(atomic_load(&g_tail) == g_ph && expected == seq && g_ph > RING * 4);
            // Alternate live flags while a real consumer drains published records.
            // Ordinary barriers may finish inline, callbacks must go to the worker.
            g_batch = 4096;
            uint64_t want = barriers;
            for (unsigned j = 0; j < 4096; ++j) {
                atomic_store(&g_ecb, cb);
                g_er_batch = j % 4;
                uint64_t last_head = atomic_load(&g_head);
                BAR(); BAR(); want += (g_er_batch & 1) ? 1 : 2;
                if (j % 7 == 0) {
                    record(seq++); BAR(); want++;
                }
                if (j % 13 == 0) {
                    vka_enc_sync(); BAR(); want++;
                }
                if (j % 17 == 0) {
                    m.dstAccessMask = 4;
                    for (int k = 0; k < 60; ++k) BAR();
                    m.dstAccessMask = 6; want += 60;
                }
                vka_enc_stop();
                assert(!atomic_load(&g_ecb) && !g_full_end);
                assert(expected == seq && barriers == want);
                assert(g_ph == atomic_load(&g_head) && g_ph == atomic_load(&g_tail));
                if (j % 7 && j % 13 && j % 17)
                    assert((last_head == g_ph) == !!(g_er_batch & 2));
            }
            puts("production ring: deadlines, zero spin, sleep/wake, flush, capacity and wrap passed");
            return 0;
        }
        '''
        with tempfile.TemporaryDirectory() as tmp:
            source = Path(tmp) / "encoder.c"
            binary = Path(tmp) / "encoder"
            source.write_text(pre + ring + counters + driver + worker + batch + post)
            subprocess.run(["cc", "-O2", "-g", "-std=c11", "-Wall", "-Wextra",
                            "-Wno-unused-function", "-Wno-unused-variable", "-Werror",
                            "-pthread", "-fsanitize=address,undefined", str(source), "-o", str(binary)], check=True)
            subprocess.run([str(binary)], timeout=20, check=True)


if __name__ == "__main__":
    unittest.main()

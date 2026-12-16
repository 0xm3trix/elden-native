# Odin 3 graphics budget, specific to the NUP main build.
# Keep the combined Pool 1 + Pool 3 size strictly at 2688 MiB (0xa8000000) so
# Elden Ring's parent graphics arena initializes cleanly (exceeding 2688 MiB
# crashes at main+0x2a697c8). DM_ER_TRACE showed Pool 3 hitting 1791.12/1792 MiB
# (0.88 MiB free) in Limgrave + Torrent cutscene; shift 240 MiB from Pool 1 -> Pool 3
# (656 + 2032 = 2688 MiB, keeping Pool 3 < 2 GiB at 0x7f000000).
CUTS = {'ae47a0f46afa8322153bc8541855a908': [
    (0x2a69608, '0f00b152', '0f20a552', 'Graphics pool 1 default: 2176 to 656 MiB'),
    (0x2a6966c, '0c00a452', '0ce0af52', 'Graphics pool 3 default: 512 to 2032 MiB'),
]}
BINDING = [dict(what='Graphics pool defaults', now='build', goal='unreviewed',
                purpose='Texture allocation for New Game',
                why='Measured pool sizes and this build-specific initializer.')]


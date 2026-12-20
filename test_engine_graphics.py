import struct
import unittest
from engine_graphics import decode, report, verify_trial


def lines(address, data):
    for offset in range(0, len(data), 16):
        words = struct.unpack_from("<4I", data, offset)
        text = " ".join(f"{w:08x}" for w in words)
        yield f"[dm] DM_CTL: peek {address+offset:#x}: 0 0 0 0 ({text})"


def sample(index=3):
    header = bytearray(80)
    struct.pack_into("<I", header, 20, index)
    struct.pack_into("<QQ", header, 64, 0x2000, 0x3000)
    table = bytearray(0x470)
    applied = bytearray(240)
    for i in range(5):
        table[0xf8+i*28] = i
    applied[0x34] = 2
    return [*lines(0x1000, header), *lines(0x2000, table), *lines(0x3000, applied)]


class TestGraphics(unittest.TestCase):
    def test_distinguish_selected_and_applied(self):
        result = list(report(*decode(sample())))
        self.assertIn("index=3 applied matches=2", result[5])
        self.assertIn("index=0 applied matches=", next(s for s in result if s.startswith("Effect")))

    def test_verify_trial(self):
        after = decode(sample())
        i, t, a = after
        before = i, t, a[:0x34] + bytes([3]) + a[0x35:]
        verify_trial(before, after, "Shadow")
        for bad in (before, (i, t, None), (i, t, a[:-1]+bytes([1])),
                    (i, t[:-1], a), (i[:-1], t, a)):
            with self.assertRaises(ValueError):
                verify_trial(before, bad, "Shadow")

    def test_missing_applied(self):
        self.assertIn("unverified", list(report(*decode(sample()[:76])))[5])

    def test_invalid(self):
        for bad in (sample(5), sample()[:-1], sample()[::-1], sample()+sample(),
                    sample()[:5]+sample()[6:]+["DM_CTL: peek 0x1000: not readable"]):
            with self.assertRaises(ValueError):
                decode(bad)

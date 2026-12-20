from pathlib import Path
import runpy
import unittest


gpu = runpy.run_path(str(Path(__file__).with_name("gpu-steps.py")))
area = gpu["pass_area"]


class PassAreaTest(unittest.TestCase):
    def test_group_full_and_bounded(self):
        label = "1920x864x1 c0:64 c1:37 c2:43 d:129"
        self.assertEqual(area("; pass " + label + "; 10v"), (label, 1658880, 1658880))
        region = "; pass 1920x864x1 area:1184x544 c0:64 c1:37 c2:43 d:129; 10v"
        self.assertEqual(area(region), (label, 1658880, 644096))

    def test_layers_and_clear(self):
        self.assertEqual(area("; pass 256x128x4 area:128x64 d:124C"),
                         ("256x128x4 d:124C", 131072, 32768))

    def test_other_steps_and_invalid_extents(self):
        for desc in ("; 0v 0m 1c", "; pass 80x40x1 area:81x40 d:124", "; pass 64x32x0 c0:1"):
            self.assertIsNone(area(desc))


class ImageDependencyTest(unittest.TestCase):
    first = "ER images 1 frame 8 #0 pass 17 C a targets 0 0 0 masks 00 dw 0 i123 i123 i0"
    second = "ER images 1 frame 8 #1 pass 18 D b targets 42 43 44 masks 0f dw 0 t123 t123 t0"
    third = "ER images 1 frame 8 #2 pass 19 D c targets 0 0 0 masks 00 dw 0 t42 t43 t44"

    def test_order_masks_and_duplicate_bindings(self):
        self.assertEqual(list(gpu["image_dependencies"]([self.first, self.second, self.third])), [
            ("8", "123", "storage", "a", "17", "D", "b", "18"),
            ("8", "42", "attachment", "b", "18", "D", "c", "19")])

    def test_trace_boundaries(self):
        for old, new in (("frame 8", "frame 9"), ("images 1", "images 2"), ("#1", "#2")):
            self.assertFalse(list(gpu["image_dependencies"]([self.first, self.second.replace(old, new)])))


class VertexReplayTest(unittest.TestCase):
    header = "rt log pass 12 begin: frame 15 64x32x1, 0 late clears: depth serial 9 VkFormat 129"
    pre = "rt log draw 1: vertex abc fragment 000 prim 4 count 21 instances 2 indirect 0; cull 2 depth test 1 write 1 op 6 clamp 1"
    color = pre.replace("fragment 000", "fragment def").replace("write 1 op 6", "write 0 op 2")
    attr = "rt log draw 1 vertices: attribute 0 buffer 0xaa; 21 vertices read: min 1 max 2; raw 1234"

    def test_consume_once(self):
        lines = [self.header, self.pre, self.attr, self.header, self.color, self.attr, self.color, self.attr]
        self.assertEqual(list(gpu["vertex_replays"](lines)), [("15", "abc", 42)])

    def test_mismatch(self):
        for a,b in (("frame 15","frame 16"),("serial 9","serial 4"),("1234","abcd"),
                    ("op 2","op 6"),("count 21","count 15"),("indirect 0","indirect 1")):
            lines = [self.header, self.pre, self.attr] + [x.replace(a,b) for x in (self.header,self.color,self.attr)]
            self.assertFalse(list(gpu["vertex_replays"](lines)))


class StepMatchTest(unittest.TestCase):
    def test_unique_step_after_settling(self):
        import argparse
        import contextlib
        import io
        import tempfile

        log = ["ctl: env TEST=1 applied at frame 8"]
        for frame, counts in [(8, [28]), (9, [28]), (10, [28, 28]), (11, [27]), (12, [28, 400])]:
            log.append(f"gpu prof: frame {frame}: 3 timestamps, {len(counts)} ms GPU")
            for i, count in enumerate(counts):
                log.append(f"gpu prof: step #{i} 1 ms: test, {count} draws, 0 ops; pass geometry;")
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "trial.log"
            path.write_text("\n".join(log), encoding="utf8")
            args = argparse.Namespace(log=path, compare="TEST", first=0, last=20, areas=False,
                                      target="geometry", match_draws=28, settle=2)
            report = io.StringIO()
            with contextlib.redirect_stdout(report):
                gpu["report_comparison"](argparse.ArgumentParser(), args)
            self.assertEqual(report.getvalue().splitlines()[-1].split(), ["1","1.00","28.0","1.000","1.000","1"])

import contextlib
import io
from pathlib import Path
import runpy
import tempfile
import unittest


module = runpy.run_path(str(Path(__file__).with_name("frame-report.py")))
summarize = module["summarize"]


def frame(number):
    return (f"ctl: capture frame {number}: 25.0 ms, 12 draws (0 skipped), "
            "3 render passes, 4 full barriers, 0 clears / copies, "
            "2 submissions; recording 10.0 ms, GPU 20.0 ms\n")


def capture(body):
    return "ctl: capture of frames 7-8 begins\n" + body + "ctl: capture done\n"


def summary(log):
    with tempfile.TemporaryDirectory() as folder:
        path = Path(folder) / "test.log"
        path.write_text(log, encoding="utf-8")
        with contextlib.redirect_stdout(io.StringIO()) as output:
            summarize(path)
        return output.getvalue()


class FrameReportTest(unittest.TestCase):
    def test_live_metrics(self):
        match = module["FRAME"].search(frame(7))
        self.assertEqual(tuple(map(float, match.groups())), (25, 12, 0, 3, 4, 2, 10, 20))

    def test_separate_limits(self):
        sample = capture(frame(7) + frame(8))
        report = summary("main: frame limit 30 fps\n" + sample +
                         "main: frame limit 60 fps\n" + sample + sample)
        self.assertIn("limit=30: 2 frames", report)
        self.assertIn("Combined 2 captures limit=60: 4 frames, 40.00 fps", report)
        self.assertEqual(report.count("Combined"), 1)

    def test_exclude_invalid_samples_and_recover(self):
        for body in (frame(7), frame(7) * 2, frame(8) + frame(7),
                     frame(7) + "main: frame limit 60 fps\n" + frame(8),
                     frame(7) + "ctl: env DM_ER_MASK_SPLIT=0 applied at frame 7\n" + frame(8)):
            with self.subTest(body=body):
                report = summary(capture(body) + capture(frame(7) + frame(8)))
                self.assertIn("Excluded", report)
                self.assertEqual(report.count("frame p50"), 1)

    def test_phase_timings(self):
        suffix = "; slot 3.1, join 0, lock 0.3, submit 2.0, present 7.5 ms"
        first = frame(7).strip() + suffix + "\n"
        last = frame(8).strip().replace("25.0 ms", "41.0 ms") + suffix.replace("3.1", "5.1")
        report = summary(capture(first + last + "\n"))
        self.assertIn("slot 4.100/5.100/5.100", report)
        self.assertIn("present 7.500/7.500/7.500", report)
        self.assertNotIn("overlapping", summary(capture(first + frame(8))))

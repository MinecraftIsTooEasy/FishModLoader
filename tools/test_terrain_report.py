import csv
import tempfile
import unittest
from pathlib import Path

import terrain_report


class TerrainReportTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.folder = Path(temp.name)
        self.rows = []
        for i in range(1, 6):
            self.rows.append(dict(group=1, frame=i, route_tick=i, wall_ns=10_000_000, chunk_calls=2,
                                  chunk_ns=1000, thread_cpu_ns=-1, backlog=0, updated=1, gpu_ns=10,
                                  record_ns=500, submit_ns=40, acquire_ns=20, chunk_replay_ns=300,
                                  oldest_pending_ns=0, interrupted=0, publication=i - int(i >= 3),
                                  dropped=int(i >= 3), loop_to_publish_ns=i * 1_000_000 if i != 3 else -1))

    def save(self):
        for name in ("frames.csv", "trace.csv"):
            with (self.folder / name).open("w", newline="") as f:
                output = csv.DictWriter(f, fieldnames=self.rows[0])
                output.writeheader()
                output.writerows(self.rows)

    def test_window_publication_is_independent_of_loop_count(self):
        self.save()
        row = terrain_report.summarize(self.folder, None)
        self.assertEqual(row["FPS"], 100)
        self.assertEqual(row["published/s"], 75)
        self.assertEqual(row["drops"], 1)
        self.assertEqual(row["latency_samples"], 4)
        self.assertEqual(row["loop_to_publish_p95_ms"], 5)

    def test_incomplete_tick_range(self):
        self.save()
        with self.assertRaises(ValueError):
            terrain_report.summarize(self.folder, (0, 4))

    def test_group_boundary(self):
        self.rows[-1]["group"] = 2
        self.save()
        with self.assertRaises(ValueError):
            terrain_report.summarize(self.folder, None)

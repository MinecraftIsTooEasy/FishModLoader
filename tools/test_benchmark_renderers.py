"""Check the offline renderer comparison without a desktop or game installation."""

import csv
from contextlib import redirect_stdout
import io
from pathlib import Path
import shutil
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import benchmark_renderers as bench


class RendererComparisonTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.session = Path(tmp.name)
        for backend in bench.BACKENDS:
            folder = self.session / "travel1" / backend
            folder.mkdir(parents=True)
            mode = "GL swap interval" if backend == "OpenGL" else "Vulkan present mode"
            (folder / "profile.txt").write_text(
                f"Framebuffer 854x480, {mode} 0, order capped, detail true\n"
                "Route travel, terrain only true\nTexture staging (pooled)\n")
            header = ("frame,loop,submission,scene_loop,route_tick,wall_ns,thread_cpu_ns,gpu_ns,"
                      "chunk_ns,backlog,updated,state_requested,state_emitted,group,mode,interrupted\n")
            frames = "".join(f"{i},{i},{i},{i-1},{i},{i*1000000},-1,-1,{i*1000000},0,1,5,2,1,capped,0\n"
                             for i in range(1, 101))
            for name in ("frames.csv", "trace.csv"):
                (folder / name).write_text(header + frames)

    def test_frame_statistics(self):
        _, report = bench.summarize(self.session, "travel", 1, 100, None)
        row = next(csv.DictReader(report.splitlines()))
        self.assertEqual([float(row[key]) for key in (
            "P50_ms", "P95_ms", "P99_ms", "1%_low_FPS", "tail_chunk_ms")], [50, 95, 99, 10, 98])
        self.assertEqual(row["CPU_P50_ms"], "")
        self.assertEqual(row["GPU_samples"], "0")

    def test_common_interval(self):
        _, report = bench.summarize(self.session, "travel", 1, 100, (20, 60))
        for row in csv.DictReader(report.splitlines()):
            self.assertEqual(row["frames"], "40")
            self.assertEqual(float(row["P50_ms"]), 39)
        with self.assertRaisesRegex(ValueError, "not covered"):
            bench.summarize(self.session, "travel", 1, 100, (20, 120))

    def test_mismatched_trace(self):
        path = self.session / "travel1/Vulkan/trace.csv"
        path.write_text(path.read_text().replace("1000000,", "2000000,"))
        with self.assertRaisesRegex(ValueError, "matching the trace"):
            bench.summarize(self.session, "travel", 1, 100, None)

    def test_mismatched_framebuffer(self):
        path = self.session / "travel1/OpenGL/profile.txt"
        path.write_text(path.read_text().replace("854x480", "1708x960"))
        with self.assertRaisesRegex(ValueError, "sizes differ"):
            bench.summarize(self.session, "travel", 1, 100, None)

    def test_alternating_launches_preserve_each_capture(self):
        save = self.session / "fixed save"
        save.mkdir()
        (save / "level.dat").touch()
        calls = []
        for backend in bench.BACKENDS:
            folder = self.session / f"build/world/benchmark{backend}Terrain"
            shutil.copytree(self.session / "travel1" / backend, folder)
            (folder / "screenshots").mkdir()

        def run(args, cwd, check):
            if "worldprobe.CompareWorld" in args:
                calls.append("compare")
                self.assertEqual([Path(p).parent.name for p in args[-2:]], list(bench.BACKENDS))
                return
            task = next(arg for arg in args if arg.startswith("benchmark"))
            calls.append(task)
            (cwd / "build/world" / task / "screenshots/shot.png").write_text(str(len(calls)))

        with patch.object(bench, "ROOT", self.session), patch.object(bench.subprocess, "run", run), \
                redirect_stdout(io.StringIO()):
            archive = bench.collect(save, "travel", 2, 100, False, True)
        gl, vk = ("benchmark" + b + "Terrain" for b in bench.BACKENDS)
        self.assertEqual(calls, [gl, vk, "compare", vk, gl, "compare"])
        self.assertEqual((archive / "travel1/OpenGL/terrain.png").read_text(), "1")
        self.assertEqual((archive / "travel2/OpenGL/terrain.png").read_text(), "5")

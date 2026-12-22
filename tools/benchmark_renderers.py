"""Run matched FishLoader terrain benchmarks. Requires Python 3.9+ and JDK 25."""

import argparse
import csv
import io
import math
import os
from pathlib import Path
import re
import shutil
from statistics import median
import subprocess
import tempfile


ROOT = Path(__file__).resolve().parents[1]
BACKENDS = ("OpenGL", "Vulkan")


def collect(save, route, runs, frames, hidpi, offline):
    save = save.resolve()
    if not (save / "level.dat").is_file():
        raise ValueError(f"Missing level.dat in {save}")
    for backend in BACKENDS:
        if save.is_relative_to((ROOT / f"build/world/benchmark{backend}Terrain").resolve()):
            raise ValueError("Keep the source save outside both benchmark directories")
    reports = ROOT / "build/reports/vulkan"
    reports.mkdir(parents=True, exist_ok=True)
    session = Path(tempfile.mkdtemp(prefix="terrain-", dir=reports))
    print(f"Reports in {session}", flush=True)
    wrapper = [str(ROOT / "gradlew.bat")] if os.name == "nt" else ["bash", "gradlew"]
    if offline:
        wrapper.append("--offline")
    for i in range(1, runs + 1):
        order = BACKENDS if i % 2 else reversed(BACKENDS)
        for backend in order:
            task = f"benchmark{backend}Terrain"
            target = session / f"{route}{i}" / backend
            target.mkdir(parents=True)
            print(f"Pair {i}/{runs}  {backend}", flush=True)
            subprocess.run([*wrapper, task, f"-PworldFixture={save}", "-PprofileWorld=capped",
                            f"-PprofileRoute={route}", f"-PprofileFrames={frames}",
                            f"-Phidpi={str(hidpi).lower()}"], cwd=ROOT, check=True)
            for name in ("frames.csv", "trace.csv", "profile.txt"):
                shutil.copyfile(ROOT / "build/world" / task / name, target / name)
            shots = list((ROOT / "build/world" / task / "screenshots").glob("*.png"))
            if len(shots) != 1:
                raise ValueError(f"Expected one terrain screenshot for {task}")
            shutil.copyfile(shots[0], target / "terrain.png")
        pair = session / f"{route}{i}"
        java = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if os.getenv("JAVA_HOME") else "java"
        subprocess.run([java, "-Djava.awt.headless=true", "-cp", "build/classes/java/smokeTest",
                        "worldprobe.CompareWorld", *(str(pair / b / "terrain.png") for b in BACKENDS)],
                       cwd=ROOT, check=True)
    return session


def read_run(folder, route, count):
    profile = (folder / "profile.txt").read_text(encoding="utf-8")
    mode = "GL swap interval" if folder.name == "OpenGL" else "Vulkan present mode"
    size = re.search(rf"Framebuffer (\d+x\d+), {mode} \S+, order capped, detail true", profile)
    if not size or f"Route {route}, terrain only true" not in profile or "Budget yields" in profile:
        raise ValueError(f"Unexpected benchmark configuration in {folder}")
    if folder.name == "Vulkan" and "Texture staging (pooled)" not in profile:
        raise ValueError(f"Expected pooled uploads in {folder}")

    with (folder / "frames.csv").open(newline="") as source:
        rows = list(csv.DictReader(source))
    with (folder / "trace.csv").open(newline="") as trace:
        selected = (r for r in csv.DictReader(trace) if r["group"] != "0")
        if len(rows) != count or rows != list(selected):
            raise ValueError(f"Expected {count} frames matching the trace in {folder}")
    previous = None
    for i, row in enumerate(rows):
        ids = tuple(int(row[k]) for k in ("frame", "loop", "submission"))
        if (row["group"] != "1" or row["mode"] != "capped" or row["interrupted"] != "0"
                or int(row["scene_loop"]) != int(row["loop"]) - 1 or int(row["wall_ns"]) <= 0
                or (previous and any(a <= b for a, b in zip(ids, previous)))):
            raise ValueError(f"Invalid frame {i + 1} in {folder}")
        previous = ids
    if folder.name == "Vulkan":
        emitted = sum(int(r["state_emitted"]) for r in rows)
        requested = sum(int(r["state_requested"]) for r in rows)
        if not 0 < emitted < requested:
            raise ValueError(f"Expected state reuse in {folder}")
    return size[1], rows


def measurements(rows):
    # Match WorldProfile's nearest-rank percentiles within each launch.
    def percentile(values, fraction):
        return values[math.ceil(len(values) * fraction) - 1]

    count = len(rows)
    wall = sorted(int(r["wall_ns"]) for r in rows)
    seconds = sum(wall) / 1e9
    slow = wall[-math.ceil(count * .01):]
    tail = sorted(rows, key=lambda r: -int(r["wall_ns"]))[:math.ceil(count * .05)]
    cpu = sorted(int(r["thread_cpu_ns"]) for r in rows if int(r["thread_cpu_ns"]) >= 0)
    queue = sorted(int(r["backlog"]) for r in rows)
    return {
        "frames": count,
        "FPS": count / seconds,
        "P50_ms": percentile(wall, .50) / 1e6,
        "P95_ms": percentile(wall, .95) / 1e6,
        "P99_ms": percentile(wall, .99) / 1e6,
        "1%_low_FPS": len(slow) * 1e9 / sum(slow),
        "over_16.67ms_pct": 100 * sum(t > 16_666_666 for t in wall) / count,
        "CPU_P50_ms": percentile(cpu, .50) / 1e6 if len(cpu) == count else None,
        "updates/s": sum(int(r["updated"]) for r in rows) / seconds,
        "P95_queue": percentile(queue, .95),
        "peak_queue": queue[-1],
        "tail_chunk_ms": percentile(sorted(int(r["chunk_ns"]) for r in tail), .50) / 1e6,
        "GPU_samples": sum(int(r["gpu_ns"]) > 0 for r in rows),
    }


def summarize(session, route, runs, frames, ticks):
    results = {backend: [] for backend in BACKENDS}
    sizes = set()
    for i in range(1, runs + 1):
        for backend in BACKENDS:
            folder = session / f"{route}{i}" / backend
            size, rows = read_run(folder, route, frames)
            sizes.add(size)
            if ticks:
                start, end = ticks
                if float(rows[0]["route_tick"]) > start or float(rows[-1]["route_tick"]) < end:
                    raise ValueError(f"Tick range not covered by {folder}")
                rows = [r for r in rows if start <= float(r["route_tick"]) < end]
                if not rows:
                    raise ValueError(f"No frames in tick range in {folder}")
            results[backend].append(measurements(rows))
    if len(sizes) != 1:
        raise ValueError(f"Framebuffer sizes differ: {sizes}")
    output = io.StringIO()
    writer = csv.writer(output, lineterminator="\n")

    def write(backend, label, values):
        writer.writerow([backend, label, *(round(v, 3) if v is not None else "" for v in values)])

    writer.writerow(["backend", "run", *results["OpenGL"][0]])
    for backend, samples in results.items():
        for i, sample in enumerate(samples, 1):
            write(backend, i, sample.values())
        columns = zip(*(s.values() for s in samples))
        summary = [median(values) if None not in values else None for values in columns]
        write(backend, "median", summary)
    return sizes.pop(), output.getvalue()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--save", type=Path, help="Fixed R196 save directory")
    source.add_argument("--summarize", type=Path, help="Recheck an existing session without launching the game")
    parser.add_argument("--route", choices=("travel", "static", "turn"), default="travel")
    parser.add_argument("--runs", type=int, default=3, help="Independent launches per backend")
    parser.add_argument("--frames", type=int, default=3000)
    parser.add_argument("--ticks", nargs=2, type=int, metavar=("START", "END"),
                        help="Compare only the shared camera interval [START, END)")
    parser.add_argument("--hidpi", action="store_true")
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args()
    if args.runs < 1 or not 100 <= args.frames <= 30000:
        parser.error("Use at least one run and 100 to 30000 frames")
    if args.ticks and not 0 <= args.ticks[0] < args.ticks[1]:
        parser.error("Expected 0 <= START < END")
    try:
        session = args.summarize or collect(args.save, args.route, args.runs, args.frames, args.hidpi, args.offline)
        size, report = summarize(session, args.route, args.runs, args.frames, args.ticks)
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"Benchmark failed. {error}\n")
    if args.save:
        (session / "summary.csv").write_text(report, encoding="utf-8")
    print(f"{args.route}  {size}  {args.frames} frames per run, ticks {args.ticks or 'all'}")
    print(report, end="")


if __name__ == "__main__":
    main()

"""Summarize one or more archived Gradle runs, optionally over a common tick interval."""
import argparse
import csv
import math
from pathlib import Path
import sys

from benchmark_renderers import measurements


def summarize(folder, ticks):
    with (folder / "frames.csv").open(newline="") as source:
        rows = list(csv.DictReader(source))
    with (folder / "trace.csv").open(newline="") as source:
        if rows != [r for r in csv.DictReader(source) if r["group"] != "0"]:
            raise ValueError(f"Trace mismatch in {folder}")
    if ticks:
        start, end = ticks
        if not float(rows[0]["route_tick"]) <= start < end <= float(rows[-1]["route_tick"]):
            raise ValueError(f"Tick range not covered by {folder}")
        rows = [r for r in rows if start <= float(r["route_tick"]) < end]
    if len({r["mode"] for r in rows}) != 1 or any(int(r["interrupted"]) for r in rows):
        raise ValueError(f"Mixed pacing modes or interrupted samples in {folder}")
    result = measurements(rows)
    tail = sorted(rows, key=lambda r: -int(r["wall_ns"]))[:math.ceil(len(rows) * .01)]
    result["slow_multiple_batches_pct"] = 100 * sum(int(r["chunk_calls"]) > 1 for r in tail) / len(tail)
    for key in ("record_ns", "submit_ns", "acquire_ns", "chunk_replay_ns", "oldest_pending_ns", "gpu_ns"):
        values = sorted(int(r[key]) for r in rows if int(r[key]) >= 0)
        for pct in (50, 99):
            result[f"{key[:-3]}_p{pct}_ms"] = values[math.ceil(len(values) * pct / 100) - 1] / 1e6 if values else None
    result["published/s"] = (int(rows[-1]["publication"]) - int(rows[0]["publication"])) * 1e9 / sum(
        int(r["wall_ns"]) for r in rows[1:])
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", type=Path, nargs="+")
    parser.add_argument("--ticks", nargs=2, type=int)
    args = parser.parse_args()
    writer = csv.writer(sys.stdout)
    for i, folder in enumerate(args.archives):
        data = summarize(folder, args.ticks)
        if i == 0:
            writer.writerow(["archive", *data])
        writer.writerow([folder.name, *(round(v, 3) if v is not None else "" for v in data.values())])

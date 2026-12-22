"""Rehearse a Maven release into a private directory and test failure paths."""
from pathlib import Path
from shutil import copytree, ignore_patterns
import sys
from tempfile import TemporaryDirectory
from unittest import TestCase
from unittest.mock import patch

from publish import deploy


def check(root, version):
    stage = copytree("build/distributions", root / "stage", ignore=ignore_patterns("*.sha256"))
    repo = root / "repository"
    deploy(stage, version, repo)
    bridge = repo / "org/moddedmite/FishLoader" / version / f"FishLoader-{version}-lwjgl3.jar"
    test = TestCase()
    with patch("publish.subprocess.run", side_effect=AssertionError("unexpected write")):
        deploy(stage, version, repo)
        bridge.write_bytes(b"changed")
        with test.assertRaisesRegex(ValueError, "overwrite"):
            deploy(stage, version, repo)
        bridge.unlink()
        with test.assertRaisesRegex(ValueError, "incomplete"):
            deploy(stage, version, repo)
        (stage / bridge.name).write_bytes(b"tampered")
        with test.assertRaisesRegex(ValueError, "SHA256SUMS"):
            deploy(stage, version, repo)
        (stage / "game.jar").touch()
        with test.assertRaisesRegex(ValueError, "Unexpected"):
            deploy(stage, version, repo)


if __name__ == "__main__":
    with TemporaryDirectory(dir="build") as temp:
        check(Path(temp).resolve(), sys.argv[1])
    print("FishLoader publication checks passed")

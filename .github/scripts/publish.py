"""Deploy one verified FishLoader version with its matching bridge and sources."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import urllib.error
import urllib.request

RELEASES = "https://maven.limingzxc.top/repository/maven-releases/"


def read(repo, name):
    if isinstance(repo, Path):
        try:
            return (repo / name).read_bytes()
        except FileNotFoundError:
            return None
    try:
        with urllib.request.urlopen(repo + name, timeout=30) as response:
            if response.status != 200:
                raise RuntimeError(f"Unexpected HTTP {response.status} for {name}")
            return response.read()
    except urllib.error.HTTPError as error:
        if error.code != 404:
            raise
        return None


def deploy(stage, version, repo):
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version):
        raise ValueError("Expected a stable FishLoader version")
    base = f"fishloader-{version}"
    paths = [base + ext for ext in (".jar", "-sources.jar", "-lwjgl3.jar", "-lwjgl3-sources.jar", ".pom")]
    allowed = set(paths) | {"SHA256SUMS"}
    actual = {path.name for path in stage.iterdir()}
    if (actual not in (allowed, allowed | {name + ".sha256" for name in paths})
            or any(path.is_symlink() or not path.is_file() for path in stage.iterdir())):
        raise ValueError("Unexpected FishLoader release files")
    data = {name: (stage / name).read_bytes() for name in paths}
    sums = "".join(f"{hashlib.sha256(content).hexdigest()}  {name}\n" for name, content in data.items())
    if (stage / "SHA256SUMS").read_text(encoding="utf-8") != sums:
        raise ValueError("FishLoader publication does not match SHA256SUMS")

    def present():
        files = [read(repo, f"org/moddedmite/fishloader/{version}/{name}") for name in paths]
        if all(item is None for item in files):
            return False
        if files != list(data.values()):
            raise ValueError(f"Refusing to overwrite a changed or incomplete FishLoader {version}")
        return True

    if present():
        print(f"FishLoader {version} already matches all five files")
        return
    jar, sources, bridge, bridge_sources, pom = (stage / name for name in paths)
    url = repo.as_uri() if isinstance(repo, Path) else repo
    subprocess.run([
        "mvn", "-B", "-ntp", "org.apache.maven.plugins:maven-deploy-plugin:3.1.4:deploy-file",
        "-DrepositoryId=moddedmite", f"-Durl={url}", f"-Dfile={jar}", f"-DpomFile={pom}",
        f"-Dsources={sources}", f"-Dfiles={bridge},{bridge_sources}",
        "-Dclassifiers=lwjgl3,lwjgl3-sources", "-Dtypes=jar,jar",
    ], check=True)
    if not present():
        raise RuntimeError(f"Cannot read back FishLoader {version}")
    print(f"Published and verified FishLoader {version}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("version")
    parser.add_argument("--stage", type=Path, default=Path("build/distributions"))
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--local-repository", type=Path)
    mode.add_argument("--publish", action="store_true")
    args = parser.parse_args()
    if args.publish:
        if (os.environ.get("GITHUB_EVENT_NAME") != "workflow_dispatch"
                or os.environ.get("GITHUB_REF") != "refs/tags/v" + args.version):
            parser.error("Run the manual release workflow on the matching FishLoader tag")
        if not all(os.environ.get(key) for key in ("MAVEN_USERNAME", "MAVEN_PASSWORD")):
            parser.error("Missing ModdedMITE release credentials")
    deploy(args.stage.resolve(), args.version, RELEASES if args.publish else args.local_repository.resolve())

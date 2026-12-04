#!/usr/bin/env python3
"""Link an Apple framework of the pixel modules from the klibs that the Kotlin Toolchain writes.

The Kotlin Toolchain compiles a library to klibs, but it links no Apple framework. This script runs the
Kotlin/Native compiler of the toolchain on those klibs, as the Kotlin Gradle plugin does. The framework
KiteCanvasPixels holds kitecanvas-pixels-compose and exports kitecanvas-pixels and kitecanvas-pixels-skia
to Swift. It is written to kitecanvas-pixels-compose/build/bin/<platform>/<debug|release>Framework.

Compile the Debug or Release klib of each module for each platform first, one platform for each call:
  ./kotlin task :kitecanvas-pixels-compose:compileIosSimulatorArm64Debug

Usage: python3 scripts/apple_frameworks.py [--platforms iosArm64,iosSimulatorArm64] [--build-type release|debug]
"""
import argparse
from pathlib import Path
import re
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path.home() / ("Library/Caches/JetBrains/Kotlin" if sys.platform == "darwin" else ".cache/JetBrains/Kotlin")

NAME = "KiteCanvasPixels"
MODULE = "kitecanvas-pixels-compose"
EXPORT = ["kitecanvas-pixels", "kitecanvas-pixels-skia"]
# Toolchain platform -> Kotlin/Native target. These are the Apple platforms of kitecanvas-pixels-compose.
PLATFORMS = {
    "iosArm64": "ios_arm64",
    "iosSimulatorArm64": "ios_simulator_arm64",
    "macosArm64": "macos_arm64",
}


def run(*args, capture=False):
    print("Running " + " ".join(str(a) for a in args[:4]) + (" ..." if len(args) > 4 else ""), flush=True)
    return subprocess.run([str(a) for a in args], cwd=ROOT, check=True, text=True,
                          stdout=subprocess.PIPE if capture else None).stdout


def kotlin_version():
    text = (ROOT / "library.module-template.yaml").read_text()
    return re.search(r"(?m)^\s+version:\s*([0-9][^\s#]*)", text.split("kotlin:", 1)[1]).group(1)


def konanc(version):
    found = sorted(d for d in (CACHE / "extract.cache").glob(f"*kotlin-native-prebuilt-{version}-macos-*") if d.is_dir())
    if not found:
        raise RuntimeError(f"No Kotlin/Native {version} in {CACHE}/extract.cache. Compile one Apple klib first.")
    return found[-1] / "bin/konanc"


def module_klib(module, platform):
    """The Debug or the Release klib of [module]. Both hold the same code."""
    task = platform[0].upper() + platform[1:]
    for build_type in ("Debug", "Release"):
        klib = ROOT / f"build/tasks/_{module}_compile{task}{build_type}/{module}.klib"
        if klib.exists():
            return klib
    raise RuntimeError(f"No klib of {module} for {platform}. Run `./kotlin task :{module}:compile{task}Debug` first.")


def dependency_klibs(module, platform):
    """The klibs of the dependencies of [module] on one platform, as `./kotlin show dependencies` resolves them."""
    tree = run("./kotlin", "show", "dependencies", "-m", module, "-p", platform, capture=True)
    klibs = {}
    for name in re.findall(r"─── Module (\S+)", tree):
        if name != module:
            klibs[name] = module_klib(name, platform)
    suffix = platform.lower()
    # "a -> b" means that the build resolved version b. A folder can hold cinterop klibs next to the main one.
    pattern = rf"([\w.\-]+):([\w.\-]+)-{suffix}:([\w.\-]+)(?: -> ([\w.\-]+))?"
    for group, artifact, declared, resolved in re.findall(pattern, tree):
        version = resolved or declared
        folder = CACHE / ".m2.cache" / group.replace(".", "/") / f"{artifact}-{suffix}" / version
        files = sorted(folder.glob("*.klib"))
        if not files:
            raise RuntimeError(f"No klib for {group}:{artifact}-{suffix}:{version} in {folder}")
        for klib in files:
            name = klib.name.removesuffix(".klib").removeprefix(f"{artifact}-{suffix}-{version}")
            klibs[artifact + name] = klib
    return klibs


def link(platform, build_type, compiler):
    out_dir = ROOT / f"{MODULE}/build/bin/{platform}/{build_type}Framework"
    shutil.rmtree(out_dir / f"{NAME}.framework", ignore_errors=True)
    out_dir.mkdir(parents=True, exist_ok=True)
    deps = dependency_klibs(MODULE, platform)
    missing = [e for e in EXPORT if e not in deps]
    if missing:
        raise RuntimeError(f"{NAME} exports {missing}, which {MODULE} does not depend on for {platform}")
    args = [compiler, "-produce", "framework", "-target", PLATFORMS[platform], "-o", out_dir / NAME,
            f"-Xinclude={module_klib(MODULE, platform)}", "-Xexport-kdoc"]
    for library in deps.values():
        args += ["-library", library]
    args += [f"-Xexport-library={deps[e]}" for e in EXPORT]
    args += ["-g"] if build_type == "debug" else ["-opt"]
    run(*args)
    framework = out_dir / f"{NAME}.framework"
    print(f"Wrote {framework.relative_to(ROOT)}", flush=True)
    return framework


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--platforms", default="iosSimulatorArm64", help="comma-separated toolchain platforms")
    parser.add_argument("--build-type", choices=("debug", "release"), default="release")
    args = parser.parse_args()
    platforms = [p for p in args.platforms.split(",") if p]
    unknown = [p for p in platforms if p not in PLATFORMS]
    if unknown:
        raise RuntimeError(f"Unknown platforms {unknown}. Known: {list(PLATFORMS)}")
    compiler = konanc(kotlin_version())
    # One link at a time: each one starts a compiler that can use 3 GB of memory.
    for platform in platforms:
        link(platform, args.build_type, compiler)


if __name__ == "__main__":
    try:
        main()
    except (subprocess.CalledProcessError, RuntimeError, OSError) as error:
        print(str(error), file=sys.stderr)
        sys.exit(1)

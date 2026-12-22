#!/usr/bin/env python3
"""Run the web tests: JS and wasmJs in headless Chrome, and wasmWasi in Node.

`./kotlin test` cannot run JS or wasmWasi tests, and it gives the wasmJs tests of a module 30 seconds in Chrome.
This script links the tests of each module with the toolchain, one module and one platform for each call,
then runs them: JS and wasmJs in Chrome through browser.mjs, and wasmWasi in Node.
The toolchain links the JS tests of the Skia and Compose modules with no Skiko runtime. The script unpacks
skiko.mjs and skiko.wasm from the Skiko runtime jar beside the test entry. The jar comes from the Gradle
cache or the Kotlin Toolchain cache, else from Maven Central, and its SHA-256 must match Skiko's module file.
The output of each run is also written to build/web-tests/<module>-<platform>.log.

A run fails when a test fails, when a module runs no test, and when a test is ignored.
Chrome comes from $CHROME, else from the installed Google Chrome. CI sets $CHROME to the
Chrome for Testing version that chrome-for-testing.txt names.

Usage: python3 scripts/web-tests/run.py [--platform js|wasmJs|wasmWasi]... [--module <name>]...
"""
import argparse
import glob
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).resolve().parent
# The modules whose tests run on each platform. kitecanvas-surface-compose is left out: it has no web
# tests yet.
BROWSER_MODULES = (
    "kitecanvas-pixels",
    "kitecanvas-pixels-testkit",
    "kitecanvas-pixels-browser",
    "kitecanvas-surface",
    "kitecanvas-surface-pixels",
    "kitecanvas-vector",
)
# The modules that need the Skiko runtime. On JS the script adds the runtime beside the test entry.
SKIKO_MODULES = (
    "kitecanvas-pixels-skia",
    "kitecanvas-pixels-compose",
)
MODULES = {
    "js": BROWSER_MODULES + SKIKO_MODULES,
    "wasmJs": BROWSER_MODULES + SKIKO_MODULES,
    "wasmWasi": ("kitecanvas-pixels", "kitecanvas-pixels-testkit", "kitecanvas-vector"),
}
ARTIFACTS = ROOT / "build/artifacts/CompiledWebArtifact"
LOGS = ROOT / "build/web-tests"
CACHE = Path.home() / ("Library/Caches/JetBrains/Kotlin" if sys.platform == "darwin" else ".cache/JetBrains/Kotlin")
CENTRAL = "https://repo1.maven.org/maven2"


def node():
    """Node from PATH, else the one the Kotlin Toolchain downloaded."""
    found = shutil.which("node")
    if found:
        return found
    downloaded = sorted(glob.glob(str(CACHE / "extract.cache/*node-v*/bin/node")))
    if downloaded:
        return downloaded[-1]
    raise RuntimeError(f"No node executable on PATH or in {CACHE}")


def kotlin(*args):
    print("Running ./kotlin " + " ".join(args), flush=True)
    subprocess.run([str(ROOT / ("kotlin.bat" if sys.platform == "win32" else "kotlin")), *args], cwd=ROOT, check=True)


def run_logged(module, platform, args):
    """Runs one test command, prints its output, keeps it in build/web-tests, and returns the output."""
    LOGS.mkdir(parents=True, exist_ok=True)
    result = subprocess.run([str(a) for a in args], cwd=ROOT, text=True, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT)
    (LOGS / f"{module}-{platform}.log").write_text(result.stdout)
    return result


def check_counts(module, platform, returncode, passed, failed, ignored):
    print(f"{module} {platform}: {passed} passed, {failed} failed, {ignored} ignored", flush=True)
    if returncode != 0 or failed or passed == 0 or ignored:
        raise RuntimeError(f"the {platform} tests of {module} failed")


def skiko_version():
    """The Skiko version in libs.versions.toml."""
    found = re.search(r'^skiko = "([^"]+)"', (ROOT / "libs.versions.toml").read_text(), re.M)
    if not found:
        raise RuntimeError("libs.versions.toml has no skiko version")
    return found.group(1)


def download(url, tries=6):
    """The bytes at [url]. Maven Central refuses a busy CI runner for a while, so a refusal or a server error waits and tries again."""
    for turn in range(1, tries + 1):
        try:
            with urllib.request.urlopen(url, timeout=60) as response:
                return response.read()
        except (urllib.error.URLError, TimeoutError, ConnectionError) as error:
            code = getattr(error, "code", None)
            if turn == tries or (code is not None and code != 429 and code < 500):
                raise
            after = error.headers.get("Retry-After", "") if code is not None else ""
            wait = min(int(after), 120) if after.isdigit() else 10 * 2 ** (turn - 1)
            print(f"{error}. Try {turn + 1} of {tries} in {wait} s", flush=True)
            time.sleep(wait)


def skiko_runtime_jar():
    """The Skiko runtime jar for JS, checked against the SHA-256 in Skiko's Gradle module file."""
    version = skiko_version()
    path = f"org/jetbrains/skiko/skiko-js/{version}"
    module_file = CACHE / ".m2.cache" / path / f"skiko-js-{version}.module"
    if not module_file.is_file():
        raise RuntimeError(f"No Skiko module file at {module_file}. Link the JS tests once with the toolchain.")
    variants = json.loads(module_file.read_text())["variants"]
    runtime = next(f for v in variants if v["name"] == "skikoWasmRuntimeElementsForJs" for f in v["files"])
    candidates = [CACHE / ".m2.cache" / path / runtime["url"]]
    candidates += sorted(Path.home().glob(f".gradle/caches/modules-2/files-2.1/org.jetbrains.skiko/skiko-js/"
                                          f"{version}/*/{runtime['name']}"))
    for jar in candidates:
        if jar.is_file() and hashlib.sha256(jar.read_bytes()).hexdigest() == runtime["sha256"]:
            return jar
    jar = candidates[0]
    print(f"Downloading {CENTRAL}/{path}/{runtime['url']}", flush=True)
    data = download(f"{CENTRAL}/{path}/{runtime['url']}")
    if hashlib.sha256(data).hexdigest() != runtime["sha256"]:
        raise RuntimeError(f"The downloaded {runtime['url']} does not match the SHA-256 of Skiko's module file")
    jar.write_bytes(data)
    return jar


def add_skiko_runtime(folder):
    """Unpacks the JavaScript and Wasm files of the Skiko runtime into [folder], beside the test entry."""
    with zipfile.ZipFile(skiko_runtime_jar()) as jar:
        for name in jar.namelist():
            if "/" not in name and name.endswith((".mjs", ".wasm")):
                (folder / name).write_bytes(jar.read(name))
    # The toolchain writes one ES module for each Kotlin file. Skiko's files import './skiko.mjs' from their own
    # folder, so each such folder gets a file that exports the one runtime beside the entry.
    for module in folder.rglob("*.mjs"):
        if module.parent != folder and "from './skiko.mjs'" in module.read_text(errors="ignore"):
            up = "../" * len(module.parent.relative_to(folder).parts)
            (module.parent / "skiko.mjs").write_text(f"export * from '{up}skiko.mjs';\n")


def browser_tests(module, platform, executable):
    """Runs the JS or wasmJs tests of [module] in headless Chrome."""
    if platform == "js":
        kotlin("task", f":{module}:linkJsTest")
        entry = ARTIFACTS / f"{module}jsTestrelease/kotlin-output/{module}_test.mjs"
        if module in SKIKO_MODULES:
            add_skiko_runtime(entry.parent)
    else:
        # The folder that the toolchain fills for its own browser run, beside the test resources.
        kotlin("task", f":{module}:buildWasmJsAppWasmJsTestDebug")
        entry = ROOT / f"build/tasks/_{module}_buildWasmJsAppWasmJsTestDebug/{module}_test.mjs"
    result = run_logged(module, platform, [executable, HERE / "browser.mjs", "--entry", entry])
    for line in result.stdout.splitlines():
        if line.startswith(("Chrome:", "Failed", "Ignored", "Uncaught", "The ")):
            print(line, flush=True)
    found = re.search(r"^RESULT (\d+) passed, (\d+) failed, (\d+) ignored", result.stdout, re.M)
    if not found:
        print(result.stdout[-4000:], flush=True)
        raise RuntimeError(f"the {platform} tests of {module} reported no result")
    check_counts(module, platform, result.returncode, *(int(found.group(i)) for i in (1, 2, 3)))


def wasi_tests(module, platform, executable):
    """Runs the wasmWasi tests of [module] in Node. kotlin-test reports them as TeamCity service messages."""
    kotlin("task", f":{module}:linkWasmWasiTestDebug")
    entry = ARTIFACTS / f"{module}wasmWasiTestdebug/kotlin-output/{module}_test.mjs"
    script = f"const tests = await import({entry.as_uri()!r}); tests.startUnitTests?.();"
    result = run_logged(module, platform, [executable, "--no-warnings", "--input-type=module", "-e", script])
    output = result.stdout
    finished = len(re.findall(r"##teamcity\[testFinished ", output))
    failed = re.findall(r"##teamcity\[testFailed name='([^']*)'", output)
    ignored = re.findall(r"##teamcity\[testIgnored name='([^']*)'", output)
    for name in failed:
        print(f"Failed {name}", flush=True)
    for name in ignored:
        print(f"Ignored {name}", flush=True)
    if result.returncode != 0:
        print(output[-4000:], flush=True)
    check_counts(module, platform, result.returncode, finished - len(failed), len(failed), len(ignored))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--platform", choices=tuple(MODULES), action="append",
                        help="run one platform; repeat it for more (default: all three)")
    parser.add_argument("--module", action="append", help="run one module; repeat it for more (default: all)")
    args = parser.parse_args()
    platforms = args.platform or list(MODULES)
    chosen = set(args.module or [])
    known = set().union(*MODULES.values())
    unknown = sorted(chosen - known)
    if unknown:
        raise RuntimeError(f"no web tests for {', '.join(unknown)}: the script tests {', '.join(sorted(known))}")
    plan = [(p, m) for p in platforms for m in MODULES[p] if not chosen or m in chosen]
    if not plan:
        raise RuntimeError("nothing to run for this choice of modules and platforms")
    executable = node()
    failures = []
    for platform, module in plan:
        print(f"Running the {platform} tests of {module}", flush=True)
        test = wasi_tests if platform == "wasmWasi" else browser_tests
        try:
            test(module, platform, executable)
        except (subprocess.CalledProcessError, RuntimeError) as error:
            failures.append(f"{module} {platform}: {error}")
    if failures:
        raise RuntimeError("Failed:\n  " + "\n  ".join(failures))
    print("All web tests passed", flush=True)


if __name__ == "__main__":
    try:
        main()
    except (subprocess.CalledProcessError, RuntimeError, OSError) as error:
        print(str(error), file=sys.stderr)
        sys.exit(1)

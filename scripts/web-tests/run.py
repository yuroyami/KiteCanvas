#!/usr/bin/env python3
"""Run the web tests: JS and wasmJs in headless Chrome, and wasmWasi in Node.

`./kotlin test` cannot run JS or wasmWasi tests, and it gives the wasmJs tests of a module 30 seconds in Chrome.
This script links the tests of each module with the toolchain, one module and one platform for each call,
then runs them: JS and wasmJs in Chrome through browser.mjs, and wasmWasi in Node.
The output of each run is also written to build/web-tests/<module>-<platform>.log.

A run fails when a test fails, when a module runs no test, and when a test is ignored.
Chrome comes from $CHROME, else from the installed Google Chrome. CI sets $CHROME to the
Chrome for Testing version that chrome-for-testing.txt names.

Usage: python3 scripts/web-tests/run.py [--platform js|wasmJs|wasmWasi]... [--module <name>]...
"""
import argparse
import glob
from pathlib import Path
import re
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).resolve().parent
# The modules whose tests run on each platform. kitecanvas-surface, kitecanvas-surface-compose and
# kitecanvas-vector are left out: they hold no code yet, so they have no tests to run.
BROWSER_MODULES = (
    "kitecanvas-pixels",
    "kitecanvas-pixels-testkit",
    "kitecanvas-pixels-browser",
)
# The modules that need the Skiko runtime run on wasmJs only. The toolchain links their JS tests
# without skiko.mjs and skiko.wasm, so Skiko cannot start on JS.
SKIKO_MODULES = (
    "kitecanvas-pixels-skia",
    "kitecanvas-pixels-compose",
)
MODULES = {
    "js": BROWSER_MODULES,
    "wasmJs": BROWSER_MODULES + SKIKO_MODULES,
    "wasmWasi": ("kitecanvas-pixels", "kitecanvas-pixels-testkit"),
}
ARTIFACTS = ROOT / "build/artifacts/CompiledWebArtifact"
LOGS = ROOT / "build/web-tests"
CACHE = Path.home() / ("Library/Caches/JetBrains/Kotlin" if sys.platform == "darwin" else ".cache/JetBrains/Kotlin")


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


def browser_tests(module, platform, executable):
    """Runs the JS or wasmJs tests of [module] in headless Chrome."""
    if platform == "js":
        kotlin("task", f":{module}:linkJsTest")
        entry = ARTIFACTS / f"{module}jsTestrelease/kotlin-output/{module}_test.mjs"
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

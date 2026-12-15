#!/usr/bin/env python3
"""Check the files that `./kotlin publish mavenLocal` wrote for the published KiteCanvas modules.

It reads each .pom and .module file of the published modules and fails when one of these does not hold:

- Every platform of the module has its artifact, and every artifact has its .pom and .module file.
- The version of each file equals the version of the build.
- Each POM has the fields that Maven Central asks for: name, description, URL, licence, developer and SCM.
- Each dependency that a module.yaml marks `exported` is in the POM of each platform at compile scope.
- No file names `components-resources`.
- The manifest of each Compose AAR says minSdk 24. The other AARs say 21.
- No vector module is published.

Usage: python3 scripts/check-published.py [--repository <Maven folder>] [--version <version>]
The defaults are ~/.m2/repository and the version in library.module-template.yaml.

With --central-list it publishes nothing and reads no Maven folder. It checks that scripts/central-files.txt
names one artifact for each platform in the module.yaml of each published module, and no other artifact.
"""
import argparse
from pathlib import Path
import json
import re
import sys
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
GROUP = "io.github.yuroyami"
# The modules of a release, and the minSdk of their Android AAR. None: the module has no Android platform.
NATIVES = ("macos-arm64", "macos-x64", "linux-x64", "linux-arm64", "windows-x64", "windows-arm64")
MODULES = {
    "kitecanvas-pixels": 21,
    "kitecanvas-pixels-testkit": 21,
    "kitecanvas-pixels-skia": None,
    "kitecanvas-pixels-compose": 24,
    "kitecanvas-pixels-browser": None,
    "kitecanvas-surface": 21,
    "kitecanvas-surface-compose": 24,
    "kitecanvas-surface-pixels": 21,
} | {f"kitecanvas-surface-natives-{n}": None for n in NATIVES}
# Modules that are not published yet.
UNPUBLISHED = ("kitecanvas-vector",)
POM = "{http://maven.apache.org/POM/4.0.0}"
ANDROID = "{http://schemas.android.com/apk/res/android}"

errors = []


def fail(message):
    errors.append(message)


def template_version():
    text = (ROOT / "library.module-template.yaml").read_text()
    found = re.search(r"(?m)^  publishing:\n(?:    .*\n)*?    version: ([^\s#]+)", text)
    if not found:
        raise RuntimeError("library.module-template.yaml has no settings.publishing.version")
    return found.group(1)


def platforms(module):
    """The platforms of [module], from the `product.platforms` list of its module.yaml. A JVM library has none."""
    text = (ROOT / module / "module.yaml").read_text()
    if re.search(r"(?m)^product: jvm/lib", text):
        return []
    block = re.search(r"(?m)^  platforms:\n((?:    - .*\n)+)", text)
    if not block:
        raise RuntimeError(f"{module}/module.yaml has no platform list")
    return re.findall(r"- (\w+)", block.group(1))


def catalog():
    """The libraries of libs.versions.toml, by the name that `$libs.` uses: dashes become dots."""
    text = (ROOT / "libs.versions.toml").read_text()
    section = text.split("[libraries]", 1)[1].split("\n[", 1)[0]
    entries = {}
    for name, group, artifact in re.findall(r'(?m)^([\w-]+) = \{ module = "([^:"]+):([^"]+)"', section):
        entries[name.replace("-", ".")] = (group, artifact)
    return entries


def exported(module, libraries):
    """The exported dependencies of [module] as {platform or None: [(group, artifact)]}. None means every platform."""
    text = (ROOT / module / "module.yaml").read_text()
    result = {}
    for platform, body in re.findall(r"(?m)^dependencies(?:@(\w+))?:\n((?:  .*\n)+)", text):
        for reference in re.findall(r"(?m)^  - (\S+): exported", body):
            if reference.startswith("//"):
                coordinates = (GROUP, reference[2:])
            elif reference.startswith("$libs."):
                key = reference[len("$libs."):]
                if key not in libraries:
                    raise RuntimeError(f"{module} exports {reference}, which libs.versions.toml does not define")
                coordinates = libraries[key]
            else:
                raise RuntimeError(f"{module} exports {reference}, which this check cannot read")
            result.setdefault(platform or None, []).append(coordinates)
    return result


def check_pom(path, artifact, version):
    try:
        pom = ET.parse(path).getroot()
    except (ET.ParseError, OSError) as error:
        fail(f"{path}: {error}")
        return []
    text = lambda tag: (pom.findtext(f"{POM}{tag}") or "").strip()
    if text("version") != version:
        fail(f"{path}: version {text('version')!r}, not {version}")
    if text("artifactId") != artifact or text("groupId") != GROUP:
        fail(f"{path}: names {text('groupId')}:{text('artifactId')}, not {GROUP}:{artifact}")
    for field in ("name", "description", "url"):
        if not text(field):
            fail(f"{path}: no <{field}>")
    licence = pom.find(f"{POM}licenses/{POM}license")
    if licence is None or not licence.findtext(f"{POM}name") or not licence.findtext(f"{POM}url"):
        fail(f"{path}: no licence with a name and a URL")
    developer = pom.find(f"{POM}developers/{POM}developer")
    if developer is None or not (developer.findtext(f"{POM}id") or developer.findtext(f"{POM}name")):
        fail(f"{path}: no developer")
    for field in ("url", "connection", "developerConnection"):
        if not pom.findtext(f"{POM}scm/{POM}{field}"):
            fail(f"{path}: no <scm><{field}>")
    dependencies = []
    for dependency in pom.iterfind(f"{POM}dependencies/{POM}dependency"):
        dependencies.append((
            dependency.findtext(f"{POM}groupId"),
            dependency.findtext(f"{POM}artifactId"),
            dependency.findtext(f"{POM}scope") or "compile",
        ))
    return dependencies


def check_gradle_module(path, version):
    try:
        data = json.loads(path.read_text())
    except (ValueError, OSError) as error:
        fail(f"{path}: {error}")
        return None
    if data.get("component", {}).get("version") != version:
        fail(f"{path}: component version {data.get('component', {}).get('version')!r}, not {version}")
    return data


def check_aar(path, min_sdk):
    try:
        with zipfile.ZipFile(path) as aar:
            manifest = ET.fromstring(aar.read("AndroidManifest.xml"))
    except (KeyError, zipfile.BadZipFile, ET.ParseError, OSError) as error:
        fail(f"{path}: cannot read AndroidManifest.xml: {error}")
        return
    uses_sdk = manifest.find("uses-sdk")
    found = uses_sdk.get(f"{ANDROID}minSdkVersion") if uses_sdk is not None else None
    if found != str(min_sdk):
        fail(f"{path}: minSdk {found}, not {min_sdk}")


def artifact_suffix(platform):
    """The artifact suffix of a platform, as the Kotlin Toolchain 0.15.0 publishes it."""
    return {"wasmJs": "wasm-js", "wasmWasi": "wasm-wasi"}.get(platform, platform.lower())


def check_central_list():
    """Compares the artifacts of scripts/central-files.txt with the platforms of each published module.yaml."""
    path = ROOT / "scripts/central-files.txt"
    lines = [l.strip() for l in path.read_text().splitlines() if l.strip() and not l.startswith("#")]
    prefix = GROUP.replace(".", "/") + "/"
    listed = {}
    for line in lines:
        if not line.startswith(prefix):
            fail(f"{path.name}: {line} is not in the group {GROUP}")
            continue
        artifact = line[len(prefix):].split("/", 1)[0]
        listed.setdefault(artifact, set()).add(line.rsplit("/", 1)[1].replace(f"{artifact}-{{version}}", ""))
    expected = set()
    for module in MODULES:
        expected |= {module} | {f"{module}-{artifact_suffix(p)}" for p in platforms(module)}
    for artifact in sorted(expected - listed.keys()):
        fail(f"{path.name}: no files for {artifact}, but its module.yaml has the platform")
    for artifact in sorted(listed.keys() - expected):
        fail(f"{path.name}: {artifact} is listed, but no published module.yaml has its platform")
    for artifact in sorted(expected & listed.keys()):
        for kind in (".pom", ".module", "-sources.jar"):
            if kind not in listed[artifact]:
                fail(f"{path.name}: {artifact} has no {kind} file")
    if errors:
        print(f"{path.name} does not match the module files ({len(errors)} problems):", file=sys.stderr)
        for error in errors:
            print(f"  {error}", file=sys.stderr)
        sys.exit(1)
    print(f"{path.name} matches the platforms of {len(MODULES)} modules: {len(expected)} artifacts")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--repository", type=Path, default=Path.home() / ".m2/repository")
    parser.add_argument("--version")
    parser.add_argument("--central-list", action="store_true",
                        help="check scripts/central-files.txt against the module files, with no publish")
    args = parser.parse_args()
    if args.central_list:
        check_central_list()
        return
    version = args.version or template_version()
    base = args.repository / GROUP.replace(".", "/")
    libraries = catalog()
    checked = 0
    for module, min_sdk in MODULES.items():
        exports = exported(module, libraries)
        module_platforms = platforms(module)
        # The root artifact holds the common metadata. Each platform has an artifact of its own.
        artifacts = {None: module} | {p: f"{module}-{artifact_suffix(p)}" for p in module_platforms}
        root_variants = set()
        for platform, artifact in artifacts.items():
            folder = base / artifact / version
            pom_path = folder / f"{artifact}-{version}.pom"
            module_path = folder / f"{artifact}-{version}.module"
            if not pom_path.is_file() or not module_path.is_file():
                fail(f"{artifact} {version}: no .pom or no .module file in {folder}")
                continue
            checked += 1
            for path in folder.iterdir():
                if path.suffix in (".pom", ".module") and "components-resources" in path.read_text():
                    fail(f"{path}: names components-resources")
            dependencies = check_pom(pom_path, artifact, version)
            data = check_gradle_module(module_path, version)
            if platform is None:
                if data:
                    root_variants = {v.get("available-at", {}).get("module") for v in data.get("variants", [])}
                continue
            missing = sorted(set(artifacts.values()) - {module} - root_variants)
            if missing and platform == module_platforms[0]:
                fail(f"{module}: the root .module file points at no variant of {', '.join(missing)}")
            for group, name in exports.get(None, []) + exports.get(platform, []):
                # The POM of a platform names the platform artifact of a multiplatform library.
                matches = [d for d in dependencies if d[0] == group and (d[1] == name or d[1].startswith(name + "-"))]
                if not matches:
                    fail(f"{pom_path.name}: the exported dependency {group}:{name} is missing")
                elif all(scope != "compile" for _, _, scope in matches):
                    fail(f"{pom_path.name}: the exported dependency {group}:{name} is not at compile scope")
            if platform == "android":
                if min_sdk is None:
                    fail(f"{module}: has an Android artifact, but MODULES gives it no minSdk")
                else:
                    check_aar(folder / f"{artifact}-{version}.aar", min_sdk)
    for module in UNPUBLISHED:
        if (base / module / version).exists() or list(base.glob(f"{module}-*/{version}")):
            fail(f"{module} {version} is published, but it is not part of a release")
    if errors:
        print(f"The published files of {version} have {len(errors)} problems:", file=sys.stderr)
        for error in errors:
            print(f"  {error}", file=sys.stderr)
        sys.exit(1)
    print(f"The published files of {version} pass: {checked} artifacts of {len(MODULES)} modules in {base}")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError) as error:
        print(str(error), file=sys.stderr)
        sys.exit(1)

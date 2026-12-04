#!/usr/bin/env python3
"""Compare the files of a Maven Central zip with the committed list in scripts/central-files.txt.

The zip must hold each file of the list, each with its .asc, .md5 and .sha1 file, and nothing else.
Extra checksum files (.sha256, .sha512) are allowed. A surface or vector file is never allowed.

Usage: python3 scripts/check-central-zip.py <zip> <version>
"""
from pathlib import Path
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
SIDE_FILES = (".asc", ".md5", ".sha1")
EXTRA_CHECKSUMS = (".sha256", ".sha512")


def main():
    if len(sys.argv) != 3:
        print(__doc__.strip().splitlines()[-1], file=sys.stderr)
        sys.exit(2)
    zip_path, version = Path(sys.argv[1]), sys.argv[2]
    expected = {
        line.strip().replace("{version}", version)
        for line in (ROOT / "scripts/central-files.txt").read_text().splitlines()
        if line.strip() and not line.startswith("#")
    }
    with zipfile.ZipFile(zip_path) as bundle:
        names = {n for n in bundle.namelist() if not n.endswith("/")}
    side = {n for n in names if n.endswith(SIDE_FILES + EXTRA_CHECKSUMS)}
    base = names - side
    errors = []
    errors += [f"missing from the zip: {n}" for n in sorted(expected - base)]
    errors += [f"not in scripts/central-files.txt: {n}" for n in sorted(base - expected)]
    for name in sorted(base):
        errors += [f"no {s} file for {name}" for s in SIDE_FILES if name + s not in names]
    errors += [f"a surface or vector file: {n}" for n in sorted(names) if "/kitecanvas-surface" in n or "/kitecanvas-vector" in n]
    if errors:
        print(f"{zip_path} does not match scripts/central-files.txt ({len(errors)} problems):", file=sys.stderr)
        for error in errors:
            print(f"  {error}", file=sys.stderr)
        sys.exit(1)
    print(f"{zip_path} matches scripts/central-files.txt: {len(base)} files, each signed and with checksums")


if __name__ == "__main__":
    main()

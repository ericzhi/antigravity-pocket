#!/usr/bin/env python3
"""Stage a checked Android Node runtime for a private Pocket debug build."""
import hashlib
import json
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

if len(sys.argv) != 4:
    sys.exit("usage: package-pocket-node.py <Node 24.24.0 source dir> <llvm-readelf> <empty output dir>")

source = Path(sys.argv[1]).resolve(strict=True)
# LLVM uses the invoked filename to choose readelf rather than readobj output.
readelf = Path(sys.argv[2]).absolute()
if not readelf.is_file():
    sys.exit('llvm-readelf not found.')
out = Path(sys.argv[3]).resolve(strict=True)
if not out.is_dir() or any(out.iterdir()):
    sys.exit("Output must be a new, empty directory.")

node = source / "out/Release/node"
npm = source / "deps/npm"
node_license = source / "LICENSE"
if not node.is_file() or node.is_symlink() or not node_license.is_file():
    sys.exit("Missing required Node input.")
for rel in ("bin/npm-cli.js", "bin/npx-cli.js", "LICENSE"):
    if not (npm / rel).is_file():
        sys.exit("Missing npm input: " + rel)
if json.loads((npm / "package.json").read_text())["version"] != "11.21.3":
    sys.exit("Unexpected npm version.")
if not re.search(r"(?m)^#define NODE_MAJOR_VERSION 24\s*$", (source / "src/node_version.h").read_text()):
    sys.exit("Unexpected Node source version.")
for label, expected in (("MINOR", "24"), ("PATCH", "0")):
    if not re.search(r"(?m)^#define NODE_" + label + "_VERSION " + expected + r"\s*$", (source / "src/node_version.h").read_text()):
        sys.exit("Unexpected Node source version.")

elf = subprocess.check_output([str(readelf), "-hW", "-lW", "-dW", str(node)], text=True)
if not (re.search(r"Machine:\s+AArch64\b", elf) and re.search(r"Type:\s+DYN\b", elf)
        and "[Requesting program interpreter: /system/bin/linker64]" in elf):
    sys.exit("This is not Android AArch64 PIE.")
allowed = {"libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so", "libz.so"}
if (set(re.findall(r"Shared library: \[([^\]]+)\]", elf)) - allowed) or re.search(r"\((?:RPATH|RUNPATH)\)", elf):
    sys.exit("Unexpected dynamic library or host search path.")
alignment = [int(line.split()[-1], 16) for line in elf.splitlines() if line.strip().startswith("LOAD ")]
if not alignment or min(alignment) < 16384:
    sys.exit("Requires at least 16 KiB LOAD segment alignment.")

entries = [(node, "bin/node"), (node_license, "notices/Node-LICENSE.txt")]
for file in sorted(npm.rglob("*")):
    if file.is_symlink():
        sys.exit("Unexpected symlink in upstream npm tree: " + str(file.relative_to(npm)))
    if file.is_file():
        entries.append((file, "npm/" + file.relative_to(npm).as_posix()))
if len(entries) >= 15000 or sum(p.stat().st_size for p, _ in entries) > 300 * 1024 * 1024:
    sys.exit("Too many source files or uncompressed bytes.")

with tempfile.TemporaryDirectory(prefix=".node-stage-", dir=out) as td:
    stage = Path(td)
    archive = stage / "node-runtime.zip"
    with zipfile.ZipFile(archive, "x", compression=zipfile.ZIP_DEFLATED, compresslevel=5) as z:
        for path, name in entries:
            z.write(path, name)
    if archive.stat().st_size > 128 * 1024 * 1024:
        sys.exit("APK runtime archive too large.")
    with archive.open("rb") as f:
        digest = hashlib.file_digest(f, "sha256").hexdigest()
    archive.replace(out / archive.name)
    (out / "sha256.txt").write_text(digest + "\n", encoding="ascii")
    (out / "BUILD-INPUTS.txt").write_text("Node 24.24.0 | npm/npx 11.21.3 | Android arm64\nPrivate validation build; distribution review not completed.\n", encoding="utf-8")
    print("Pocket Node ZIP:", digest, len(entries), "files")

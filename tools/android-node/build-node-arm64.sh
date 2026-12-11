#!/usr/bin/env bash
# Optional build only: never installs to a device, copies into app assets, or publishes.
set -euo pipefail
[[ $# == 2 ]] || { echo 'usage: bash build-node-arm64.sh /path/to/android-ndk-r30 /path/to/new-output-directory' >&2; exit 2; }
[[ $(uname -s)/$(uname -m) == Linux/x86_64 ]] || { echo 'Requires Linux x86_64 (not a Windows NDK)' >&2; exit 2; }
ndk=$(realpath -e -- "$1")
out=$(realpath -m -- "$2")
[[ "$ndk $out" != *$'\n'* && "$ndk" != *[[:space:]]* && "$out" != *[[:space:]]* ]] || { echo 'Use absolute paths without spaces' >&2; exit 2; }
bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
grep -Eq 'Pkg.Revision[[:space:]]*=[[:space:]]*30\.0\.16248370[[:space:]]*$' "$ndk/source.properties"
[[ -x "$bin/aarch64-linux-android26-clang" && -x "$bin/llvm-readelf" ]]
for command in curl sha256sum tar xz python3 make gcc g++; do command -v "$command" >/dev/null; done
jobs=${JOBS:-4}
[[ "$jobs" =~ ^[1-9][0-9]*$ ]]
version=24.24.0
checksum=8ee4652b61182ed3770d20d2d2e3ac9cdab571328ebd3f0289359ae2392fbbdd
src="node-v$version.tar.xz"
url="https://nodejs.org/dist/v$version/$src"
mkdir -- "$out"
cd -- "$out"
curl --proto '=https' --proto-redir '=https' --fail --location --retry 2 --max-time 240 -o "$src" "$url"
printf '%s  %s\n' "$checksum" "$src" | sha256sum --strict -c -
tar -xf "$src"
cd "node-v$version"
./android-configure "$ndk" 26 arm64
# The pinned helper invokes configure using os.system without forwarding its return code.
[[ -s config.gypi && -s config.mk ]] || { echo 'android-configure did not produce build configuration' >&2; exit 1; }
make -j"$jobs"
mkdir -p "$out/stage/bin" "$out/stage/lib/node_modules" "$out/stage/notices"
node="$out/stage/bin/node"
install -m 0755 out/Release/node "$node"
cp -a deps/npm "$out/stage/lib/node_modules/npm"
install -m 0644 LICENSE "$out/stage/notices/Node-LICENSE"
install -m 0644 deps/npm/LICENSE "$out/stage/notices/npm-LICENSE"
for tool in npm npx; do
  test -f "deps/npm/bin/$tool-cli.js"
  cat >"$out/stage/bin/$tool" <<EOF
#!/system/bin/sh
bin=\${0%/*}
[ "\$bin" != "\$0" ] || bin=.
exec "\$bin/node" "\$bin/../lib/node_modules/npm/bin/$tool-cli.js" "\$@"
EOF
  chmod 0755 "$out/stage/bin/$tool"
done
"$bin/llvm-readelf" --file-header --program-headers --dynamic "$node" > "$out/node-elf.txt"
grep -Eq 'Machine:[[:space:]]+AArch64' "$out/node-elf.txt"
grep -Eq 'Type:[[:space:]]+DYN' "$out/node-elf.txt"
grep -q '/system/bin/linker64' "$out/node-elf.txt"
python3 - "$out/node-elf.txt" <<'PY'
import re
import sys
report = open(sys.argv[1], encoding="utf-8").read()
loads = [line.split() for line in report.splitlines() if re.match(r"\s*LOAD\s", line)]
if not loads or any(int(parts[-1], 16) < 16384 for parts in loads):
    sys.exit("Missing 16 KiB ELF alignment")
deps = re.findall(r"\(NEEDED\).*?\[(.*?)\]", report)
allowed = {"libc.so", "libdl.so", "libm.so", "liblog.so"}
if not deps or set(deps) - allowed:
    sys.exit(f"Unstaged ELF dependencies: {sorted(set(deps) - allowed)}")
if re.search(r"\((RUNPATH|RPATH)\)", report):
    sys.exit("Unexpected hard-coded dynamic library search path")
PY
# An Android bundle may not point at non-packaged npm launcher/dependency symlinks.
[[ -z $(find "$out/stage" -type l -print -quit) ]] || { echo 'Review symlinks before bundling'; exit 1; }
printf 'source=%s\nsource_sha256=%s\nndk=30.0.16248370\nabi=arm64-v8a\napi=26\n' "$url" "$checksum" > "$out/stage/notices/BUILD-INPUTS.txt"
tar --sort=name --mtime='UTC 2026-12-09' --owner=0 --group=0 --numeric-owner -cJf "$out/pocket-node-$version-android-arm64.tar.xz" -C "$out/stage" .
sha256sum "$out/pocket-node-$version-android-arm64.tar.xz"

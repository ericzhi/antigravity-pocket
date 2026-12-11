#!/usr/bin/env bash
# Offline build recipe; inputs and compiler must already be available.
set -euo pipefail
umask 022
export LC_ALL=C TZ=UTC
export SOURCE_DATE_EPOCH=1792972800

readonly VERSION=2.56.1
readonly ARCHIVE_SHA256=f0b0bf89264b9bd2e1c640363e7529643989da76281600473c50745cd34a607f
if [[ $# != 3 ]]; then
    printf 'Usage: %s <git-2.56.1.tar.xz> <Linux Android NDK r28+> <new output directory>\n' "$0" >&2
    exit 2
fi

archive=$(realpath -- "$1")
ndk=$(realpath -- "$2")
candidate_dir="$(realpath -- "$(dirname -- "$3")")/$(basename -- "$3")"
[[ ! -e "$candidate_dir" && ! -L "$candidate_dir" && -f "$archive" ]]
[[ "$ndk" != *[[:space:]]* ]] || { echo "The NDK path must not contain spaces." >&2; exit 2; }
bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
[[ -x "$bin/aarch64-linux-android26-clang" && -x "$bin/llvm-readelf" ]]
printf '%s  %s\n' "$ARCHIVE_SHA256" "$archive" | sha256sum --check --strict -

work=$(mktemp -d -t pocket-git-build.XXXXXXXXXX)
printf 'Build scratch (kept for failure investigation): %s\n' "$work"
tar -xJf "$archive" -C "$work" --no-same-owner --no-same-permissions
src="$work/git-$VERSION"
[[ -f "$src/Makefile" && -f "$src/COPYING" ]]

# This is an Android target, not host glibc. Avoid Linux-host autodetection and
# override make arguments explicitly. The NDK platform sysroot supplies libz.
unset MAKEFLAGS MFLAGS GNUMAKEFLAGS CFLAGS CPPFLAGS CXXFLAGS LDFLAGS
make -C "$src" -j"${JOBS:-2}" git \
    uname_S=Android uname_M=aarch64 \
    CC="$bin/aarch64-linux-android26-clang" AR="$bin/llvm-ar" RANLIB="$bin/llvm-ranlib" \
    CFLAGS='-O2 -g0 -fPIE' LDFLAGS='-pie -Wl,-z,max-page-size=16384' \
    prefix=/system SHELL_PATH=/bin/sh SHELL_PATH_CQ_SQ='"/system/bin/sh"' \
    NO_RUST=YesPlease NO_CURL=YesPlease NO_OPENSSL=YesPlease NO_EXPAT=YesPlease NO_GETTEXT=YesPlease \
    NO_ICONV=YesPlease NO_PERL=YesPlease NO_PYTHON=YesPlease NO_TCLTK=YesPlease \
    NO_REGEX=YesPlease NO_UNIX_SOCKETS=YesPlease NO_PTHREADS=YesPlease HAVE_DEV_TTY=YesPlease HAVE_CLOCK_GETTIME=YesPlease HAVE_CLOCK_MONOTONIC=YesPlease \
    USE_LIBPCRE2= USE_LIBPCRE= LIBPCREDIR= NEEDS_LIBRT= NEEDS_LIBICONV=

"$bin/llvm-strip" --strip-unneeded "$src/git"
"$bin/llvm-readelf" -hW -lW -dW "$src/git" > "$work/elf.txt"
grep -Eq 'Machine:[[:space:]]+AArch64' "$work/elf.txt"
grep -Eq 'Type:[[:space:]]+DYN' "$work/elf.txt"
grep -Fq 'Requesting program interpreter: /system/bin/linker64' "$work/elf.txt"
if grep -E 'Shared library: \[(libssl|libcrypto|libcurl|libpcre|libiconv|libintl|libc\.so\.6)' "$work/elf.txt"; then
    echo 'Unexpected shared-library dependency' >&2
    exit 1
fi

mkdir -- "$candidate_dir"
install -m 0755 "$src/git" "$candidate_dir/git"
install -m 0644 "$src/COPYING" "$candidate_dir/COPYING"
install -m 0644 "$work/elf.txt" "$candidate_dir/ELF.txt"
cp -- "$archive" "$candidate_dir/git-$VERSION.tar.xz"
{
    printf 'git=%s\nsource_sha256=%s\n' "$VERSION" "$ARCHIVE_SHA256"
    sed -n 's/^Pkg.Revision[[:space:]]*=[[:space:]]*/ndk_revision=/p' "$ndk/source.properties"
    "$bin/aarch64-linux-android26-clang" --version
} > "$candidate_dir/BUILD-TOOLCHAIN.txt"
(cd -- "$candidate_dir" && sha256sum git COPYING ELF.txt "git-$VERSION.tar.xz" BUILD-TOOLCHAIN.txt > SHA256SUMS)
echo 'Build candidate only. Do not ship before Android app-UID smoke and dependency/license review.'

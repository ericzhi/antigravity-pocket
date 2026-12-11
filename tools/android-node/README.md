# Optional Android ARM64 Node/npm/npx build experiment

This is a maintainer recipe, not an installed Pocket feature. It does not modify the APK, app source, a user device, or the user's project. Use a **Linux x86_64** build worker; Node v24's experimental Android configurator does not accept Windows. Lenovo inventory found no installed WSL distribution or Docker/Clang on PATH; having a working Windows NDK for Android Python is not enough to run this recipe. Do not install a Linux environment on Eric's tablet.

## Rebuild and inspect

Use an official Google Android NDK r30 (source.properties revision 30.0.16248370), GNU Bash, GNU make/tar, Python 3.9–3.15, host GCC/G++, curl, xz and enough scratch space. Run from a local Linux volume with no spaces in build paths:

    bash tools/android-node/build-node-arm64.sh /opt/sdk/ndk/30.0.16248370 /tmp/pocket-node-24.24.0

The script verifies the official Node 24.24.0 source tarball against its published source checksum, invokes the pinned Android/Bionic API 26 arm64 path, packages unmodified bundled npm/npx sources and license, and rejects anything other than Android AArch64 PIE with /system/bin/linker64, 16 KiB load alignment and an exact supported public-library dependency set. Download the NDK only from Google and verify its published archive digest; preserve its verification receipt with the build record. Verify Node's signed SHASUMS with pinned Node.js release keys when adding a new pin. Source and toolchain versions are pinned; bit-for-bit reproducibility must still be tested, not assumed. Toolchain or V8 configuration failures on the official experimental path are plausible. Keep failed logs, diagnose, and only then consider a reviewed source-pinned Termux patch series rebuilt for Pocket; do not use arbitrary public binaries, an ordinary glibc Linux ARM64 binary, old nodejs-mobile v18 artifacts, or raw Termux packages with their fixed prefix.

Do not weaken the ELF check when a library is missing. Either link a compatible static C++ runtime and reverify, or stage the exact NDK library, verify AArch64/16 KiB, record notices and add a deliberately scoped library search path. Inspect the APK's own extraction/layout and test under its real app UID; adb shell success proves neither. Android 10+ restricts app-private executable files for targetSdk 29+; don't lower targetSdk or weaken enforcement to make a recipe work. Future higher-target work should evaluate installer-managed native packaging/execution (never assume it works merely by renaming an executable to lib*.so) or embedding, then validate in a correctly signed app. Current API-28 configuration is legacy and is not a new production recommendation.

## Optional integration contract (not implemented)

Only integrate verified, signed/digest-pinned artifacts in an optional bundle with a rollback path. For a privately managed install, register bin in both interactive terminal and ACP PATH, set HOME/cache/prefix within Pocket, put the tested CA path in NODE_EXTRA_CA_CERTS if needed, keep strict TLS, and set npm_config_script_shell to /system/bin/sh. Do not overwrite the working HTTPS or CPython bundle. npm's standard third-party package launchers often assume /usr/bin/env and Linux shell paths; the two included wrappers only solve npm/npx's own entry points. Android native addons, npm install lifecycle hooks, npx of arbitrary packages, node-gyp (needs a real compilers/headers), and SSH-heavy Git workflows are not promised. Package execution is user-driven and reviewable, not an implicit npm self-test.

Inside the **real Pocket terminal** in a disposable project, run probe-local-tools.sh with /system/bin/sh, and run it again through ACP under the same workspace. The probe never pulls a package or writes to a remote; --network adds npm registry ping, explicit Node TLS, and (if Git exists) unauthenticated read-only Git ls-remote against a public test repository. Local checks cover Node JS/file I/O, npm/npx versions, npx offline execution of a locally authored shim, and Git init/stage/diff/commit/log when present. Save output plus on-device architecture / page size / app build; test after restart. Separately test plain-JS npm script, small pure-JS dependency with package lifecycle scripts off, and checkout after signed in-place update before enabling for users.

## Git

The parallel roadmap remains in ../release/android-git.md. For a testable native CLI build, upstream Git can use RUNTIME_PREFIX=YesPlease; standalone Git is not sufficient for HTTPS: include git-remote-http and git-remote-https plus discoverable linked libcurl/TLS runtime and CA bundle, using GIT_EXEC_PATH explicitly if flattened by APK packaging. A local-only NO_CURL build must not advertise clone/pull/push over HTTPS. Plan separate HTTPS and SSH tests; never reuse credentials in QA. Prefer an intentionally selected TLS licensing combination with tracked source for Git (GPLv2) and all linked components; review missing exemptions and provide corresponding source before redistribution. Do not replace the local terminal CLI with JGit unless the product no longer needs shell-level Git (it would not satisfy that interface).

## Primary references

- https://nodejs.org/en/blog/release/v24.24.0
- https://github.com/nodejs/node/blob/v24.24.0/BUILDING.md#android
- https://github.com/nodejs/node/blob/v24.24.0/deps/npm/LICENSE
- https://github.com/nodejs/release-keys
- https://developer.android.com/ndk/downloads
- https://developer.android.com/guide/practices/page-sizes
- https://developer.android.com/about/versions/10/behavior-changes-10#execute-permission
- https://github.com/termux/termux-packages/blob/master/packages/nodejs-lts/build.sh
- https://github.com/termux/termux-packages/blob/master/packages/git/build.sh
- https://github.com/git/git/blob/master/Makefile
- https://github.com/git/git/blob/master/COPYING

Node's MIT core license is not the whole bundle: preserve Node's aggregated third-party LICENSE, npm's Artistic-2.0 license and the unchanged npm dependency notices; audit the actual final components, including the C++ runtime if copied. No public packaging or redistribution was done by this recipe.

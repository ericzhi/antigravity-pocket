# Local Python on Android

Optional native CPython 3.14.10 for Android ARM64. Bash and runtime-free builds
still work normally. Activate from settings; setup unpacks a signed APK asset
to app-private storage and runs an offline self-test before exposing
python3 and python on shared PATH. No root, Termux, Ubuntu, new login or
network permission is required. This is not a promise of arbitrary Linux
wheel compatibility; Android native extensions require Android builds.

Rebuild the asset from the official Android ARM64 package with Android NDK
r27d (or an equivalent tested version) on Windows:

    .\tools\android-python\build-python.ps1 -NdkRoot C:\path\to\android-ndk-r27d

The script pins and checks the Python.org archive SHA-256. Do not include
the unpacked NDK, upstream build intermediates, or generated runtime asset
in the source repo. The asset is optional for Gradle builds. The upstream
CPython license is bundled as lib/python3.14/LICENSE.txt. Python.org also
ships OpenSSL and SQLite libraries in this specific release; review their
full notices and attribution before any external distribution.

Sources:
- https://www.python.org/downloads/release/python-31410/
- https://docs.python.org/3.14/using/android.html
- https://developer.android.com/ndk/downloads

## 2026-12-09 build and isolated device evidence

- Verified the Python.org ARM64 archive SHA-256: 423c80b957330cf0ebb92b9b20f2294c292144a441bdb0ceb8c69d14928e569b.
- Built the 16 KB-page-compatible ARM64 Bionic executable using Google NDK r27d.
- Generated runtime asset: 21,189,770 bytes; SHA-256 4f0f08385b146594a6e39b10e83c0f08afa0bbc75645fd3a616148d775ae3eb8. The raw runtime payload is about 71 MB installed.
- Xiaomi Pad 7 Ultra (jinghu) isolated fixture: Python 3.14.10 ran a .py file, wrote and re-read a workspace-relative result, loaded SQLite 3.53.4 and OpenSSL 3.5.9, and returned exit 0 for success and exit 37 for a deliberate error. Stdout and stderr were both observable through the terminal pipes. This fixture did not touch the installed app.
- Upstream archive includes pip 26.2.2 (MIT); do not treat version detection alone as package-install compatibility. Android does not generally support ordinary Linux native wheels.
- CPython notices are included in the archive. OpenSSL 3.5.9 uses Apache-2.0 (https://openssl-library.org/source/license/); SQLite's code is public domain (https://www.sqlite.org/copyright.html). The existing project-level third-party distribution audit is still needed before public release.

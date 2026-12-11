# Third-Party Notices / 第三方声明

The original application source in this repository is under [Apache-2.0](LICENSE). This is an unofficial project, not endorsed by Google, DSH Go, or the Python Software Foundation.

## Source and build dependencies

Kotlin, kotlinx.coroutines, Jetpack Compose, AndroidX, and the Android Gradle Plugin are obtained from their usual distribution channels. [Gradle 8.9](https://github.com/gradle/gradle/tree/v8.9.0) supplies the Apache-2.0 Gradle wrapper. Upstream licenses for dependencies still apply.

## Components not redistributed in this source preview

- [Google Antigravity CLI / ACP](https://antigravity.google/docs/ide/extensions/): the client communicates with a separately obtained official CLI. It does not redistribute the CLI. Google and Antigravity are trademarks of Google LLC.
- [GNU Bash](https://www.gnu.org/software/bash/) (GPL-3.0-or-later) and [BusyBox](https://busybox.net/license.html) (GPL-2.0-only) are external runtime dependencies. The reviewed development build used Bash artifacts from [robxu9/bash-static](https://github.com/robxu9/bash-static) and BusyBox artifacts from [EXALAB/Busybox-static](https://github.com/EXALAB/Busybox-static) or the BusyBox project. The binaries are not redistributed here. Source preview only: download pinning and corresponding-source review remain open; do not treat the current development build as a vetted public binary release.
- [CPython 3.14.10 for Android](https://www.python.org/downloads/release/python-31410/) (PSF license and additional notices), [OpenSSL](https://openssl-library.org/source/license/) (Apache-2.0), [SQLite](https://www.sqlite.org/copyright.html) (public domain), and [pip](https://github.com/pypa/pip) (MIT): the optional native ARM64 runtime is built locally using the [documented recipe](tools/android-python/README.md); this repo does not distribute the package or its generated archive.

## Acknowledgments

Thanks to [DSH Go contributors](https://github.com/ccch1mneyyy/dsh-go) for demonstrating a practical local development workflow on tablets. This project references the approach; no DSH Go source, patches, artwork or branding is included. Thanks also to the [Android Skills](https://github.com/android/skills), [Stitch Skills](https://github.com/google-labs-code/stitch-skills), [Material Design](https://m3.material.io/), and [Agent Client Protocol](https://agentclientprotocol.com/) projects for design and protocol guidance.
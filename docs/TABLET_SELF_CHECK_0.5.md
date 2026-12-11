# Pocket 0.5 private candidate: tablet self-check follow-up

This is a local candidate, not an APK publication. Do not install it before Node has joined the same candidate.

| Item | Evidence / gate |
| --- | --- |
| Built-in page inspection | Explicitly scoped to a new preview session and an individually shared project page. A successful stdio tools/list is reported separately from just starting a session. No global settings.json insertion. Host smoke confirmed no discovery marker before tools/list, exactly two read-only tools and rejection of an unknown tool. Android end-to-end remains a separate test. |
| jq / SQLite | Upstream-sourced, checked ARM64 Android executables. On Pad 7 Ultra as shell, jq 1.8.2 successfully parsed/filtered JSON and tested a regular expression; SQLite 3.55.0 in-memory query returned 36. Private debug assets only; settings activation still needs app-UID testing. |
| Node / npm / npx | The 0.5 settings entry is gated on a local signed debug asset. The package is not yet available. The installer verifies its checksum, restricts extraction paths and size, checks all three version commands before publishing launchers and never overwrites an existing command. Follow up with a disposable offline JavaScript/npm/npx fixture on the Pad. |
| Git HTTPS / curl | Offline Git stays as it is until an independently validated transport build exists. Do not reuse global auth or turn off TLS verification. Test an anonymous public HTTPS repository and TLS rejection before offering it. No release permission inferred. |
| rg / desktop-only facilities | Keep distinct from the current basic tooling work. Do not present grep, a browser running outside Pocket, or desktop session/sandbox features as equivalent. |

Local-only jq and Oniguruma notices travel with the debug binaries. A later public package needs fresh dependency and license review. See the [jq release](https://github.com/jqlang/jq/releases/tag/jq-1.8.2), [SQLite sources](https://sqlite.org/download.html), and [Android NDK](https://developer.android.com/ndk/downloads/).

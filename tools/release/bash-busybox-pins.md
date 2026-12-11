# Bash/BusyBox download pins (0.2 release candidate)

These runtime tools are fetched from third parties at setup time, not placed in the APK or GitHub release. The app checks exact byte count, ELF64 little-endian machine, and a pinned SHA-256 for an existing binary and every download before use. Publication of a binary mirror is not authorized by this provenance note. An audit-observed SHA guards against changed/mismatched future downloads but is not an upstream publisher signature or guarantee of source/build reproducibility.

| Tool | ABI | Bytes | SHA-256 | Exact input |
|---|---|---:|---|---|
| GNU Bash 5.2.15, static musl | ARM64 | 2380424 | 8877ad33344af461ed801066322fd9a7808cd73e4e81087da228e32e8fad54ca | https://github.com/robxu9/bash-static/releases/download/5.2.015-1.2.3-2/bash-linux-aarch64 |
| GNU Bash 5.2.15, static musl | x86_64 | 1289856 | 64469a9512a00199c85622ec56f870f97d50457a4e06e0cfa39bae7adf0cc8f2 | https://github.com/robxu9/bash-static/releases/download/5.2.015-1.2.3-2/bash-linux-x86_64 |
| BusyBox ARM64 | ARM64 | 2794704 | f3154aad70b2928e3a57be3e4e966d2574904425fd63e717b9aa55933cfaf08c | https://raw.githubusercontent.com/EXALAB/Busybox-static/5209171f3bee8df53b142eba4f510bb75726ad20/busybox_arm64 |
| BusyBox 1.35.0, static musl | x86_64 | 1131168 | 6e123e7f3202a8c1e9b1f94d8941580a25135382b99e8d3e34fb858bba311348 | https://busybox.net/downloads/binaries/1.35.0-x86_64-linux-musl/busybox |

Audit, 2026-12-09: all four endpoints fetched fresh; checked bytes, SHA-256, header identification and machine (ARM64 183, x86_64 62). GitHub official metadata reports Bash release asset IDs 103052784 and 103052787 and matches exact sizes, but does not publish SHA digests for these assets. BusyBox ARM64 uses the exact last file-change commit, not main; its origin is a third-party build, not the BusyBox project's own release server. BusyBox x86_64 uses the project server. Corresponding source, patches, configuration and build scripts must be audited before redistributing or mirroring blobs.

Expected app behavior: setup follows only HTTPS redirects on the listed download-provider hosts; a bounded temporary download is not executable before verification and is atomically promoted into private app storage. A mismatching old Bash is replaced by the exact app-owned Android sh wrapper pending verified download; UI must not call that GNU Bash. Unusable BusyBox remains unavailable and its own wrappers are removed if they exactly match the generated content. Runtime pinning does not make the rest of the app sandbox stronger, improve credentials handling, or validate Google's separate agy updater.

Remaining integration QA: in an isolated ARM64 test app profile without existing runtime, trigger startup; verify downloaded files against these pins, check Bash --version and BusyBox --help, then exercise the terminal. Do not clear the user's existing app data to simulate a clean install. A clean cloud/device test is also pending for x86_64; verified upstream ELF metadata is not a device compatibility claim.

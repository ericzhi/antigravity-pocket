# Antigravity Pocket (Android)

> Open-source native Android client for **Google Antigravity CLI (`agy acp`)** — no Termux required.  
> 开源原生 Android 客户端：直连官方 `agy` 原生二进制与 Agent Client Protocol (ACP)，无需安装 Termux。

![Platform](https://img.shields.io/badge/Android-8.0%2B%20(arm64--v8a%20%2F%20x86__64)-3DDC84)
![Protocol](https://img.shields.io/badge/Protocol-ACP%20JSON--RPC%202.0-38BDF8)
![License](https://img.shields.io/badge/License-Apache%202.0-818CF8)

## v0.2.0 · Android preview / 安卓预览

这是独立签名的公开测试版，不覆盖内部调试版。支持可见项目目录、文件差异、网页预览和固定额度入口。详见 [使用与已知限制](docs/v0.2.0-preview.1.md)。安装包发布到 GitHub Releases，不存入仓库源码。

## Features / 核心特性

- **Zero Termux Required / 无需 Termux**：首次启动直接从 Google 官方发布清单下载 `android_arm64` / `android_amd64` 原生 Bionic 二进制并校验 **SHA-512** 指纹，独立运行在应用私有沙盒内。
- **Official ACP Protocol / 官方标准 ACP 协议**：通过 `agy acp`（JSON-RPC 2.0 over stdio）通信，无终端乱码解析，原生支持流式输出、模型切换、模式切换与双向权限审批。
- **Native Material 3 Compose UI / 原生流式交互**：
  - 实时流式 Markdown 渲染（标题、列表、表格、引用、行内代码）
  - 代码块多语言语法高亮 + 一键复制
  - 可折叠的 **思考过程（Thinking）** 卡片 + 实时耗时计时
  - 工具调用状态徽章 + 内联权限审批卡片
- **Dual Authentication / 双重登录方式**：支持官方 `agy acp --login`（Google 账号浏览器 OAuth 授权）与个人 **Gemini API Key**。

## Architecture / 架构说明

```text
+----------------------------------------------------------+
|  Antigravity Pocket (Kotlin + Jetpack Compose + M3)      |
|  - SetupScreen (Official manifest -> SHA-512 -> tar.gz)  |
|  - ChatScreen  (Streaming Markdown + ThinkingCard)       |
|  - AcpClient   (Bidirectional JSON-RPC 2.0 over stdio)   |
+----------------------------+-----------------------------+
                             | stdin / stdout (NDJSON)
                             v
+----------------------------------------------------------+
|  Official `agy acp` (Native Android Bionic arm64 binary) |
|  Stored in: /data/data/dev.agypocket.app/files/bin/agy   |
|  Links ONLY: libc.so, libm.so, libdl.so, liblog.so       |
+----------------------------------------------------------+
```

> **Why `targetSdk = 28`?**  
> On Android 10+ (API 29+), SELinux prevents apps with `targetSdk >= 29` from executing user-downloaded binaries located in writable `filesDir` (`app_data_file`). Setting `targetSdk = 28` (while compiling against `compileSdk = 35`) is a legacy compatibility choice for local development (not a Play Store or security certification).

## Build from Source / 本地编译

Requirements: JDK 17 + Android SDK Platform 35 (`build-tools;35.0.0`).

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Legal & Disclaimer / 合规声明

- This is an **unofficial, community-driven open-source client** licensed under **Apache-2.0**.
- **No proprietary Google binaries are bundled or redistributed** in this repository or in release APKs. The app downloads the official `agy` binary directly from Google's public release servers on the user's device and verifies its SHA-512 checksum.
- Google and Antigravity are trademarks of Google LLC.

- [Third-party notices and acknowledgments](THIRD_PARTY_NOTICES.md) distinguish source licenses, downloaded components and design references.

## Archive

See [ARCHIVE.md](ARCHIVE.md) for scope and binary exclusions.

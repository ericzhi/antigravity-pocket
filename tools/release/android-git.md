# Android 本机 Git: 路径和上线门槛（2026-12-09）

**结论：不要把官方 Termux 的 Git .deb 或从其他 APK 提取的 Git 直接放进来。** Termux 的配方可验证是 Android 版本，但缺省编译时依赖 Termux 私有前缀。配方硬编码了该前缀的 shell、Tcl，并依赖 libcurl、libexpat、libiconv、OpenSSL、PCRE2、zlib 等；取一个 ELF 不能得到可移植、可运行且可分发的功能。当前 App 不增加一个假装存在的 Git 命令，不要求用户再装 Termux、Linux 或 Node。

候选顺序：

1. **真 Git，先本地功能。** 用与 CPython launcher 相同的 Android ARM64 NDK（构建宿主 Linux 或 macOS，若使用官方 Termux 构建框架则使用明确的自定义应用前缀），固定上游 Git 发布源码、归档 SHA-256、NDK 版本和依赖。第一轮不启用 HTTPS/SSH 或其他不需依赖的命令，取 Git 的本地 init/status/add/diff/commit/log/branch 能力，报告远程尚不支持。区分开发用测试二进制与待分发包。必须验证 Bionic 链接和 16 KiB 页对齐、无 Termux 私有前缀、不依赖系统下同名命令。
2. **远程同步后来验。** 需要 HTTPS 时，使用满足客户端政策且许可兼容的 TLS 后端，映射独立的凭据交互，不记录令牌；需要 SSH 时另审 SSH 和密钥存储。固定依赖后在自己的隔离测试仓库验证。未实测前不承诺 clone/pull/push、LFS、submodule 或 hooks。
3. **界面不必等完整 CLI。** 如果只是查看改动，可以先从应用自身的文件快照做 diff，不标作 Git。若另选 Android-native Git 库，产品上仍要与真实 git CLI 脚本的兼容分开。

开启 Git 按钮前的真机证据：在全新的 app-private 测试工作区执行 git --version、init、写一个无害文件、status、add、diff --cached、使用 _仅测试仓库_ 的显式临时作者 commit，最后 log/branch；另验退出码及同一个工作区在 AI ACP 和手工终端路径一致。不要修改用户全局 git 配置，不访问真实凭据。失败保留“未启用”，不回落到其他目录。

分发闸：Git 主项目 COPYING 指明 GPLv2，若提供已编译 Git，配套提供该版完整对应源码/补丁/配置/构建安装脚本，以及每个分发依赖的许可；一并复核选定 TLS 等组合的许可。更新任何一项，就与新的二进制摘要重新绑定。不能借用户授权替代许可证义务。未经核实不引入预编译二进制。

第一方参考：
- https://github.com/git/git/blob/master/COPYING
- https://github.com/termux/termux-packages/blob/master/packages/git/build.sh
- https://github.com/termux/termux-packages/wiki/Building-packages
- https://developer.android.com/ndk/downloads

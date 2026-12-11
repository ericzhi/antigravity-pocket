# 发布前一道闸（内部，2026-12-09）

**决策：源码预览、公开 APK、Google Play 分开。** 现有调试包仅用于已授权的本机/平板测试，不是可发布 APK。这里的脚本只检查可机器验证的证据，不自动上传，也不代替复核。

## 1. 源码预览

1. 从干净的已审查提交制作，不打包工作目录。保留自己的 LICENSE、第三方声明、构建脚本和生成方法。
2. 排除签名材料、账户缓存/令牌、私有项目文件、日志、构建缓存、*.apk 和生成的 Python ZIP。仅有 Git 规则不是排除证据，要实际检查最终压缩包或已跟踪文件。
3. 确认无第三方 UI/商标素材误混，并以非官方身份表述。不开启公开下载、不附现有 debug APK，直至用户另行授权。

## 2. 公开 APK（侧载）

1. 审计最终 APK 的内容及所有依赖，而不是只审查仓库；以 APK 和嵌套 runtime 的实际 SHA-256 绑定材料。选择**不内置 Python**可以减少一个分发范围，但如果仍有自动下载，下载和系统兼容性审查不能跳过。
2. 内置 Python ZIP 时，APK 的确在分发 CPython 及其依赖，不因“可选启用”而改变。必须纳入 Python.org 对应版本的完整许可和版权声明、OpenSSL 3.x 的 Apache-2.0 LICENSE 和在有适用 NOTICE 时随附的 NOTICE、pip wheel 对应版本的 MIT 许可与其 vendored 库许可。保留版本、上游链接及原包哈希。在已审查的 APK 同批次发布材料列出 SQLite 公共领域说明、其他 CPython 归入的库和许可证。不要把包内有一份 CPython LICENSE 等同于全套已完成。核查 CPython 原包内的 openssl、sqlite 之外嵌入/静态链接依赖、pip 的 vendored 内容、Gradle 依赖及 APK META-INF 许可筛除。Android 包内路径在脚本中已预留：assets/release-notices/{CPYTHON,OPENSSL,PIP,COMPONENTS}.txt。
3. agy、Bash、BusyBox 目前按“外部取得，不随 APK 分发”核验。逐项保存官方来源、精确版本、可信签名或域分离的固定哈希。移动分支 URL 及仅 ELF 魔数检查不足；若无法复核，则发布构建关闭对应下载。若改为镜像、在 APK 内嵌、随下载一同提供，重新审查 Google CLI 的授权及 GPL 对应源码；不能拿“仓库开源”替代精确二进制的源码、补丁、配置、构建/安装脚本。
4. 用独立记录的非调试发布公钥摘要验证签名，核查应用 ID、数据保留/升级兼容；首次启动、登录、离线、终端、Python、卸载/升级、至少一个较现代 Android 和对应 ABI 真机验证。记录对账号指标、权限和自动执行的边界；确认不会读取或上传额外信息。
5. 最终清单和用户授权齐备才上传。示例：
   powershell -NoProfile -File .\tools\release\check-apk.ps1 -Apk .\path\to\release.apk -Channel PublicSideload -ApprovedSigningCertificateSha256 <independently-recorded-sha256>
   坠入机械判定 result=blocked 时退出码 2；mechanical-pass-only 也不表示合规或授权。

## 3. Google Play 单独排期

当前 targetSdk 28 不满足 Play 新应用和更新的 API 36 要求。Android 10 对目标 API 29 及以上的应用限制直接执行写入应用目录的程序；Play 也有单独的外部可执行代码下载政策。现有 App 依赖从私有可写目录启动下载的原生 agy、Bash、BusyBox 和按需解包的 Python CLI，不能靠改一个版本号就发布。对 Play 路径先重构为满足 Android 要求的应用包内原生运行组件或许可明确的其他架构，具体 agy 分发授权、可执行代码政策和可用性单独验证。不要承诺审核通过。

官方依据：
- https://www.python.org/downloads/release/python-31410/
- https://openssl-library.org/source/license/
- https://www.sqlite.org/copyright.html
- https://github.com/pypa/pip
- https://support.google.com/googleplay/android-developer/answer/11926878
- https://support.google.com/googleplay/android-developer/answer/16559646
- https://developer.android.com/about/versions/10/behavior-changes-10

### 当前 ARM64 Python 资产的声明

在同一工作树运行：
    pwsh -NoProfile -File .\tools\release\generate-python-notices.ps1

生成器先核对已审查 runtime ZIP SHA-256，再按原字节保留 CPython 和嵌套 wheel 的许可、NOTICE、AUTHORS 与 vendor 清单，读取 OpenSSL 等精确版本的上游声明，写出来源索引和 SHA-256 清单。官方 OpenSSL 3.5.9 标签的 NOTICE 路径返回 404；已保留其完整 LICENSE.txt 和 ACKNOWLEDGEMENTS.md，不杜撰 NOTICE。源自实机版本信息的 SQLite 3.53.4 使用上游公共领域声明。APK 审计时须检查这些文件确实进入最终签名产物。

另外，实际 ZIP 的 _sysconfigdata__android_aarch64-linux-android.py 确认 bz2、ctypes、decimal、lzma、pyexpat、ssl、sqlite3 和 zstd 组件及其链接标志。上游构建配方和精确二进制应配套审计；清单并未代表全部静态/原生模块的法律复核。当前资产仍含 CPython 测试目录、setuptools 79.0.1 测试 wheel 和两个无独立许可文件的合成 wheel 测试夹具。建议下次构建剥离整个 stdlib/test 再重新批准哈希，不要给不确定的夹具编造许可说明。公开 APK 签名、原生运行依赖、Gradle 依赖通知及分发授权仍是独立闸门。

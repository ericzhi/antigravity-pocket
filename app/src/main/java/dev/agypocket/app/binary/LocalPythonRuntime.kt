package dev.agypocket.app.binary

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** Installs a signed APK asset into app-private storage only after an explicit tap. */
class LocalPythonRuntime(private val context: Context) {
    companion object {
        const val VERSION = "3.14.10"
        private const val ASSET = "local-python/python-3.14.10-arm64.zip"
        private const val LIMIT = 160L * 1024 * 1024
        private val lock = Mutex()
    }

    private val root get() = File(context.filesDir, "python-$VERSION")
    private val bin get() = File(context.filesDir, "bin")
    private val installedMarker get() = File(root, ".ready")

    val available: Boolean
        get() = Build.SUPPORTED_ABIS.contains("arm64-v8a") &&
            context.assets.list("local-python").orEmpty().any { it == ASSET.substringAfter('/') }

    val installed: Boolean
        get() = installedMarker.isFile && File(root, "python3").canExecute() &&
            File(bin, "python3").canExecute() && File(bin, "python").canExecute()

    suspend fun install(): Unit = lock.withLock {
        withContext(Dispatchers.IO) {
            if (installed) {
                refreshIntegration()
                return@withContext
            }
            check(available) { "此安装包不包含适用于本机的 Python 运行环境。" }
            check(context.filesDir.usableSpace > LIMIT) { "至少留出 160 MB 存储空间，再启用 Python。" }
            if (!installedMarker.isFile || !File(root, "python3").canExecute()) {
                val staging = Files.createTempDirectory(context.filesDir.toPath(), "python-staging-").toFile()
                try {
                    unpack(staging)
                    val launcher = File(staging, "python3")
                    check(launcher.isFile && launcher.setExecutable(true, true)) { "Python 启动器不可执行。" }
                    smokeCheck(staging)
                    if (root.exists() && !root.deleteRecursively()) throw IOException("无法清理未完成的 Python 安装。")
                    File(staging, ".ready").writeText(VERSION)
                    Files.move(staging.toPath(), root.toPath(), ATOMIC_MOVE)
                } finally {
                    staging.deleteRecursively()
                }
            }
            refreshIntegration()
        }
    }

    /**
     * Upgrade existing user opt-in installations too. Call from background startup
     * before the terminal and ACP launches; this does not activate Python or pip.
     */
    suspend fun refreshInstalledIntegration(): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!installed) return@withContext false
            refreshIntegration()
        }
    }

    private fun refreshIntegration(): Boolean {
        val trustReady = PythonAndroidCaStore.refresh(File(root, "android-system-roots.pem"))
        writePythonLaunchers()
        if (hasPipModule()) writePipLaunchers()
        writeHttpsFetch()
        return trustReady
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"

    private fun writePythonLaunchers() {
        val d = "$"
        val script = """
            #!/system/bin/sh
            runtime=${shellQuote(root.absolutePath)}
            export POCKET_PYTHON_HOME="${d}runtime"
            export LD_LIBRARY_PATH="${d}runtime/lib"
            export OPENSSL_MODULES="${d}runtime/lib/ossl-modules"
            if [ -z "${d}{SSL_CERT_FILE+x}${d}{SSL_CERT_DIR+x}" ] && [ -r "${d}runtime/android-system-roots.pem" ]; then
              export SSL_CERT_FILE="${d}runtime/android-system-roots.pem"
              if [ -z "${d}{PIP_CERT+x}${d}{REQUESTS_CA_BUNDLE+x}${d}{CURL_CA_BUNDLE+x}" ]; then
                export PIP_CERT="${d}SSL_CERT_FILE"
              fi
            fi
            exec "${d}runtime/python3" "${d}@"
        """.trimIndent() + "\n"
        writeExecutableShim("python", script)
        writeExecutableShim("python3", script)
    }

    private fun writeHttpsFetch() {
        val scriptFile = File(root, "pocket-fetch.py")
        val source = context.assets.open("pocket-fetch.py").bufferedReader().use { it.readText() }
        if (Files.isSymbolicLink(scriptFile.toPath()) || !scriptFile.isFile || scriptFile.readText() != source) {
            val staging = File.createTempFile(".fetch-", ".py", root)
            try {
                staging.writeText(source)
                Files.move(staging.toPath(), scriptFile.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally { staging.delete() }
        }
        val d = "$"
        val python = shellQuote(File(bin, "python3").absolutePath)
        writeExecutableShim("pocket-fetch", "#!/system/bin/sh\nexec $python -I ${shellQuote(scriptFile.absolutePath)} \"$d@\"\n")
    }

    private fun hasPipModule(): Boolean =
        File(root, "lib/python3.14/site-packages/pip/__main__.py").isFile

    private fun writePipLaunchers() {
        val d = "$"
        val script = "#!/system/bin/sh\nexec ${shellQuote(File(bin, "python3").absolutePath)} -I -m pip \"${d}@\"\n"
        writeExecutableShim("pip", script)
        writeExecutableShim("pip3", script)
    }

    private fun writeExecutableShim(name: String, contents: String) {
        bin.mkdirs()
        val destination = File(bin, name)
        if (!Files.isSymbolicLink(destination.toPath()) && destination.isFile && destination.canExecute() &&
            destination.length() == contents.toByteArray().size.toLong() && destination.readText() == contents
        ) return
        val temp = File.createTempFile(".python-", ".tmp", bin)
        try {
            temp.writeText(contents)
            check(temp.setExecutable(true, true)) { "无法创建 Python 命令：$name。" }
            Files.move(temp.toPath(), destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    data class PipStatus(val version: String?, val bundledWheelPresent: Boolean)

    /** Always probe the same app-private launcher used in the terminal, with isolated imports. */
    suspend fun readPipStatus(): PipStatus = lock.withLock {
        withContext(Dispatchers.IO) {
            if (installed) refreshIntegration()
            probePip()
        }
    }

    /**
     * Explicit offline action. CPython ensurepip uses its bundled wheel, not an index.
     * No third-party package or remote executable is downloaded.
     */
    suspend fun enableBundledPip(): PipStatus = lock.withLock {
        withContext(Dispatchers.IO) {
            check(installed) { "先启用本机 Python。" }
            val current = probePip()
            if (current.version != null) {
                writePipLaunchers()
                return@withContext current
            }
            check(current.bundledWheelPresent) { "这个 Python 运行包没有内置 pip 安装包。" }
            check(context.filesDir.usableSpace >= 32L * 1024 * 1024) { "至少留出 32 MB 存储空间，再启用 pip。" }
            val result = runPython(60, "-I", "-B", "-m", "ensurepip", "--default-pip")
            check(result.first == 0) { "内置 pip 没有成功启用，未从网络下载任何东西。" }
            val ready = probePip()
            check(ready.version != null) { "pip 安装已返回，但命令未通过本机验证。" }
            writePipLaunchers()
            ready
        }
    }

    private fun probePip(): PipStatus {
        if (!installed) return PipStatus(null, false)
        val wheels = File(root, "lib/python3.14/ensurepip/_bundled")
        val bundled = wheels.listFiles()?.any { it.isFile && it.name.startsWith("pip-") && it.name.endsWith(".whl") } == true
        val version = runCatching {
            val (code, output) = runPython(8, "-I", "-B", "-m", "pip", "--version")
            if (code == 0) Regex("""(?m)^pip ([0-9][0-9A-Za-z.+!-]*) from """)
                .find(output)?.groupValues?.get(1) else null
        }.getOrNull()
        return PipStatus(version, bundled)
    }

    private fun runPython(timeoutSeconds: Long, vararg args: String): Pair<Int, String> {
        val scratch = Files.createTempDirectory(context.cacheDir.toPath(), "python-pip-").toFile()
        val transcript = File(scratch, "stdout")
        try {
            val builder = ProcessBuilder(listOf(File(bin, "python3").absolutePath) + args)
                .directory(scratch)
                .redirectErrorStream(true)
                .redirectOutput(transcript)
            val environment = builder.environment()
            environment.keys.filter { it.startsWith("PIP_") || it.startsWith("PYTHON") }.forEach { environment.remove(it) }
            environment["PIP_CONFIG_FILE"] = "/dev/null"
            environment["PIP_NO_INDEX"] = "1"
            environment["PIP_DISABLE_PIP_VERSION_CHECK"] = "1"
            environment["TMPDIR"] = scratch.absolutePath
            val process = builder.start()
            try {
                process.outputStream.close()
                if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                    throw IOException("检查 Python 工具超时，请重试。")
                }
                val bytes = ByteArray(16 * 1024)
                val output = transcript.inputStream().use { input ->
                    val count = input.read(bytes).coerceAtLeast(0)
                    String(bytes, 0, count, Charsets.UTF_8)
                }
                return process.exitValue() to output
            } finally {
                if (process.isAlive) {
                    process.destroyForcibly()
                    runCatching { process.waitFor(2, TimeUnit.SECONDS) }
                }
            }
        } finally {
            scratch.deleteRecursively()
        }
    }

    private fun unpack(directory: File) {
        val canonical = directory.canonicalFile.toPath()
        var total = 0L
        var entries = 0
        context.assets.open(ASSET).use { data ->
            ZipInputStream(data.buffered()).use { zip ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    check(++entries <= 16_000) { "Python 运行包文件过多。" }
                    val target = File(directory, entry.name).canonicalFile
                    val valid = target.toPath().startsWith(canonical) && target.toPath() != canonical &&
                        (entry.name == "python3" || entry.name.startsWith("lib/"))
                    check(valid) { "Python 运行包含有无效路径。" }
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        check(target.createNewFile()) { "Python 运行包含有重复文件。" }
                        target.outputStream().buffered().use { out ->
                            while (true) {
                                val count = zip.read(buffer)
                                if (count == -1) break
                                total += count
                                check(total <= LIMIT) { "Python 运行包超出预计大小。" }
                                out.write(buffer, 0, count)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
        }
    }

    private fun smokeCheck(directory: File) {
        val output = File(directory, "probe.txt")
        val code = "import pathlib, sqlite3, ssl, sys; assert sys.version.split()[0] == '$VERSION'; print('POCKET_PYTHON_OK')"
        val process = ProcessBuilder(File(directory, "python3").absolutePath, "-I", "-B", "-c", code)
            .directory(directory)
            .redirectErrorStream(true)
            .redirectOutput(output)
            .also { builder ->
                builder.environment()["POCKET_PYTHON_HOME"] = directory.absolutePath
                builder.environment()["LD_LIBRARY_PATH"] = File(directory, "lib").absolutePath
                builder.environment()["OPENSSL_MODULES"] = File(directory, "lib/ossl-modules").absolutePath
            }
            .start()
        try {
            if (!process.waitFor(8, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                throw IOException("验证 Python 运行环境超时。")
            }
            check(process.exitValue() == 0 && output.readText().lineSequence().any { it == "POCKET_PYTHON_OK" }) {
                "Python 运行环境未通过平板兼容性检查。"
            }
        } finally {
            output.delete()
        }
    }
}

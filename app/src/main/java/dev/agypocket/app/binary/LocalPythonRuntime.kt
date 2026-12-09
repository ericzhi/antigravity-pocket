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
            if (installed) return@withContext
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
            bin.mkdirs()
            val escape = "$"
            val script = """
                #!/system/bin/sh
                runtime='${root.absolutePath.replace("'", "'\"'\"'")}'
                export POCKET_PYTHON_HOME="${escape}runtime"
                export LD_LIBRARY_PATH="${escape}runtime/lib"
                export OPENSSL_MODULES="${escape}runtime/lib/ossl-modules"
                exec "${escape}runtime/python3" "${escape}@"
            """.trimIndent() + "\n"
            for (name in listOf("python", "python3")) {
                val temp = File.createTempFile(".python-", ".tmp", bin)
                try {
                    temp.writeText(script)
                    check(temp.setExecutable(true, true)) { "无法创建 Python 命令。" }
                    Files.move(temp.toPath(), File(bin, name).toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                } finally {
                    temp.delete()
                }
            }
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

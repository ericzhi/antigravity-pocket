package dev.agypocket.app.binary

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.MessageDigest

/** Fixed, APK-bundled tools for the private ARM64 build. Never downloads or replaces an existing command. */
internal class LocalDataTools(private val context: Context) {
    private data class Tool(val name: String, val size: Long, val sha: String)
    private val bin = File(context.filesDir, "bin")
    private val tools = listOf(
        Tool("jq", 909416, "62789b098ca59362fa3cd385e0b08ecb607cd65a57c43b03ec2c7a518c144140"),
        Tool("sqlite3", 1830808, "56c379bb10b7cf036896e08b29182c47a882d4ed90247d384c0c5123d4943832"),
    )

    fun included(): Boolean = Build.SUPPORTED_ABIS.contains("arm64-v8a") &&
        context.assets.list("local-cli").orEmpty().toSet().containsAll(tools.map { it.name })

    suspend fun ready(): Boolean = withContext(Dispatchers.IO) { tools.all { valid(File(bin, it.name), it) } }

    suspend fun enable() = gate.withLock {
        withContext(Dispatchers.IO) {
            check(included()) { "这个安装包没有附带本机数据工具。" }
            check(bin.isDirectory || bin.mkdirs())
            check(bin.canonicalFile == bin.absoluteFile)
            val missing = tools.filterNot { valid(File(bin, it.name), it) }
            fun absent(file: File) = !Files.exists(file.toPath(), NOFOLLOW_LINKS)
            check(missing.all { absent(File(bin, it.name)) }) { "已有同名命令，Pocket 不会覆盖。" }
            val staged = mutableListOf<Pair<File, File>>()
            try {
                for (tool in missing) {
                    val dest = File(bin, tool.name)
                    val tmp = File.createTempFile(".pocket-cli-", ".tmp", bin)
                    staged.add(tmp to dest)
                    context.assets.open("local-cli/" + tool.name).use { input ->
                        tmp.outputStream().use { output ->
                            val buffer = ByteArray(65536)
                            var total = 0L
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                total += n
                                check(total <= tool.size)
                                output.write(buffer, 0, n)
                            }
                        }
                    }
                    check(tmp.setExecutable(true, true) && valid(tmp, tool)) { "工具校验失败，未启用。" }
                }
                for ((tmp, dest) in staged) {
                    check(absent(dest)) { "已有同名命令，Pocket 不会覆盖。" }
                    // A hard link publishes atomically without replacing a name that appeared during verification.
                    Files.createLink(dest.toPath(), tmp.toPath())
                }
            } finally {
                staged.forEach { (tmp, _) -> tmp.delete() }
            }
        }
    }

    private fun valid(file: File, tool: Tool): Boolean = runCatching {
        if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) || !file.canExecute() || file.length() != tool.size) {
            return@runCatching false
        }
        val hash = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(file.toPath(), NOFOLLOW_LINKS).use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                hash.update(buffer, 0, n)
            }
        }
        hash.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) } == tool.sha
    }.getOrDefault(false)

    private companion object { val gate = Mutex() }
}

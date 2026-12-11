package dev.agypocket.app.binary

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest

/** Opt-in APK asset, never downloads or runs code from an arbitrary runtime bundle. */
internal class LocalGitRuntime(private val context: Context) {
    companion object {
        const val VERSION = "2.56.1"
        private const val ASSET = "local-git/git"
        private const val SHA = "cc6028c3e8726b3b7299813383a0b1b0a374132b95fc19665fdb41bedcb46762"
        private const val SIZE = 3_875_120L
        private val gate = Mutex()
    }
    private val bin = File(context.filesDir, "bin")
    private val git = File(bin, "git")

    fun included(): Boolean = Build.SUPPORTED_ABIS.contains("arm64-v8a") &&
        context.assets.list("local-git").orEmpty().contains("git")

    fun ready(): Boolean = git.isFile && git.canExecute() &&
        !Files.isSymbolicLink(git.toPath()) && git.length() == SIZE && hash(git) == SHA

    suspend fun enable(): Unit = gate.withLock {
        withContext(Dispatchers.IO) {
            check(included()) { "这个 APK 不包含本机 Git。" }
            if (ready()) return@withContext
            check(!Files.exists(git.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                "已有来源不同的 Git，Pocket 不会覆盖。"
            }
            bin.mkdirs()
            val stage = File.createTempFile(".git-candidate-", ".tmp", bin)
            try {
                context.assets.open(ASSET).use { input ->
                    stage.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            check(total <= SIZE) { "Git 安装包大小不符。" }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                check(stage.length() == SIZE && hash(stage) == SHA) { "Git 校验失败，未安装。" }
                check(stage.setExecutable(true, true)) { "无法启用本机 Git。" }
                check(!Files.exists(git.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) { "已有 Git，未覆盖。" }
                Files.move(stage.toPath(), git.toPath(), ATOMIC_MOVE)
            } finally { stage.delete() }
        }
    }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}

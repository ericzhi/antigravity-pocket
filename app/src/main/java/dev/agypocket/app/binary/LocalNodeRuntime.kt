package dev.agypocket.app.binary

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** Offline, opt-in runtime from the signed private APK, not an npm or MCP installer. */
internal class LocalNodeRuntime(private val context: Context) {
    companion object {
        const val VERSION = "24.24.0"
        private const val NPM_VERSION = "11.21.3"
        private const val ASSET_DIR = "local-node"
        private const val ZIP = "$ASSET_DIR/node-runtime.zip"
        private const val ARCHIVE_LIMIT = 128L * 1024 * 1024
        private const val EXPANDED_LIMIT = 300L * 1024 * 1024
        private val gate = Mutex()
    }

    private val target = File(context.filesDir, "pocket-node-$VERSION")
    private val bin = File(context.filesDir, "bin")
    private val mainFiles = mapOf("node" to "bin/node", "npm" to "npm/bin/npm-cli.js", "npx" to "npm/bin/npx-cli.js")

    fun included(): Boolean = Build.SUPPORTED_ABIS.contains("arm64-v8a") &&
        context.assets.list(ASSET_DIR).orEmpty().toSet().containsAll(listOf("node-runtime.zip", "sha256.txt"))

    private fun quoted(s: String): String = "'" + s.replace("'", "'\\''") + "'"
    private fun script(runtime: File, entry: String): String {
        val exe = quoted(File(runtime, "bin/node").absolutePath)
        val arg = if (entry == "node") "" else " " + quoted(File(runtime, mainFiles.getValue(entry)).absolutePath)
        return "#!/system/bin/sh\nexec $exe$arg " + "\"\$@\"\n"
    }

    private fun regular(f: File) = Files.isRegularFile(f.toPath(), NOFOLLOW_LINKS)

    suspend fun ready(): Boolean = withContext(Dispatchers.IO) { runCatching {
        target.isDirectory && target.absoluteFile == target.canonicalFile &&
            mainFiles.all { (name, rel) ->
                val wrapper = File(bin, name)
                regular(File(target, rel)) && regular(wrapper) && wrapper.canExecute() &&
                    wrapper.length() <= 2048L && wrapper.readText() == script(target, name)
            }
    }.getOrDefault(false) }

    suspend fun enable() = gate.withLock {
        withContext(Dispatchers.IO) {
            check(included()) { "这个安装包未附带 Node.js。" }
            check(bin.isDirectory || bin.mkdirs())
            check(bin.absoluteFile == bin.canonicalFile)
            val sha = context.assets.open("$ASSET_DIR/sha256.txt").bufferedReader().use { input ->
                val chars = CharArray(80)
                val n = input.read(chars)
                check(n in 64..79 && input.read() == -1)
                String(chars, 0, n).trim()
            }
            check(sha.matches(Regex("[a-f0-9]{64}"))) { "Node.js 校验信息无效。" }
            mainFiles.keys.forEach { name ->
                val f = File(bin, name)
                check(!Files.exists(f.toPath(), NOFOLLOW_LINKS) ||
                    (regular(f) && f.canExecute() && f.length() <= 2048L && f.readText() == script(target, name))) {
                    "找到同名工具，Pocket 未覆盖。"
                }
            }
            if (!Files.exists(target.toPath(), NOFOLLOW_LINKS)) {
                val stage = Files.createTempDirectory(context.filesDir.toPath(), ".pocket-node-").toFile()
                try {
                    val archive = File(stage, "container.zip")
                    val digest = MessageDigest.getInstance("SHA-256")
                    var total = 0L
                    context.assets.open(ZIP).use { input ->
                        archive.outputStream().use { output ->
                            val buf = ByteArray(65536)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                total += n
                                check(total <= ARCHIVE_LIMIT)
                                digest.update(buf, 0, n)
                                output.write(buf, 0, n)
                            }
                        }
                    }
                    check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) } == sha) {
                        "Node.js 校验未通过，未启用。"
                    }
                    val payload = File(stage, "payload").apply { check(mkdir()) }
                    extract(archive, payload)
                    val node = File(payload, "bin/node")
                    check(regular(node) && node.setExecutable(true, true))
                    mainFiles.values.forEach { check(regular(File(payload, it))) }
                    probe(payload, node, listOf("--version"), "v$VERSION")
                    probe(payload, node, listOf(File(payload, mainFiles.getValue("npm")).absolutePath, "--version"), NPM_VERSION)
                    probe(payload, node, listOf(File(payload, mainFiles.getValue("npx")).absolutePath, "--version"), NPM_VERSION)
                    check(!Files.exists(target.toPath(), NOFOLLOW_LINKS))
                    Files.move(payload.toPath(), target.toPath(), ATOMIC_MOVE)
                } finally {
                    stage.deleteRecursively()
                }
            }
            check(target.isDirectory && target.absoluteFile == target.canonicalFile &&
                mainFiles.values.all { regular(File(target, it)) } && File(target, "bin/node").canExecute())
            mainFiles.keys.forEach { name ->
                val dest = File(bin, name)
                if (!Files.exists(dest.toPath(), NOFOLLOW_LINKS)) {
                    val temp = File.createTempFile(".pocket-node-launcher-", ".tmp", bin)
                    try {
                        temp.writeText(script(target, name))
                        check(temp.setExecutable(true, true))
                        Files.createLink(dest.toPath(), temp.toPath())
                    } finally { temp.delete() }
                }
            }
        }
    }

    private fun extract(archive: File, payload: File) {
        val root = payload.canonicalFile.toPath()
        val seen = mutableSetOf<String>()
        var total = 0L
        ZipInputStream(BufferedInputStream(archive.inputStream())).use { zip ->
            val buf = ByteArray(65536)
            while (true) {
                val entry = zip.nextEntry ?: break
                val path = entry.name.removeSuffix("/")
                check(path.length in 1..512 && seen.size < 15000 && seen.add(path) &&
                    '\\' !in path && '\u0000' !in path &&
                    path.split('/').none { it.isEmpty() || it == "." || it == ".." } &&
                    (path in setOf("bin", "bin/node", "npm", "notices") ||
                        path.startsWith("npm/") || path.startsWith("notices/")))
                val file = File(payload, path)
                check(file.canonicalFile.toPath().startsWith(root))
                if (entry.isDirectory) {
                    check(file.isDirectory || file.mkdirs())
                } else {
                    check(file.parentFile?.let { it.isDirectory || it.mkdirs() } == true && file.createNewFile())
                    file.outputStream().use { output ->
                        while (true) {
                            val n = zip.read(buf)
                            if (n < 0) break
                            total += n
                            check(total <= EXPANDED_LIMIT)
                            output.write(buf, 0, n)
                        }
                    }
                }
                zip.closeEntry()
            }
        }
    }

    private fun probe(root: File, node: File, args: List<String>, expected: String) {
        val out = File.createTempFile(".probe-", ".txt", root)
        try {
            val builder = ProcessBuilder(listOf(node.absolutePath) + args)
                .directory(root).redirectErrorStream(true).redirectOutput(out)
            builder.environment().apply {
                put("HOME", root.absolutePath)
                put("NPM_CONFIG_UPDATE_NOTIFIER", "false")
                put("NPM_CONFIG_OFFLINE", "true")
            }
            val process = builder.start()
            try {
                check(process.waitFor(15, TimeUnit.SECONDS) && process.exitValue() == 0 &&
                    out.length() <= 1024 && out.readText().trim() == expected) {
                    "Node.js 或 npm/npx 未通过本机启动检查。"
                }
            } finally { if (process.isAlive) process.destroyForcibly() }
        } finally { out.delete() }
    }
}

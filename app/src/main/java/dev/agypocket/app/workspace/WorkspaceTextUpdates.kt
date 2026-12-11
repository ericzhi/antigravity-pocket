package dev.agypocket.app.workspace

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/**
 * Edit an existing UTF-8 file within one private workspace only. Run on Dispatchers.IO.
 * Writes from this helper serialize and are rechecked after staging. Other same-UID
 * processes do not share this lock: portable NIO has no compare-and-swap rename.
 */
internal object WorkspaceTextUpdates {
    const val MAX_EDIT_BYTES = 512_000
    private val gate = Any()
    private val digestSyntax = Regex("[0-9a-f]{64}")

    data class Snapshot(val text: String, val sha256: String)
    sealed interface SaveResult {
        data class Saved(val sha256: String) : SaveResult
        data class Conflict(val message: String) : SaveResult
        data class Rejected(val message: String) : SaveResult
        data class Failed(val message: String) : SaveResult
    }

    class InvalidDocument(message: String) : IllegalArgumentException(message)

    fun read(workspacesRoot: File, workspaceDir: File, target: File): Snapshot = synchronized(gate) {
        try {
            val bytes = readBytes(scopedTarget(workspacesRoot, workspaceDir, target))
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val text = decoder.decode(ByteBuffer.wrap(bytes)).toString()
            if ('\u0000' in text) throw InvalidDocument("这不是可编辑的 UTF-8 文本文档。")
            Snapshot(text, fingerprint(bytes))
        } catch (_: NoSuchFileException) {
            throw InvalidDocument("文件已移动或删除。")
        } catch (_: CharacterCodingException) {
            throw InvalidDocument("这不是可编辑的 UTF-8 文本文档。")
        }
    }

    fun save(
        workspacesRoot: File,
        workspaceDir: File,
        target: File,
        expectedSha256: String,
        newText: String,
    ): SaveResult = synchronized(gate) {
        if (!digestSyntax.matches(expectedSha256) || newText.length > MAX_EDIT_BYTES || '\u0000' in newText) {
            return@synchronized SaveResult.Rejected("文件不是可编辑文本、内容太大，或缺少原始版本。")
        }
        val replacement = try {
            val encoded = Charsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(java.nio.CharBuffer.wrap(newText))
            ByteArray(encoded.remaining()).also { encoded.get(it) }
        } catch (_: CharacterCodingException) {
            return@synchronized SaveResult.Rejected("内容不能完整编码为 UTF-8。")
        }
        if (replacement.size > MAX_EDIT_BYTES) {
            return@synchronized SaveResult.Rejected("文件超过 512 KB，未保存。")
        }
        var scratch: Path? = null
        try {
            val location = scopedTarget(workspacesRoot, workspaceDir, target)
            val parent = location.parent
            val parentBefore = attributes(parent)
            val before = attributes(location)
            if (before.size() > MAX_EDIT_BYTES) {
                return@synchronized SaveResult.Conflict("文件已变更，且已超过可编辑大小。未覆盖原文件。")
            }
            if (fingerprint(readBytes(location)) != expectedSha256) {
                return@synchronized SaveResult.Conflict(changed())
            }
            val newSha256 = fingerprint(replacement)
            if (newSha256 == expectedSha256) return@synchronized SaveResult.Saved(newSha256)

            val staged = Files.createTempFile(parent, ".pocket-text-", ".tmp")
            scratch = staged
            setPermissionIfSupported(location, staged)
            FileChannel.open(staged, WRITE, NOFOLLOW_LINKS).use { stream ->
                val buffer = ByteBuffer.wrap(replacement)
                while (buffer.hasRemaining()) stream.write(buffer)
                stream.force(true)
            }

            val verified = scopedTarget(workspacesRoot, workspaceDir, target)
            val parentNow = attributes(verified.parent)
            val current = attributes(verified)
            if (verified != location || parentBefore.fileKey() != parentNow.fileKey() ||
                before.fileKey() != current.fileKey() || current.size() > MAX_EDIT_BYTES ||
                fingerprint(readBytes(verified)) != expectedSha256
            ) return@synchronized SaveResult.Conflict(changed())

            Files.move(staged, verified, ATOMIC_MOVE, REPLACE_EXISTING)
            scratch = null
            SaveResult.Saved(newSha256)
        } catch (_: NoSuchFileException) {
            SaveResult.Conflict("文件或项目目录已移动或删除。未覆盖任何文件；请保留草稿。")
        } catch (_: AtomicMoveNotSupportedException) {
            SaveResult.Failed("此存储位置不支持安全替换。未覆盖原文件；请保留草稿。")
        } catch (e: InvalidDocument) {
            SaveResult.Rejected(e.message ?: "文件不可编辑。")
        } catch (_: Exception) {
            SaveResult.Failed("保存未完成。请保留草稿，并检查存储空间和文件权限。")
        } finally {
            scratch?.let { file ->
                // Never follow a relocated parent (or delete elsewhere) while cleaning scratch.
                runCatching {
                    val original = scopedTarget(workspacesRoot, workspaceDir, target, requireTarget = false).parent
                    if (file.parent == original && !Files.isSymbolicLink(original)) Files.deleteIfExists(file)
                }
            }
        }
    }

    private fun scopedTarget(root: File, workspace: File, target: File, requireTarget: Boolean = true): Path {
        val lexicalRoot = absolute(root)
        requireDirectory(lexicalRoot)
        val realRoot = root.canonicalFile.toPath()
        requireDirectory(realRoot)
        val relativeWorkspace = relativeFrom(absolute(workspace), lexicalRoot, realRoot)
        val relativeTarget = relativeFrom(absolute(target), lexicalRoot, realRoot)
        if (relativeWorkspace.nameCount != 1 || relativeWorkspace.toString().isBlank() ||
            relativeTarget.nameCount < 2 || !relativeTarget.startsWith(relativeWorkspace)
        ) throw InvalidDocument("只能编辑当前项目内的文件。")

        var current = realRoot
        for (index in 0 until relativeTarget.nameCount - 1) {
            current = current.resolve(relativeTarget.getName(index))
            requireDirectory(current)
            if (current.toRealPath() != current) throw InvalidDocument("不支持项目中的文件夹链接。")
        }
        val file = current.resolve(relativeTarget.fileName)
        if (requireTarget && !attributes(file).isRegularFile) throw InvalidDocument("不支持链接、目录或特殊文件。")
        return file
    }

    private fun absolute(file: File): Path {
        val path = file.toPath()
        if (!path.isAbsolute || path.any { it.toString() == ".." || it.toString() == "." }) {
            throw InvalidDocument("只能编辑当前项目内的文件。")
        }
        return path.normalize()
    }

    private fun relativeFrom(path: Path, lexical: Path, real: Path): Path = when {
        path.startsWith(lexical) -> lexical.relativize(path)
        path.startsWith(real) -> real.relativize(path)
        else -> throw InvalidDocument("只能编辑当前项目内的文件。")
    }

    private fun requireDirectory(path: Path) {
        if (!attributes(path).isDirectory) throw InvalidDocument("不支持链接、无效目录或不在项目内的位置。")
    }

    private fun attributes(path: Path): BasicFileAttributes =
        Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)

    private fun readBytes(path: Path): ByteArray {
        val initial = attributes(path)
        if (!initial.isRegularFile) throw InvalidDocument("不支持链接、目录或特殊文件。")
        if (initial.size() > MAX_EDIT_BYTES) throw InvalidDocument("文件超过 512 KB，只可预览。")
        val result = ByteArrayOutputStream(initial.size().toInt())
        FileChannel.open(path, READ, NOFOLLOW_LINKS).use { stream ->
            val buffer = ByteBuffer.allocate(16384)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                if (result.size() + n > MAX_EDIT_BYTES) throw InvalidDocument("文件超过 512 KB，只可预览。")
                result.write(buffer.array(), 0, n)
                buffer.clear()
            }
        }
        return result.toByteArray()
    }

    private fun setPermissionIfSupported(original: Path, staged: Path) {
        try {
            Files.setPosixFilePermissions(staged, Files.getPosixFilePermissions(original, NOFOLLOW_LINKS))
        } catch (_: UnsupportedOperationException) {
            // POSIX file modes are unavailable on some hosts (for example the JVM smoke on Windows).
        }
    }

    private fun fingerprint(content: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { byte ->
            (byte.toInt() and 255).toString(16).padStart(2, '0')
        }

    private fun changed(): String = "文件已被其他操作修改。未覆盖，请先查看当前版本，再合并草稿。"
}

package dev.agypocket.app.workspace

import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

enum class ProjectChangeKind { ADDED, MODIFIED, DELETED }
enum class DiffLineKind { CONTEXT, ADDED, REMOVED }

data class ProjectDiffLine(val kind: DiffLineKind, val text: String)
data class ProjectFileDiff(val lines: List<ProjectDiffLine>, val truncated: Boolean)

internal data class ProjectFileStamp(val digest: String, val textPreview: String?)

class ProjectSnapshot internal constructor(
    internal val root: String?,
    internal val files: Map<String, ProjectFileStamp>,
    internal val skipped: Set<String>,
    val incomplete: Boolean,
)

class ProjectFileChange internal constructor(
    val relativePath: String,
    val kind: ProjectChangeKind,
    private val before: ProjectFileStamp?,
    private val after: ProjectFileStamp?,
) {
    /** Null means this file is binary, too long for a text preview or potentially sensitive. */
    fun preview(): ProjectFileDiff? {
        if (before != null && before.textPreview == null || after != null && after.textPreview == null) return null
        return ProjectChanges.lineDiff(before?.textPreview.orEmpty(), after?.textPreview.orEmpty())
    }
}

data class ProjectChangeSet(val entries: List<ProjectFileChange>, val incomplete: Boolean)

/** Local, read-only snapshots. Call snapshot on a background I/O dispatcher. */
object ProjectChanges {
    private const val MAX_WALK = 1_200
    private const val MAX_DEPTH = 24
    private const val MAX_SCAN_BYTES = 12 * 1024 * 1024
    private const val MAX_FILE_BYTES = 256 * 1024
    private const val MAX_PREVIEW_BYTES = 12 * 1024
    private const val MAX_RETAINED_TEXT = 1024 * 1024
    private const val MAX_LINES_PER_SIDE = 160
    private const val MAX_DIFF_LINES = 240
    private val ignoredDirectories = setOf(
        ".git", ".gradle", ".idea", ".ssh", ".aws", ".gnupg", ".venv", ".cache",
        "node_modules", "__pycache__", "build", "dist", "target", "vendor",
    )
    private val textExtensions = setOf(
        "txt", "md", "rst", "py", "sh", "bash", "js", "mjs", "cjs", "ts", "tsx",
        "jsx", "kt", "kts", "java", "go", "rs", "c", "cpp", "h", "hpp", "sql", "html",
        "css", "scss", "json", "yaml", "yml", "xml", "toml", "gradle", "ini", "cfg",
    )
    private val textNames = setOf("makefile", "dockerfile", "readme", "license", "gradlew", ".gitignore")
    private val secretName = Regex(
        "(?i)(^|[._-])(credentials?|secrets?|tokens?|passwords?|api[-_]?keys?)([._-]|$)",
    )
    private val sensitiveText = Regex(
        """(?im)(-----BEGIN [A-Z ]*PRIVATE KEY-----|\bBearer\s+[A-Za-z0-9_.-]+|\b(?:password|passwd|client[_-]?secret|secret[_-]?key|access[_-]?token|refresh[_-]?token|api[_-]?key|token)\b\s*["']?\s*[:=]|\b(?:AIza|gh[pousr]_|github_pat_|sk-[A-Za-z0-9]|xox[baprs]-|AKIA)[A-Za-z0-9_=-]{12,})""",
    )

    fun snapshot(workspaceDir: File): ProjectSnapshot {
        val scanned = LinkedHashMap<String, ProjectFileStamp>()
        val skipped = HashSet<String>()
        var incomplete = false
        var walked = 0
        var scannedBytes = 0
        var retained = 0
        val root = try {
            val path = workspaceDir.toPath().toAbsolutePath().normalize()
            if (Files.isSymbolicLink(path) || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                return ProjectSnapshot(null, emptyMap(), emptySet(), true)
            }
            path.toRealPath()
        } catch (_: Exception) {
            return ProjectSnapshot(null, emptyMap(), emptySet(), true)
        }
        fun relative(path: Path): String = root.relativize(path).joinToString("/")
        fun consumeWalk(): Boolean {
            if (++walked <= MAX_WALK) return true
            incomplete = true
            return false
        }
        try {
            Files.walkFileTree(root, emptySet(), MAX_DEPTH, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (!consumeWalk()) return FileVisitResult.TERMINATE
                    if (dir != root) {
                        val name = dir.fileName.toString().lowercase()
                        if (name in ignoredDirectories || isSensitiveName(name)) return FileVisitResult.SKIP_SUBTREE
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (!consumeWalk()) return FileVisitResult.TERMINATE
                    if (attrs.isDirectory) { incomplete = true; return FileVisitResult.CONTINUE } // depth cap
                    if (attrs.isSymbolicLink || !attrs.isRegularFile) return FileVisitResult.CONTINUE
                    val name = file.fileName.toString().lowercase()
                    if (isSensitiveName(name)) return FileVisitResult.CONTINUE
                    val path = relative(file)
                    val cap = minOf(MAX_FILE_BYTES, MAX_SCAN_BYTES - scannedBytes)
                    if (cap <= 0) { incomplete = true; return FileVisitResult.TERMINATE }
                    if (attrs.size() > cap) {
                        incomplete = true
                        skipped.add(path)
                        return FileVisitResult.CONTINUE
                    }
                    try {
                        if (!file.parent.toRealPath().startsWith(root)) throw IllegalStateException()
                        val bytes = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS).use { it.boundedBytes(cap) }
                        if (bytes == null) {
                            incomplete = true
                            skipped.add(path)
                            scannedBytes += cap
                            return FileVisitResult.CONTINUE
                        }
                        scannedBytes += bytes.size
                        val preview = if (
                            bytes.size <= MAX_PREVIEW_BYTES && retained + bytes.size <= MAX_RETAINED_TEXT &&
                            (name.substringAfterLast('.', "") in textExtensions || name in textNames)
                        ) decodePreview(bytes) else null
                        if (preview != null) retained += bytes.size
                        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                        scanned[path] = ProjectFileStamp(digest, preview)
                    } catch (_: Exception) {
                        incomplete = true
                        skipped.add(path)
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: java.io.IOException): FileVisitResult {
                    incomplete = true
                    skipped.add(relative(file))
                    return if (consumeWalk()) FileVisitResult.CONTINUE else FileVisitResult.TERMINATE
                }
            })
        } catch (_: Exception) {
            incomplete = true
        }
        return ProjectSnapshot(root.toString(), scanned, skipped, incomplete)
    }

    fun compare(before: ProjectSnapshot, after: ProjectSnapshot): ProjectChangeSet {
        if (before.root == null || before.root != after.root) return ProjectChangeSet(emptyList(), true)
        val changes = (before.files.keys + after.files.keys).sorted().mapNotNull { path ->
            val previous = before.files[path]
            val current = after.files[path]
            val kind = when {
                previous != null && current != null && previous.digest != current.digest -> ProjectChangeKind.MODIFIED
                previous == null && !before.incomplete && path !in before.skipped -> ProjectChangeKind.ADDED
                current == null && !after.incomplete && path !in after.skipped -> ProjectChangeKind.DELETED
                else -> null
            }
            kind?.let { ProjectFileChange(path, it, previous, current) }
        }
        return ProjectChangeSet(changes, before.incomplete || after.incomplete)
    }

    private fun isSensitiveName(name: String): Boolean =
        name == ".env" || name.startsWith(".env.") || name.endsWith(".env") || name.endsWith(".local") ||
            name in setOf(".npmrc", ".netrc", ".pypirc", "local.properties", "gradle.properties", "settings.json", "mcp_config.json") ||
            name in setOf("id_rsa", "id_ed25519", "id_ecdsa", "id_dsa") ||
            name.substringAfterLast('.', "") in setOf("pem", "key", "p12", "pfx", "jks", "keystore", "kdbx") ||
            secretName.containsMatchIn(name)

    private fun decodePreview(bytes: ByteArray): String? {
        val text = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            return null
        }
        if (text.any { it.isISOControl() && it !in "\n\r\t" } || sensitiveText.containsMatchIn(text)) return null
        return text.replace("\r\n", "\n").replace('\r', '\n')
    }

    private fun InputStream.boundedBytes(cap: Int): ByteArray? {
        val output = java.io.ByteArrayOutputStream(minOf(cap, 8 * 1024))
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val n = read(buffer, 0, minOf(buffer.size, cap - output.size() + 1))
            if (n < 0) return output.toByteArray()
            if (output.size() + n > cap) return null
            output.write(buffer, 0, n)
        }
    }

    internal fun lineDiff(before: String, after: String): ProjectFileDiff {
        val beforeAll = if (before.isEmpty()) emptyList() else before.split('\n', limit = MAX_LINES_PER_SIDE + 1)
        val afterAll = if (after.isEmpty()) emptyList() else after.split('\n', limit = MAX_LINES_PER_SIDE + 1)
        val old = beforeAll.take(MAX_LINES_PER_SIDE)
        val new = afterAll.take(MAX_LINES_PER_SIDE)
        val lcs = Array(old.size + 1) { IntArray(new.size + 1) }
        for (i in old.indices.reversed()) for (j in new.indices.reversed()) {
            lcs[i][j] = if (old[i] == new[j]) 1 + lcs[i + 1][j + 1] else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        }
        val raw = ArrayList<ProjectDiffLine>()
        fun add(kind: DiffLineKind, line: String) {
            raw.add(ProjectDiffLine(kind, if (line.length > 400) line.take(400) + "…" else line))
        }
        var i = 0
        var j = 0
        while (i < old.size || j < new.size) {
            when {
                i < old.size && j < new.size && old[i] == new[j] -> add(DiffLineKind.CONTEXT, old[i++]).also { j++ }
                i < old.size && (j >= new.size || lcs[i + 1][j] >= lcs[i][j + 1]) -> add(DiffLineKind.REMOVED, old[i++])
                else -> add(DiffLineKind.ADDED, new[j++])
            }
        }
        val changedIndices = raw.indices.filter { raw[it].kind != DiffLineKind.CONTEXT }.toHashSet()
        val context = raw.filterIndexed { index, _ -> (-2..2).any { index + it in changedIndices } }
        return ProjectFileDiff(context.take(MAX_DIFF_LINES), beforeAll.size > old.size || afterAll.size > new.size ||
            context.size > MAX_DIFF_LINES || old.any { it.length > 400 } || new.any { it.length > 400 })
    }
}
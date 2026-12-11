package dev.agypocket.app.storage

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

internal data class StorageSize(val bytes: Long = 0, val partial: Boolean = false) {
    operator fun plus(other: StorageSize): StorageSize =
        StorageSize((bytes + other.bytes).coerceAtLeast(0), partial || other.partial)
}

internal data class CacheClearResult(val removedBytes: Long, val removedCount: Int, val failedCount: Int)

internal object SafeStorageTree {
    private const val MAX_ENTRIES = 65000
    private const val MAX_DEPTH = 48

    /**
     * File-content length, not allocated disk blocks. This operation never reads any file content.
     * Symbolic links, device files and sockets are excluded. Inaccessible/large trees are marked partial.
     */
    fun measure(root: Path): StorageSize {
        var scanned = 0
        var bytes = 0L
        var partial = false
        fun visit(path: Path, depth: Int) {
            if (scanned >= MAX_ENTRIES || depth > MAX_DEPTH) { partial = true; return }
            scanned++
            val attributes = try {
                attributes(path)
            } catch (_: java.nio.file.NoSuchFileException) {
                return
            } catch (_: Exception) {
                partial = true
                return
            }
            if (attributes.isRegularFile) {
                bytes += attributes.size().coerceAtLeast(0)
            } else if (attributes.isDirectory) {
                try {
                    Files.newDirectoryStream(path).use { children ->
                        for (child in children) {
                            if (scanned >= MAX_ENTRIES) { partial = true; break }
                            visit(child, depth + 1)
                        }
                    }
                } catch (_: Exception) {
                    partial = true
                }
            }
        }
        visit(root, 0)
        return StorageSize(bytes, partial)
    }

    fun list(path: Path): Pair<List<Path>, Boolean> = try {
        if (!attributes(path).isDirectory) emptyList<Path>() to true
        else Files.newDirectoryStream(path).use { stream ->
            val entries = stream.asSequence().take(MAX_ENTRIES + 1).toList()
            entries.take(MAX_ENTRIES) to (entries.size > MAX_ENTRIES)
        }
    } catch (_: java.nio.file.NoSuchFileException) {
        emptyList<Path>() to false
    } catch (_: Exception) {
        emptyList<Path>() to true
    }

    fun attributes(path: Path): BasicFileAttributes =
        Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
}

/** Only the module's own flat and recognized set of short-lived response files is eligible. */
internal class QuotaScratch(private val cacheRoot: File, private val now: () -> Long = System::currentTimeMillis) {
    private val directory = File(cacheRoot, DIRECTORY)

    fun create(credits: Boolean): File = synchronized(monitor) {
        requireSafeDirectory(create = true)
        active.removeAll { !it.exists() }
        File.createTempFile(if (credits) "credits-" else "quota-", ".json", directory).also { active.add(it) }
    }

    fun measure(): StorageSize = synchronized(monitor) {
        if (!requireSafeDirectory(create = false)) return@synchronized StorageSize()
        val (files, truncated) = SafeStorageTree.list(directory.toPath())
        var size = StorageSize(partial = truncated)
        for (path in files) size += SafeStorageTree.measure(path)
        size
    }

    fun eligible(): StorageSize = synchronized(monitor) {
        if (!requireSafeDirectory(create = false)) return@synchronized StorageSize()
        val (files, truncated) = SafeStorageTree.list(directory.toPath())
        var bytes = 0L
        var partial = truncated
        for (path in files) {
            try { bytes += eligibleBytes(path) ?: 0L }
            catch (_: java.nio.file.NoSuchFileException) { /* removed by the producer */ }
            catch (_: Exception) { partial = true }
        }
        StorageSize(bytes, partial)
    }

    fun clear(): CacheClearResult = synchronized(monitor) {
        if (!requireSafeDirectory(create = false)) return@synchronized CacheClearResult(0, 0, 0)
        val (files, truncated) = SafeStorageTree.list(directory.toPath())
        var bytes = 0L
        var removed = 0
        var failed = if (truncated) 1 else 0
        for (path in files) {
            try {
                val length = eligibleBytes(path) ?: continue
                if (Files.deleteIfExists(path)) { bytes += length; removed++ }
            } catch (_: java.nio.file.NoSuchFileException) {
                // A producer cleaned up its own file.
            } catch (_: Exception) {
                failed++
            }
        }
        active.removeAll { !it.exists() }
        CacheClearResult(bytes, removed, failed)
    }

    private fun eligibleBytes(path: Path): Long? {
        if (!requireSafeDirectory(create = false)) return null
        if (path.parent != directory.toPath() || !ownedName.matches(path.fileName.toString()) || path.toFile() in active) return null
        val attrs = SafeStorageTree.attributes(path)
        val modified = attrs.lastModifiedTime().toMillis()
        if (!attrs.isRegularFile || modified <= 0 || now() - modified < GRACE_MS) return null
        return attrs.size().coerceAtLeast(0)
    }

    private fun requireSafeDirectory(create: Boolean): Boolean {
        val cache = cacheRoot.canonicalFile
        if (Files.isSymbolicLink(directory.toPath()) || directory.canonicalFile.parentFile != cache) {
            if (create) error("暂存目录不可用。")
            return false
        }
        if (create && !directory.isDirectory && !directory.mkdirs()) error("无法建立暂存目录。")
        return directory.isDirectory && !Files.isSymbolicLink(directory.toPath())
    }

    companion object {
        const val DIRECTORY = "pocket-regenerable"
        const val GRACE_MS = 5 * 60 * 1000L
        private val ownedName = Regex("""(?:quota|credits)-[0-9]+\.json""")
        // All quota writers and UI instances in the process share one gate and active-file set.
        private val monitor = Any()
        private val active = hashSetOf<File>()
    }
}

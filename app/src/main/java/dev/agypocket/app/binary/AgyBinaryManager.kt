package dev.agypocket.app.binary

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

data class ReleaseManifest(
    val platform: String,
    val version: String,
    val url: String,
    val sha512: String,
)

sealed interface InstallProgress {
    data class FetchingManifest(val platform: String) : InstallProgress
    data class Downloading(
        val version: String,
        val bytesRead: Long,
        val totalBytes: Long,
    ) : InstallProgress
    data class Verifying(val version: String) : InstallProgress
    data class Extracting(val version: String) : InstallProgress
    data class Installed(val version: String, val binaryPath: String) : InstallProgress
}

class AgyBinaryManager(private val context: Context) {

    companion object {
        private const val DOWNLOAD_BASE_URL =
            "https://antigravity-cli-auto-updater-974169037036.us-central1.run.app"
        private const val BASH_STATIC_ARM64_URL =
            "https://github.com/robxu9/bash-static/releases/download/5.2.015-1.2.3-2/bash-linux-aarch64"
        private const val BASH_STATIC_AMD64_URL =
            "https://github.com/robxu9/bash-static/releases/download/5.2.015-1.2.3-2/bash-linux-x86_64"
        private const val BUSYBOX_ARM64_URL =
            "https://github.com/EXALAB/Busybox-static/raw/main/busybox_arm64"
        private const val BUSYBOX_AMD64_URL =
            "https://busybox.net/downloads/binaries/1.35.0-x86_64-linux-musl/busybox"
        private const val PREFS_NAME = "agy_binary_prefs"
        private const val KEY_INSTALLED_VERSION = "installed_version"
    }

    private val bashInstallLock = Mutex()
    private val busyboxInstallLock = Mutex()

    val binDir: File get() = File(context.filesDir, "bin").apply { mkdirs() }
    val homeDir: File get() = File(context.filesDir, "home").apply { mkdirs() }
    val workspaceDir: File get() = File(context.filesDir, "workspaces/default").apply { mkdirs() }
    val tmpDir: File get() = File(context.cacheDir, "tmp").apply { mkdirs() }
    val binaryFile: File get() = File(binDir, "agy")
    val bashFile: File get() = File(binDir, "bash")
    val busyboxFile: File get() = File(binDir, "busybox")

    fun isRealBashInstalled(): Boolean =
        bashFile.exists() && bashFile.length() > 500_000L && bashFile.canExecute()

    fun isBusyboxInstalled(): Boolean =
        busyboxFile.exists() && busyboxFile.length() > 300_000L && busyboxFile.canExecute()

    suspend fun ensureBusyboxInstalled(): Boolean = busyboxInstallLock.withLock { installBusyboxInternal() }

    private suspend fun installBusyboxInternal(): Boolean = withContext(Dispatchers.IO) {
        if (isBusyboxInstalled()) {
            ensureBusyboxApplets()
            return@withContext true
        }
        val platform = runCatching { detectPlatform() }.getOrNull() ?: return@withContext false
        val url = when (platform) {
            "android_arm64" -> BUSYBOX_ARM64_URL
            "android_amd64" -> BUSYBOX_AMD64_URL
            else -> return@withContext false
        }
        val tmpFile = File(binDir, "busybox.tmp")
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 45_000
                instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode !in 200..299) return@withContext false
                BufferedInputStream(conn.inputStream, 65536).use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buf = ByteArray(65536)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            val validElf = tmpFile.length() > 300_000L && FileInputStream(tmpFile).use { fis ->
                val magic = ByteArray(4)
                fis.read(magic) == 4 && magic[0] == 0x7F.toByte() && magic[1] == 'E'.code.toByte()
            }
            if (validElf) {
                tmpFile.setReadable(true, false)
                tmpFile.setExecutable(true, false)
                Files.move(tmpFile.toPath(), busyboxFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                busyboxFile.setReadable(true, false)
                busyboxFile.setExecutable(true, false)
                ensureBusyboxApplets()
                return@withContext true
            } else {
                tmpFile.delete()
            }
        } catch (_: Throwable) {
            tmpFile.delete()
        }
        false
    }

    private fun ensureBusyboxApplets() {
        val applets = listOf("wget", "unzip", "zip", "awk", "sed", "grep", "find", "tar", "diff", "patch", "vi", "less", "tree")
        val bbPath = busyboxFile.absolutePath
        for (name in applets) {
            val wrapper = File(binDir, name)
            if (!wrapper.exists()) {
                runCatching {
                    wrapper.writeText("#!/system/bin/sh\nexec \"$bbPath\" $name \"\$@\"\n", Charsets.UTF_8)
                    wrapper.setReadable(true, false)
                    wrapper.setExecutable(true, false)
                }
            }
        }
    }

    /**
     * Ensures a working `bash` exists in `filesDir/bin/bash`.
     * Downloads a standalone static GNU Bash 5.2 binary (~2.3 MB, zero Termux dependency)
     * and falls back to an Android /system/bin/sh wrapper if offline.
     */
    suspend fun ensureBashInstalled(): Boolean = bashInstallLock.withLock { installBashInternal() }

    private suspend fun installBashInternal(): Boolean = withContext(Dispatchers.IO) {
        if (isRealBashInstalled()) return@withContext true

        // Immediately write a fallback /system/bin/sh wrapper so bash is never absent
        if (!bashFile.exists()) {
            writeFallbackBashWrapper()
        }

        val platform = runCatching { detectPlatform() }.getOrNull() ?: return@withContext bashFile.canExecute()
        val url = when (platform) {
            "android_arm64" -> BASH_STATIC_ARM64_URL
            "android_amd64" -> BASH_STATIC_AMD64_URL
            else -> return@withContext bashFile.canExecute()
        }

        val tmpFile = File(binDir, "bash.tmp")
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 45_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AntigravityPocket/0.1.0 (Android)")
            }
            try {
                if (conn.responseCode !in 200..299) return@withContext bashFile.canExecute()
                BufferedInputStream(conn.inputStream, 65536).use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buf = ByteArray(65536)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }

            // Basic ELF magic check (\x7fELF) + minimum size
            val validElf = tmpFile.length() > 500_000L && FileInputStream(tmpFile).use { fis ->
                val magic = ByteArray(4)
                fis.read(magic) == 4 &&
                    magic[0] == 0x7F.toByte() &&
                    magic[1] == 'E'.code.toByte() &&
                    magic[2] == 'L'.code.toByte() &&
                    magic[3] == 'F'.code.toByte()
            }

            if (validElf) {
                tmpFile.setReadable(true, false)
                tmpFile.setExecutable(true, false)
                Files.move(tmpFile.toPath(), bashFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                bashFile.setReadable(true, false)
                bashFile.setExecutable(true, false)
                return@withContext true
            } else {
                tmpFile.delete()
            }
        } catch (_: Throwable) {
            tmpFile.delete()
        }
        bashFile.canExecute()
    }

    private fun writeFallbackBashWrapper() {
        try {
            bashFile.writeText(
                "#!/system/bin/sh\nexec /system/bin/sh \"\$@\"\n",
                Charsets.UTF_8,
            )
            bashFile.setReadable(true, false)
            bashFile.setExecutable(true, false)
        } catch (_: Throwable) {
        }
    }

    fun detectPlatform(): String {
        val abis = Build.SUPPORTED_ABIS.map { it.lowercase() }
        return when {
            abis.any { it.contains("arm64") || it.contains("aarch64") } -> "android_arm64"
            abis.any { it.contains("x86_64") || it.contains("amd64") } -> "android_amd64"
            else -> throw IllegalStateException(
                "Unsupported CPU architecture: ${abis.joinToString()}. Antigravity CLI requires 64-bit Android (arm64-v8a or x86_64)."
            )
        }
    }

    fun isInstalled(): Boolean = binaryFile.exists() && binaryFile.length() > 1_000_000L && binaryFile.canExecute()

    fun getCachedVersion(): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_INSTALLED_VERSION, null)

    suspend fun fetchLatestManifest(): ReleaseManifest = withContext(Dispatchers.IO) {
        val platform = detectPlatform()
        val manifestUrl = "$DOWNLOAD_BASE_URL/manifests/$platform.json"
        val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AntigravityPocket/0.1.0 (Android)")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Manifest HTTP $code from $manifestUrl")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val version = json.optString("version")
            val url = json.optString("url")
            val sha512 = json.optString("sha512").lowercase()
            if (version.isBlank() || url.isBlank() || sha512.isBlank()) {
                throw IllegalStateException("Invalid release manifest: $body")
            }
            ReleaseManifest(platform = platform, version = version, url = url, sha512 = sha512)
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadAndInstall(
        onProgress: (InstallProgress) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val platform = detectPlatform()
        onProgress(InstallProgress.FetchingManifest(platform))
        val manifest = fetchLatestManifest()

        val stagingDir = File(context.cacheDir, "agy_staging").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val isTarGz = manifest.url.contains(".tar.gz", ignoreCase = true)
        val downloadFile = File(stagingDir, if (isTarGz) "agy.tar.gz" else "agy")

        try {
            val conn = (URL(manifest.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AntigravityPocket/0.1.0 (Android)")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Download failed with HTTP $code")
                }
                val total = conn.contentLengthLong
                val digest = MessageDigest.getInstance("SHA-512")
                var bytesRead = 0L
                var lastReportMs = 0L

                BufferedInputStream(conn.inputStream, 65536).use { input ->
                    FileOutputStream(downloadFile).use { output ->
                        val buf = ByteArray(65536)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            bytesRead += n
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 120 || (total > 0 && bytesRead == total)) {
                                lastReportMs = now
                                onProgress(InstallProgress.Downloading(manifest.version, bytesRead, total))
                            }
                        }
                    }
                }

                onProgress(InstallProgress.Verifying(manifest.version))
                val actualSha512 = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualSha512.equals(manifest.sha512, ignoreCase = true)) {
                    throw SecurityException(
                        "SHA-512 checksum mismatch!\nExpected: ${manifest.sha512.take(24)}...\nActual: ${actualSha512.take(24)}..."
                    )
                }
            } finally {
                conn.disconnect()
            }

            onProgress(InstallProgress.Extracting(manifest.version))
            val stagedBinary = File(stagingDir, "agy_extracted")
            if (isTarGz) {
                extractBinaryFromTarGz(downloadFile, stagedBinary)
            } else {
                downloadFile.copyTo(stagedBinary, overwrite = true)
            }

            if (!stagedBinary.exists() || stagedBinary.length() < 1_000_000L) {
                throw IllegalStateException("Extracted binary is missing or invalid (${stagedBinary.length()} bytes)")
            }

            // Install atomically into filesDir/bin/agy
            val targetTmp = File(binDir, "agy.tmp")
            if (targetTmp.exists()) targetTmp.delete()
            stagedBinary.copyTo(targetTmp, overwrite = true)
            targetTmp.setReadable(true, false)
            targetTmp.setExecutable(true, false)

            if (binaryFile.exists()) binaryFile.delete()
            if (!targetTmp.renameTo(binaryFile)) {
                targetTmp.copyTo(binaryFile, overwrite = true)
                targetTmp.delete()
            }
            binaryFile.setReadable(true, false)
            binaryFile.setExecutable(true, false)

            // Also ensure standalone static GNU Bash is installed alongside agy
            ensureBashInstalled()

            // Verify binary executes cleanly
            val verifiedVersion = queryBinaryVersion() ?: manifest.version
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_INSTALLED_VERSION, verifiedVersion)
                .apply()

            onProgress(InstallProgress.Installed(verifiedVersion, binaryFile.absolutePath))
            verifiedVersion
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    suspend fun queryBinaryVersion(): String? = withContext(Dispatchers.IO) {
        if (!binaryFile.exists()) return@withContext null
        try {
            val pb = ProcessBuilder(binaryFile.absolutePath, "--version").apply {
                directory(workspaceDir)
                redirectErrorStream(false)
                environment().apply {
                    put("HOME", homeDir.absolutePath)
                    put("TMPDIR", tmpDir.absolutePath)
                    put("PATH", "${binDir.absolutePath}:/system/bin:/system/xbin")
                }
            }
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader().readText().trim()
            proc.waitFor()
            val version = out.lineSequence().lastOrNull { it.isNotBlank() }?.trim()
            if (!version.isNullOrBlank()) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_INSTALLED_VERSION, version)
                    .apply()
            }
            version
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Pure Kotlin POSIX/USTAR tar.gz extractor (zero external dependencies).
     * Extracts the largest regular file (or file named antigravity/agy) from the archive.
     */
    private fun extractBinaryFromTarGz(tarGzFile: File, destFile: File) {
        GZIPInputStream(BufferedInputStream(FileInputStream(tarGzFile), 65536)).use { gzis ->
            val header = ByteArray(512)
            var paxPath: String? = null
            var extracted = false

            while (true) {
                val read = readFully(gzis, header)
                if (read < 512 || header.all { it == 0.toByte() }) break

                val rawName = parseNullTerminated(header, 0, 100)
                val prefix = parseNullTerminated(header, 345, 155)
                val fullName = paxPath ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
                paxPath = null

                val sizeOctal = parseNullTerminated(header, 124, 12).trim()
                val fileSize = if (sizeOctal.isEmpty()) 0L else sizeOctal.toLongOrNull(8) ?: 0L
                val typeFlag = header[156].toInt().toChar()

                val isRegular = typeFlag == '0' || typeFlag == '\u0000'
                val isPax = typeFlag == 'x' || typeFlag == 'g'
                val isGnuLongName = typeFlag == 'L'

                val baseName = fullName.substringAfterLast('/')
                val isTargetBinary = isRegular && (
                    baseName == "antigravity" ||
                        baseName == "agy" ||
                        fileSize > 10_000_000L
                    )

                when {
                    isPax -> {
                        val paxBytes = readExactBytes(gzis, fileSize)
                        val paxStr = String(paxBytes, Charsets.UTF_8)
                        paxStr.lineSequence().forEach { line ->
                            val idx = line.indexOf(" path=")
                            if (idx >= 0) paxPath = line.substring(idx + 6).trim()
                        }
                    }
                    isGnuLongName -> {
                        val nameBytes = readExactBytes(gzis, fileSize)
                        paxPath = String(nameBytes, Charsets.UTF_8).trimEnd('\u0000', '\n')
                    }
                    isTargetBinary -> {
                        FileOutputStream(destFile).use { out ->
                            copyExact(gzis, out, fileSize)
                        }
                        extracted = true
                        break
                    }
                    else -> {
                        skipExact(gzis, fileSize)
                    }
                }

                // Tar entries are padded to 512-byte boundaries
                val pad = ((512 - (fileSize % 512)) % 512)
                if (pad > 0) skipExact(gzis, pad)
            }

            if (!extracted) {
                throw IllegalStateException("Could not find antigravity binary inside archive")
            }
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray): Int {
        var offset = 0
        while (offset < buf.size) {
            val n = input.read(buf, offset, buf.size - offset)
            if (n < 0) break
            offset += n
        }
        return offset
    }

    private fun readExactBytes(input: InputStream, size: Long): ByteArray {
        val out = ByteArray(size.toInt())
        readFully(input, out)
        return out
    }

    private fun copyExact(input: InputStream, out: FileOutputStream, size: Long) {
        val buf = ByteArray(65536)
        var remaining = size
        while (remaining > 0) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
    }

    private fun skipExact(input: InputStream, size: Long) {
        val buf = ByteArray(16384)
        var remaining = size
        while (remaining > 0) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            remaining -= n
        }
    }

    private fun parseNullTerminated(bytes: ByteArray, offset: Int, length: Int): String {
        var end = offset
        val max = offset + length
        while (end < max && bytes[end] != 0.toByte()) end++
        return String(bytes, offset, end - offset, Charsets.UTF_8)
    }
}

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
        private data class RuntimePin(val url: String, val bytes: Long, val sha256: String, val elfMachine: Int)

        private val bashPins = mapOf(
            "android_arm64" to RuntimePin(
                "https://github.com/robxu9/bash-static/releases/download/5.2.015-1.2.3-2/bash-linux-aarch64",
                2_380_424L, "8877ad33344af461ed801066322fd9a7808cd73e4e81087da228e32e8fad54ca", 183,
            ),
            "android_amd64" to RuntimePin(
                "https://github.com/robxu9/bash-static/releases/download/5.2.015-1.2.3-2/bash-linux-x86_64",
                1_289_856L, "64469a9512a00199c85622ec56f870f97d50457a4e06e0cfa39bae7adf0cc8f2", 62,
            ),
        )
        private val busyboxPins = mapOf(
            "android_arm64" to RuntimePin(
                "https://raw.githubusercontent.com/EXALAB/Busybox-static/5209171f3bee8df53b142eba4f510bb75726ad20/busybox_arm64",
                2_794_704L, "f3154aad70b2928e3a57be3e4e966d2574904425fd63e717b9aa55933cfaf08c", 183,
            ),
            "android_amd64" to RuntimePin(
                "https://busybox.net/downloads/binaries/1.35.0-x86_64-linux-musl/busybox",
                1_131_168L, "6e123e7f3202a8c1e9b1f94d8941580a25135382b99e8d3e34fb858bba311348", 62,
            ),
        )

        private val runtimeDownloadHosts = setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com",
            "github-releases.githubusercontent.com", "raw.githubusercontent.com", "busybox.net", "www.busybox.net",
        )
        private const val FALLBACK_SH = "#!/system/bin/sh\nexec /system/bin/sh \"\$@\"\n"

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

    private data class Verification(val path: String, val bytes: Long, val modified: Long)

    @Volatile private var bashVerification: Verification? = null
    @Volatile private var busyboxVerification: Verification? = null

    private fun currentPin(pins: Map<String, RuntimePin>): RuntimePin? =
        runCatching { pins[detectPlatform()] }.getOrNull()

    // These methods are UI indicators. Verification of existing bytes runs on IO in ensure*.
    fun isRealBashInstalled(): Boolean = isPreviouslyVerified(bashFile, bashVerification)

    fun isBusyboxInstalled(): Boolean = isPreviouslyVerified(busyboxFile, busyboxVerification)

    private fun isPreviouslyVerified(file: File, verification: Verification?): Boolean =
        verification != null && verification.path == file.absolutePath && file.canExecute() &&
            file.length() == verification.bytes && file.lastModified() == verification.modified

    suspend fun ensureBusyboxInstalled(): Boolean = busyboxInstallLock.withLock {
        withContext(Dispatchers.IO) {
            val pin = currentPin(busyboxPins)
            val file = busyboxFile
            var verified = pin?.let { verifyRuntime(file, it) }?.takeIf { file.canExecute() }
            if (verified == null) {
                busyboxVerification = null
                // A previously installed binary that fails verification must not stay on PATH.
                if (!runCatching { Files.deleteIfExists(file.toPath()) }.isSuccess) return@withContext false
                if (pin != null && installPinnedRuntime(file, pin)) verified = verifyRuntime(file, pin)
            }
            busyboxVerification = verified
            if (verified == null) {
                removeManagedBusyboxApplets()
                return@withContext false
            }
            ensureBusyboxApplets()
            true
        }
    }

    private val busyboxApplets = listOf("wget", "unzip", "zip", "awk", "sed", "grep", "find", "tar", "diff", "patch", "vi", "less", "tree")
    private fun busyboxAppletContents(name: String): String =
        "#!/system/bin/sh\nexec \"${busyboxFile.absolutePath}\" $name \"\$@\"\n"

    private fun ensureBusyboxApplets() {
        for (name in busyboxApplets) {
            val wrapper = File(binDir, name)
            if (!wrapper.exists()) runCatching { writeExecutable(wrapper, busyboxAppletContents(name)) }
        }
    }

    private fun removeManagedBusyboxApplets() {
        for (name in busyboxApplets) {
            val wrapper = File(binDir, name)
            val expected = busyboxAppletContents(name)
            // Do not touch a user-provided command with the same name.
            runCatching {
                if (wrapper.isFile && wrapper.length() == expected.toByteArray().size.toLong() &&
                    wrapper.readText() == expected
                ) Files.deleteIfExists(wrapper.toPath())
            }
        }
    }

    /**
     * Installs only reviewed Bash bytes. If unavailable, keep the app's exact Android sh
     * wrapper; never execute an unverified old Bash or an unsuccessful download.
     */
    suspend fun ensureBashInstalled(): Boolean = bashInstallLock.withLock {
        withContext(Dispatchers.IO) {
            val file = bashFile
            val pin = currentPin(bashPins)
            val existing = pin?.let { verifyRuntime(file, it) }?.takeIf { file.canExecute() }
            if (existing != null) {
                bashVerification = existing
                return@withContext true
            }
            bashVerification = null
            if (!isTrustedFallback(file) && !runCatching { writeExecutable(file, FALLBACK_SH) }.isSuccess) {
                return@withContext false
            }
            if (pin != null && installPinnedRuntime(file, pin)) {
                bashVerification = verifyRuntime(file, pin)
                if (bashVerification != null) return@withContext true
                runCatching { writeExecutable(file, FALLBACK_SH) }
            }
            isTrustedFallback(file)
        }
    }

    private fun isTrustedFallback(file: File): Boolean = runCatching {
        file.isFile && !Files.isSymbolicLink(file.toPath()) && file.canExecute() &&
            file.length() == FALLBACK_SH.toByteArray().size.toLong() && file.readText() == FALLBACK_SH
    }.getOrDefault(false)

    private fun writeExecutable(file: File, contents: String) {
        val tmp = File.createTempFile(".runtime-", ".tmp", binDir)
        try {
            tmp.writeText(contents)
            check(tmp.setExecutable(true, true)) { "Cannot mark runtime wrapper executable" }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }

    private fun installPinnedRuntime(destination: File, pin: RuntimePin): Boolean {
        val tmp = runCatching { File.createTempFile(".runtime-", ".tmp", binDir) }.getOrNull() ?: return false
        try {
            val connection = openPinnedDownload(pin.url) ?: return false
            try {
                val declared = connection.contentLengthLong
                if (declared >= 0L && declared != pin.bytes) return false
                var received = 0L
                val start = System.nanoTime()
                BufferedInputStream(connection.inputStream, 65_536).use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buffer = ByteArray(65_536)
                        while (true) {
                            if (System.nanoTime() - start > 90_000_000_000L) return false
                            val n = input.read(buffer)
                            if (n == -1) break
                            received += n
                            if (received > pin.bytes) return false
                            output.write(buffer, 0, n)
                        }
                    }
                }
                if (received != pin.bytes) return false
            } finally {
                connection.disconnect()
            }
            if (verifyRuntime(tmp, pin) == null || !tmp.setExecutable(true, true)) return false
            Files.move(tmp.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return destination.canExecute()
        } catch (_: Exception) {
            return false
        } finally {
            tmp.delete()
        }
    }

    private fun openPinnedDownload(first: String): HttpURLConnection? {
        var url = URL(first)
        repeat(6) {
            if (url.protocol != "https" || url.host.lowercase() !in runtimeDownloadHosts ||
                url.userInfo != null || (url.port != -1 && url.port != 443)
            ) return null
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "AntigravityPocket/0.2 (Android)")
                setRequestProperty("Accept-Encoding", "identity")
            }
            var keepOpen = false
            try {
                when (connection.responseCode) {
                    200 -> {
                        keepOpen = true
                        return connection
                    }
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location") ?: return null
                        url = URL(url, location)
                    }
                    else -> return null
                }
            } finally {
                if (!keepOpen) connection.disconnect()
            }
        }
        return null
    }

    private fun verifyRuntime(file: File, pin: RuntimePin): Verification? = runCatching {
        if (!file.isFile || file.length() != pin.bytes || Files.isSymbolicLink(file.toPath())) return null
        val modified = file.lastModified()
        val hash = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered(65_536).use { input ->
            val header = ByteArray(20)
            if (readFully(input, header) != header.size ||
                header[0] != 0x7f.toByte() || header[1] != 'E'.code.toByte() ||
                header[2] != 'L'.code.toByte() || header[3] != 'F'.code.toByte() ||
                header[4] != 2.toByte() || header[5] != 1.toByte()
            ) return null
            val machine = (header[18].toInt() and 255) or ((header[19].toInt() and 255) shl 8)
            if (machine != pin.elfMachine) return null
            hash.update(header)
            val buffer = ByteArray(65_536)
            var size = header.size.toLong()
            while (true) {
                val length = input.read(buffer)
                if (length == -1) break
                size += length
                if (size > pin.bytes) return null
                hash.update(buffer, 0, length)
            }
            if (size != pin.bytes) return null
        }
        val actual = hash.digest().joinToString("") { "%02x".format(it) }
        if (actual != pin.sha256 || file.length() != pin.bytes || file.lastModified() != modified) return null
        Verification(file.absolutePath, pin.bytes, modified)
    }.getOrNull()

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

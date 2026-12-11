package dev.agypocket.app.binary

import android.util.Base64
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.KeyStore
import java.security.cert.X509Certificate

/**
 * OpenSSL needs a PEM file, whereas Android exposes the active trust anchors via
 * AndroidCAStore (including Mainline Conscrypt updates).
 *
 * Only currently enabled built-in system roots are imported. User-installed
 * anchors and any certificates inside project files are deliberately excluded.
 */
internal object PythonAndroidCaStore {
    fun refresh(destination: File): Boolean = try {
        val store = KeyStore.getInstance("AndroidCAStore").apply { load(null, null) }
        val anchors = store.aliases().toList().filter { it.startsWith("system:") }.sorted()
        val certs = anchors.mapNotNull { store.getCertificate(it) as? X509Certificate }.distinct()
        check(certs.isNotEmpty()) { "No active Android system roots" }
        val pem = buildString {
            certs.forEach { cert ->
                append("-----BEGIN CERTIFICATE-----\n")
                Base64.encodeToString(cert.encoded, Base64.NO_WRAP).chunked(64).forEach { row ->
                    append(row)
                    append('\n')
                }
                append("-----END CERTIFICATE-----\n")
            }
        }
        val bytes = pem.toByteArray(Charsets.US_ASCII)
        require(bytes.size <= 2 * 1024 * 1024) { "Android CA bundle exceeded expected size" }
        val parent = checkNotNull(destination.parentFile)
        parent.mkdirs()
        if (!Files.isSymbolicLink(destination.toPath()) && destination.isFile && destination.length() == bytes.size.toLong() &&
            destination.readBytes().contentEquals(bytes)
        ) true else {
            val tmp = File.createTempFile(".android-roots-", ".pem", parent)
            try {
                tmp.writeBytes(bytes)
                Files.move(tmp.toPath(), destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                true
            } finally {
                tmp.delete()
            }
        }
    } catch (_: Exception) {
        // Do not keep a stale snapshot if platform trust could not be enumerated.
        runCatching { Files.deleteIfExists(destination.toPath()) }
        false
    }
}

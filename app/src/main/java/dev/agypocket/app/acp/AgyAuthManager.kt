package dev.agypocket.app.acp

import android.content.Context
import dev.agypocket.app.binary.AgyBinaryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter

class AgyAuthManager(
    private val context: Context,
    private val binaryManager: AgyBinaryManager,
) {
    companion object {
        private const val PREFS_NAME = "agy_auth_prefs"
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_AUTH_MODE = "auth_mode" // "oauth" or "api_key"
        private val URL_REGEX = Regex("""https://accounts\.google\.com/\S+""")
    }

    private val prefs get() = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _oauthState = MutableStateFlow<OAuthLoginState>(OAuthLoginState.Idle)
    val oauthState: StateFlow<OAuthLoginState> = _oauthState.asStateFlow()

    @Volatile
    private var loginProcess: Process? = null
    @Volatile
    private var loginWriter: BufferedWriter? = null
    private var loginJob: Job? = null

    fun getSavedApiKey(): String? = prefs.getString(KEY_API_KEY, null)?.takeIf { it.isNotBlank() }

    fun getSavedAuthMode(): String? = prefs.getString(KEY_AUTH_MODE, null)

    fun saveApiKey(apiKey: String) {
        prefs.edit()
            .putString(KEY_API_KEY, apiKey.trim())
            .putString(KEY_AUTH_MODE, "api_key")
            .apply()
    }

    fun markOAuthConfigured() {
        prefs.edit()
            .remove(KEY_API_KEY)
            .putString(KEY_AUTH_MODE, "oauth")
            .apply()
    }

    fun clearAuthPreferences() {
        prefs.edit().clear().apply()
    }

    fun startOAuthLogin(scope: CoroutineScope) {
        cancelOAuthLogin()
        _oauthState.value = OAuthLoginState.Starting

        loginJob = scope.launch(Dispatchers.IO) {
            try {
                val pb = ProcessBuilder(binaryManager.binaryFile.absolutePath, "acp", "--login").apply {
                    directory(binaryManager.workspaceDir)
                    redirectErrorStream(true)
                    environment().apply {
                        put("HOME", binaryManager.homeDir.absolutePath)
                        put("TMPDIR", binaryManager.tmpDir.absolutePath)
                        put("PATH", "${binaryManager.binDir.absolutePath}:/system/bin:/system/xbin")
                    }
                }
                val proc = pb.start()
                loginProcess = proc
                loginWriter = BufferedWriter(OutputStreamWriter(proc.outputStream, Charsets.UTF_8))

                val outputBuffer = StringBuilder()
                val reader = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8))
                var urlEmitted = false

                while (true) {
                    val line = reader.readLine() ?: break
                    outputBuffer.appendLine(line)
                    if (!urlEmitted) {
                        val match = URL_REGEX.find(line)
                        if (match != null) {
                            urlEmitted = true
                            _oauthState.value = OAuthLoginState.WaitingForCode(match.value.trim())
                        }
                    }
                }

                val exitCode = proc.waitFor()
                if (exitCode == 0) {
                    markOAuthConfigured()
                    _oauthState.value = OAuthLoginState.Success
                } else {
                    val errText = outputBuffer.toString().lines()
                        .filter { !it.contains("Initialized Android local timezone") && it.isNotBlank() }
                        .takeLast(4)
                        .joinToString("\n")
                    _oauthState.value = OAuthLoginState.Failed(
                        errText.ifBlank { "Login exited with code $exitCode" }
                    )
                }
            } catch (t: Throwable) {
                if (_oauthState.value !is OAuthLoginState.Idle) {
                    _oauthState.value = OAuthLoginState.Failed(t.message ?: "OAuth login failed")
                }
            } finally {
                loginWriter = null
                loginProcess = null
            }
        }
    }

    suspend fun submitOAuthCode(codeOrUrl: String) = withContext(Dispatchers.IO) {
        val writer = loginWriter
        if (writer == null) {
            _oauthState.value = OAuthLoginState.Failed("Login session expired. Please start again.")
            return@withContext
        }
        try {
            _oauthState.value = OAuthLoginState.Submitting
            writer.write(codeOrUrl.trim())
            writer.newLine()
            writer.flush()
        } catch (t: Throwable) {
            _oauthState.value = OAuthLoginState.Failed(t.message ?: "Failed to submit code")
        }
    }

    fun cancelOAuthLogin() {
        loginJob?.cancel()
        loginJob = null
        try {
            loginWriter?.close()
        } catch (_: Throwable) {
        }
        try {
            loginProcess?.destroyForcibly()
        } catch (_: Throwable) {
        }
        loginWriter = null
        loginProcess = null
        _oauthState.value = OAuthLoginState.Idle
    }
}

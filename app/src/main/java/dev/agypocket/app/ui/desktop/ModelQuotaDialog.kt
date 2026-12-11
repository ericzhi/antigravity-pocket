package dev.agypocket.app.ui.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.agypocket.app.acp.AgyAuthManager
import dev.agypocket.app.binary.AgyBinaryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

private data class QuotaGroup(val name: String, val limits: List<String>, val fiveHour: Double?)
private sealed interface QuotaResult {
    data object Loading : QuotaResult
    data class Unavailable(val reason: String) : QuotaResult
    data class Available(val groups: List<QuotaGroup>) : QuotaResult
}

@Composable
internal fun ModelQuotaBadge(modelName: String?) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var retry by remember { mutableStateOf(0) }
    var open by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<QuotaResult>(QuotaResult.Loading) }
    var credits by remember { mutableStateOf<Long?>(null) }
    var loadingCredits by remember { mutableStateOf(false) }
    LaunchedEffect(context, lifecycle, retry) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                refreshing = true
                try { result = requestQuota(context) } finally { refreshing = false }
                delay(180_000)
            }
        }
    }
    LaunchedEffect(open, retry, context, lifecycle) {
        if (!open) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            credits = null
            loadingCredits = true
            try { credits = requestCredits(context) } finally { loadingCredits = false }
        }
    }
    val selected = modelName.orEmpty().lowercase()
    val groupName = when {
        selected.startsWith("gemini") || selected.startsWith("orchestrator") -> "Gemini 模型"
        selected.startsWith("claude") || selected.startsWith("gpt") -> "Claude / GPT 模型"
        else -> null
    }
    val fraction = (result as? QuotaResult.Available)?.groups?.firstOrNull { it.name == groupName }?.fiveHour
    val pct = fraction?.let { (it * 100.0).roundToInt() }
    val percentage = when {
        fraction != null && fraction > 0.0 && pct == 0 -> "<1%"
        pct != null -> "$pct%"
        else -> "额度"
    }
    TextButton(
        onClick = { open = true; if (!refreshing) retry++ },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
        modifier = Modifier.semantics { contentDescription =
            if (pct == null) "模型额度" else "模型额度，当前模型组五小时剩余 $percentage"
        },
    ) {
        Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { fraction?.toFloat() ?: 0f },
                modifier = Modifier.size(38.dp),
                strokeWidth = 2.dp,
                trackColor = MaterialTheme.colorScheme.outlineVariant,
            )
            Text(percentage, style = MaterialTheme.typography.labelSmall)
        }
    }
    if (open) ModelQuotaDetails(result, refreshing || loadingCredits, credits, loadingCredits, { retry++ }, { open = false })
}

private suspend fun requestQuota(context: android.content.Context): QuotaResult =
    withContext(Dispatchers.IO) {
            val binary = AgyBinaryManager(context)
            val auth = AgyAuthManager(context, binary)
            if (auth.getSavedAuthMode() == "api_key") {
                QuotaResult.Unavailable("当前使用 Gemini API 密钥。请到 Google AI Studio 查看密钥用量。")
            } else if (!binary.binaryFile.canExecute() || auth.getSavedAuthMode() == null) {
                QuotaResult.Unavailable("先登录 Antigravity，再查看账号额度。")
            } else {
                val output = dev.agypocket.app.storage.RegenerableCache.newQuotaFile(context, credits = false)
                var process: Process? = null
                try {
                    val running = ProcessBuilder(binary.binaryFile.absolutePath, "usage", "--json")
                        .directory(binary.workspaceDir)
                        .redirectOutput(output)
                        .redirectError(java.io.File("/dev/null"))
                        .apply {
                            environment()["HOME"] = binary.homeDir.absolutePath
                            environment()["TMPDIR"] = binary.tmpDir.absolutePath
                            environment()["PATH"] = "${binary.binDir.absolutePath}:/system/bin:/system/xbin"
                            environment()["SHELL"] = binary.bashFile.absolutePath
                            environment()["TERM"] = "xterm-256color"
                        }.start()
                    process = running
                    if (!running.waitFor(15, TimeUnit.SECONDS)) {
                        QuotaResult.Unavailable("查询超时。检查网络后重试。")
                    } else if (running.exitValue() != 0 || output.length() !in 1L..131072L) {
                        QuotaResult.Unavailable("暂时读不到账号额度。请检查网络和登录状态。")
                    } else {
                        val groups = parseQuota(output.readText(Charsets.UTF_8))
                        if (groups.isEmpty()) QuotaResult.Unavailable("服务没有返回可显示的账号额度。")
                        else QuotaResult.Available(groups)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    QuotaResult.Unavailable("暂时读不到账号额度。请稍后重试。")
                } finally {
                    process?.destroyForcibly()
                    output.delete()
                }
            }
        }

private suspend fun requestCredits(context: android.content.Context): Long? =
    withContext(Dispatchers.IO) {
        val binary = AgyBinaryManager(context)
        val auth = AgyAuthManager(context, binary)
        if (!binary.binaryFile.canExecute() || auth.getSavedAuthMode() != "oauth") return@withContext null
        val output = dev.agypocket.app.storage.RegenerableCache.newQuotaFile(context, credits = true)
        var proc: Process? = null
        try {
            val running = ProcessBuilder(binary.binaryFile.absolutePath, "--output-format", "json", "-p", "/credits")
                .directory(binary.workspaceDir)
                .redirectOutput(output)
                .redirectError(java.io.File("/dev/null"))
                .apply {
                    environment()["HOME"] = binary.homeDir.absolutePath
                    environment()["TMPDIR"] = binary.tmpDir.absolutePath
                    environment()["PATH"] = "${binary.binDir.absolutePath}:/system/bin:/system/xbin"
                    environment()["SHELL"] = binary.bashFile.absolutePath
                    environment()["TERM"] = "xterm-256color"
                }.start()
            proc = running
            if (!running.waitFor(12, TimeUnit.SECONDS) || running.exitValue() != 0 || output.length() !in 1L..65536L) {
                return@withContext null
            }
            val payload = JSONObject(output.readText(Charsets.UTF_8))
            if (payload.optString("status") != "SUCCESS") return@withContext null
            val command = payload.optJSONObject("command") ?: return@withContext null
            if (command.optString("name") != "credits") return@withContext null
            command.optJSONObject("data")?.optLong("remaining_credits", -1L)?.takeIf { it >= 0L }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            proc?.destroyForcibly()
            output.delete()
        }
    }

@Composable
private fun ModelQuotaDetails(result: QuotaResult, refreshing: Boolean, credits: Long?, loadingCredits: Boolean, onRefresh: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("模型额度") },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (val current = result) {
                    QuotaResult.Loading -> Text("正在查询账号额度…")
                    is QuotaResult.Unavailable -> Text(current.reason)
                    is QuotaResult.Available -> {
                        Text("同一组模型共用额度。刷新时间按平板当地时间显示。",
                            style = MaterialTheme.typography.bodySmall)
                        Text(
                            when {
                                loadingCredits -> "AI Credits：正在查询…"
                                credits != null -> "AI Credits：剩余 $credits"
                                else -> "AI Credits：暂时读不到"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        current.groups.forEach { group ->
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(group.name, style = MaterialTheme.typography.titleSmall)
                                group.limits.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = { TextButton(onClick = onRefresh, enabled = !refreshing) { Text("刷新") } },
    )
}

private fun parseQuota(output: String): List<QuotaGroup> {
    val root = JSONObject(output)
    if (!root.optString("status").equals("success", ignoreCase = true)) return emptyList()
    val command = root.optJSONObject("command") ?: return emptyList()
    if (command.optString("name") != "usage") return emptyList()
    val groups = command.optJSONObject("data")?.optJSONArray("groups") ?: return emptyList()
    return (0 until groups.length()).mapNotNull { groupIndex ->
        val group = groups.optJSONObject(groupIndex) ?: return@mapNotNull null
        val raw = group.optString("name")
        val name = when (raw.lowercase()) {
            "gemini models" -> "Gemini 模型"
            "claude and gpt models" -> "Claude / GPT 模型"
            else -> raw.ifBlank { "其他模型" }.take(96)
        }
        val buckets = group.optJSONArray("buckets") ?: return@mapNotNull null
        var fiveHour: Double? = null
        val limits = (0 until buckets.length()).mapNotNull bucket@{ bucketIndex ->
            val item = buckets.optJSONObject(bucketIndex) ?: return@bucket null
            val label = when (item.optString("window")) {
                "weekly" -> "每周"
                "5h" -> "5 小时"
                else -> item.optString("name").ifBlank { "额度" }.take(64)
            }
            val fraction = item.optDouble("remaining_fraction")
            if (item.optString("window") == "5h" && fraction in 0.0..1.0) fiveHour = fraction
            val count = item.optLong("remaining_count", -1L)
            val left = when {
                fraction in 0.0..1.0 -> if (fraction > 0 && fraction < 0.005) "小于 1%" else "${(fraction * 100).roundToInt()}%"
                count >= 0L -> count.toString()
                else -> return@bucket null
            }
            val reset = runCatching {
                DateTimeFormatter.ofPattern("M 月 d 日 HH:mm")
                    .withZone(ZoneId.systemDefault()).format(Instant.parse(item.optString("reset_time")))
            }.getOrNull()
            "$label：剩余 $left" + if (reset == null) "" else " · $reset 刷新"
        }
        if (limits.isEmpty()) null else QuotaGroup(name, limits, fiveHour)
    }
}

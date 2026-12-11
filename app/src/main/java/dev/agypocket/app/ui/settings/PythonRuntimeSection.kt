package dev.agypocket.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.agypocket.app.binary.DeveloperToolsStatus
import dev.agypocket.app.binary.LocalPythonRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun PythonRuntimeSection() {
    val context = LocalContext.current.applicationContext
    val runtime = remember(context) { LocalPythonRuntime(context) }
    val available = remember(runtime) { runtime.available }
    var installed by remember(runtime) { mutableStateOf(runtime.installed) }
    var pythonBusy by remember { mutableStateOf(false) }
    var pipBusy by remember { mutableStateOf(false) }
    var pipStatus by remember(runtime) { mutableStateOf<LocalPythonRuntime.PipStatus?>(null) }
    var discovered by remember(context) { mutableStateOf<Set<String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(runtime, installed) {
        pipStatus = if (installed) runtime.readPipStatus() else null
    }
    LaunchedEffect(context) {
        discovered = DeveloperToolsStatus.scan(context)
    }

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("本机开发工具", style = MaterialTheme.typography.titleSmall)
            Text(
                when {
                    pythonBusy -> "正在准备并检查 Python…"
                    installed -> "Python " + LocalPythonRuntime.VERSION + " 已启用，可在平板上运行脚本。"
                    available -> "尚未启用 Python。启用不需要下载，也不用安装 Linux。"
                    else -> "当前安装包未包含适用于这台设备的 Python 运行环境。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (available && !installed) {
                OutlinedButton(
                    enabled = !pythonBusy,
                    onClick = {
                        pythonBusy = true
                        error = null
                        scope.launch {
                            try {
                                runtime.install()
                                installed = runtime.installed
                                if (!installed) error = "未能启用 Python，请重试。"
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                error = publicError(failure, "未能启用 Python，请重试。")
                            } finally {
                                pythonBusy = false
                            }
                        }
                    }
                ) { Text("启用 Python") }
            }
            if (installed) {
                val pip = pipStatus
                Text(
                    when {
                        pipBusy -> "正在使用内置安装包离线启用 pip…"
                        pip?.version != null -> "pip " + pip.version + " 已验证可运行。在终端输入 python3 -m pip。"
                        pip == null -> "正在检查 pip…"
                        pip.bundledWheelPresent -> "pip 尚未就绪，可以离线启用。"
                        else -> "未验证到可用的 pip，此运行包也没有内置安装包。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (pip?.bundledWheelPresent == true && pip.version == null) {
                    OutlinedButton(
                        enabled = !pipBusy,
                        onClick = {
                            pipBusy = true
                            error = null
                            scope.launch {
                                try {
                                    pipStatus = runtime.enableBundledPip()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    error = publicError(failure, "未能离线启用 pip，请重试。")
                                } finally {
                                    pipBusy = false
                                }
                            }
                        }
                    ) { Text("离线启用 pip") }
                }
            }

            val present = discovered
            val absent = present?.let { found -> DeveloperToolsStatus.names.filterNot { it in found } }
            if (present == null) {
                Text("正在检查 Git、Node.js、npx 和 uvx…", style = MaterialTheme.typography.bodySmall)
            } else {
                if (present.isNotEmpty()) {
                    Text("找到但未验证可运行：" + present.joinToString("、"), style = MaterialTheme.typography.bodySmall)
                }
                if (!absent.isNullOrEmpty()) {
                    Text("当前工具路径未发现：" + absent.joinToString("、") + "。", style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(
                "pip 可运行不代表所有 Python 包都兼容 Android，也不代表 MCP 服务已通过验证。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                enabled = !pythonBusy && !pipBusy,
                onClick = {
                    scope.launch {
                        installed = runtime.installed
                        discovered = DeveloperToolsStatus.scan(context)
                        if (installed) pipStatus = runtime.readPipStatus()
                    }
                }
            ) { Text("重新检查工具") }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
    }
}

private fun publicError(failure: Exception, fallback: String): String =
    failure.message?.takeIf { it.any { c -> c in '一'..'龥' } } ?: fallback

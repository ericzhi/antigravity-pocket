package dev.agypocket.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.agypocket.app.binary.LocalPythonRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun PythonRuntimeSection() {
    val context = LocalContext.current.applicationContext
    val runtime = remember(context) { LocalPythonRuntime(context) }
    val available = remember(runtime) { runtime.available }
    var installed by remember(runtime) { mutableStateOf(runtime.installed) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("本机 Python", style = MaterialTheme.typography.titleSmall)
            Text(
                when {
                    installed -> "已启用 " + LocalPythonRuntime.VERSION + "。可以在终端或对话里运行 Python 脚本。"
                    busy -> "正在准备并检查 Python 运行环境…"
                    available -> "启用后可直接在平板上运行 Python 脚本，无需再下载或安装 Linux。"
                    else -> "当前安装包未包含适用于这台设备的 Python 运行环境。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (available && !installed) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                runtime.install()
                                installed = runtime.installed
                                if (!installed) error = "未能启用 Python，请重试。"
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                error = failure.message?.takeIf { it.any { c -> c in '一'..'龥' } }
                                    ?: "未能启用 Python，请重试。"
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("启用 Python") }
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
    }
}

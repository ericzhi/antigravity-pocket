package dev.agypocket.app.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import dev.agypocket.app.storage.PocketStorage
import dev.agypocket.app.storage.StorageSize
import dev.agypocket.app.storage.StorageSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun StorageSection() {
    val context = LocalContext.current
    val storage = remember(context.applicationContext) { PocketStorage(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<StorageSnapshot?>(null) }
    var operation by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    suspend fun refresh() {
        operation = true
        try { snapshot = storage.readStorage() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { note = "暂时无法统计，请重试。" }
        finally { operation = false }
    }

    LaunchedEffect(storage) { refresh() }

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text("本机存储", style = MaterialTheme.typography.titleMedium)
            Text("仅统计 App 内文件和缓存的大小。不含安装包、系统存储用量，也不扫描已导出的外部目录。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            val shown = snapshot
            if (shown == null && operation) Text("正在统计…", style = MaterialTheme.typography.bodyMedium)
            if (shown != null) {
                StorageLine("合计（不含外部成果）", shown.conversations + shown.workspacesAndImports +
                    shown.tools + shown.otherPrivateFiles + shown.quotaScratch + shown.otherCache)
                StorageLine("聊天记录", shown.conversations)
                StorageLine("项目、附件与保存副本", shown.workspacesAndImports)
                StorageLine("本机工具与运行环境", shown.tools)
                StorageLine("其他 App 数据", shown.otherPrivateFiles)
                StorageLine("额度查询暂存", shown.quotaScratch)
                StorageLine("其他缓存（保留）", shown.otherCache)
                StorageLine("当前可清理", shown.reclaimable)
            }
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !operation, onClick = { scope.launch { note = null; refresh() } }) {
                    Text("重新统计")
                }
                TextButton(
                    enabled = !operation && (shown?.reclaimable?.bytes ?: 0L) > 0L,
                    onClick = { confirm = true },
                ) { Text("清理可再生成缓存") }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("清理可再生成缓存？") },
            text = {
                Text("只清理上次额度查询遗留的暂存文件。聊天、附件、项目、导出成果和本机运行环境不会被删除；正在使用的暂存文件也会保留。")
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    scope.launch {
                        operation = true
                        try {
                            val result = storage.clearRegenerableCache()
                            val size = Formatter.formatShortFileSize(context, result.removedBytes)
                            note = if (result.removedCount == 0 && result.failedCount == 0) {
                                "没有可清理的暂存文件。"
                            } else {
                                "已清理 ${result.removedCount} 个暂存文件（$size）。" +
                                    if (result.failedCount > 0) "有文件未能清理。" else ""
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { note = "未能完成清理，聊天和项目文件未被修改。" }
                        finally { operation = false }
                        refresh()
                    }
                }) { Text("确认清理") }
            },
        )
    }
}

@Composable
private fun StorageLine(label: String, size: StorageSize) {
    val context = LocalContext.current
    val measured = Formatter.formatShortFileSize(context, size.bytes)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(if (size.partial) "至少 $measured" else measured,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

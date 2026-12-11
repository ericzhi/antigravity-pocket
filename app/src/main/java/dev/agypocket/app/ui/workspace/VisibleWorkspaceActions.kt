package dev.agypocket.app.ui.workspace

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import dev.agypocket.app.workspace.SaveVisibleResult
import dev.agypocket.app.workspace.VisibleFolder
import dev.agypocket.app.workspace.VisibleWorkspaceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val documentsStart = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")

@Composable
internal fun VisibleWorkspaceActions(
    workspacePath: String?,
    sharedUris: List<Uri> = emptyList(),
    onImported: (String) -> Unit,
    onSharedHandled: () -> Unit = {},
    busy: Boolean = false,
    modifier: Modifier = Modifier,
    trigger: @Composable (() -> Unit) -> Unit = { open -> TextButton(onClick = open, modifier = modifier) { Text("项目与成果") } },
) {
    val context = LocalContext.current
    val manager = remember(context.applicationContext) { VisibleWorkspaceManager(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var opened by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var location by remember(workspacePath) { mutableStateOf<VisibleFolder?>(null) }
    var note by remember(workspacePath) { mutableStateOf<String?>(null) }
    var report by remember(workspacePath) { mutableStateOf<SaveVisibleResult?>(null) }

    suspend fun <T> runVisible(operation: suspend () -> T): T? {
        if (running || busy) return null
        running = true
        note = "正在处理…"
        try { return operation() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            note = e.message?.takeIf { message -> message.any { it in '一'..'龥' } }
                ?: "操作没有完成。请检查文件夹授权和可用空间。"
            return null
        } finally { running = false }
    }

    LaunchedEffect(workspacePath, opened) {
        if (opened) location = manager.current(workspacePath)
    }
    LaunchedEffect(sharedUris) {
        if (sharedUris.isNotEmpty()) opened = true
    }
    val openFolderViewer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    val pickExisting = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val path = runVisible { manager.importProject(uri) }
            if (path != null) {
                location = manager.current(path)
                note = "已打开项目。任务结束后点「保存回文件夹」。"
                onImported(path)
            }
        }
    }
    // Capture the workspace at button press, not whichever workspace happens to be active after the picker.
    var pendingLink by remember { mutableStateOf<String?>(null) }
    val linkOutput = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val project = pendingLink
        pendingLink = null
        if (uri == null || project == null) return@rememberLauncherForActivityResult
        scope.launch {
            val folder = runVisible { manager.linkToDocuments(project, uri) }
            if (folder != null) {
                location = folder
                note = "已建立可见目录。现在可以点「保存回文件夹」。"
            }
        }
    }

    trigger { opened = true }
    if (!opened) return

    AlertDialog(
        onDismissRequest = { if (!running) opened = false },
        title = { Text("项目与成果") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    location?.let { "文件管理器中的位置：${it.label}" }
                        ?: "当前项目仍在 App 内。选择「文档」后，会建立 Antigravity Pocket / 项目名 文件夹。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("App 在本机工作副本里运行。只有保存成功后，外部文件夹才会出现新文件或更新。外部改过的原件不会被覆盖。",
                    style = MaterialTheme.typography.bodySmall)
                if (busy) Text("请等当前任务结束，再切换项目或保存。", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { pickExisting.launch(documentsStart) }, enabled = !running && !busy) { Text("选择已有项目文件夹") }
                val path = workspacePath
                val folder = location
                if (path != null && folder == null) {
                    OutlinedButton(onClick = { pendingLink = path; linkOutput.launch(documentsStart) }, enabled = !running && !busy) {
                        Text("在文档里建立可见文件夹")
                    }
                }
                if (path != null && folder != null) {
                    OutlinedButton(enabled = !running && !busy, onClick = {
                        scope.launch {
                            report = null
                            val result = runVisible { manager.publish(path) }
                            if (result != null) {
                                report = result
                                note = "已保存 ${result.written} 个文件；${result.unchanged} 个不必更新。" +
                                    (if (result.conflicts.isNotEmpty() || result.failures.isNotEmpty()) " 仍有文件未保存，见下方。" else "")
                            }
                        }
                    }) { Text("保存回文件夹") }
                    TextButton(enabled = !running, onClick = {
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(folder.document, DocumentsContract.Document.MIME_TYPE_DIR)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(intent)
                        }.onFailure {
                            // The system document viewer can always present authorized files if there is no folder viewer.
                            runCatching {
                                val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = "*/*"
                                    putExtra(DocumentsContract.EXTRA_INITIAL_URI, folder.document)
                                }
                                openFolderViewer.launch(picker)
                            }.onFailure { note = "请在系统文件管理器打开：${folder.label}" }
                        }
                    }) { Text("打开可见文件夹") }
                }
                if (sharedUris.isNotEmpty() && path != null) {
                    Text("收到 ${sharedUris.size} 个分享文件。只会复制到当前项目的「导入」文件夹，不会自动交给模型。",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(enabled = !running && !busy, onClick = {
                        scope.launch {
                            val count = runVisible { manager.importShares(path, sharedUris) }
                            if (count != null) {
                                note = "已导入 $count 个附件。"
                                onSharedHandled()
                            }
                        }
                    }) { Text("导入到当前项目") }
                    TextButton(enabled = !running, onClick = onSharedHandled) { Text("不导入") }
                }
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                report?.let { result ->
                    result.conflicts.take(12).forEach { file ->
                        Text("原文件有冲突：$file", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        if (path != null) TextButton(enabled = !running && !busy, onClick = {
                            scope.launch {
                                val saved = runVisible { manager.exportConflictCopy(path, file) }
                                if (saved != null) note = "新副本路径：$saved"
                            }
                        }) { Text("把新版另存到成果") }
                    }
                    if (result.conflicts.size > 12) Text("另有 ${result.conflicts.size - 12} 个冲突未显示。", style = MaterialTheme.typography.bodySmall)
                    result.failures.take(12).forEach { file ->
                        Text("未保存：$file", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (result.failures.size > 12) Text("另有 ${result.failures.size - 12} 个失败项未显示。", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(enabled = !running, onClick = { opened = false }) { Text("关闭") } },
    )
}

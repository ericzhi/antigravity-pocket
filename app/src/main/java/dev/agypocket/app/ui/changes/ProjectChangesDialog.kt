package dev.agypocket.app.ui.changes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.agypocket.app.workspace.DiffLineKind
import dev.agypocket.app.workspace.ProjectChangeKind
import dev.agypocket.app.workspace.ProjectChangeSet
import dev.agypocket.app.workspace.ProjectFileChange

@Composable
fun ProjectChangesDialog(changes: ProjectChangeSet, onDismiss: () -> Unit) {
    var expanded by remember(changes) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("本轮文件变化") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (changes.incomplete) "只显示可核对的文件；有些文件过大、无法读取或超出扫描范围。"
                    else "对照本轮前后的项目文件。版本库、生成目录和常见敏感文件不纳入。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (changes.entries.isEmpty()) {
                    Text(if (changes.incomplete) "没有核对到可显示的变化。" else "可检查的项目文件没有变化。")
                } else {
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 410.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(changes.entries, key = { it.relativePath }) { change ->
                            ProjectChangeEntry(change, expanded == change.relativePath) {
                                expanded = if (expanded == change.relativePath) null else change.relativePath
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun ProjectChangeEntry(change: ProjectFileChange, expanded: Boolean, onToggle: () -> Unit) {
    val label = when (change.kind) {
        ProjectChangeKind.ADDED -> "新增"
        ProjectChangeKind.MODIFIED -> "修改"
        ProjectChangeKind.DELETED -> "删除"
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.surfaceVariant)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (expanded) "收起差异" else "展开差异", onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                color = if (change.kind == ProjectChangeKind.DELETED) colors.error else colors.primary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(change.relativePath, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            Text(if (expanded) "▴" else "▾", color = colors.onSurfaceVariant)
        }
        if (expanded) {
            val diff = remember(change) { change.preview() }
            if (diff == null || diff.lines.isEmpty() || diff.truncated) {
                Text(
                    when {
                        diff == null -> "不预览二进制、过长或可能含敏感内容的文件。"
                        diff.truncated -> "差异预览已截断，未显示所有行。"
                        else -> "未显示到文本行变化（可能只改了换行格式）。"
                    },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (diff != null && diff.lines.isNotEmpty()) {
                Column(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
                    diff.lines.forEach { line ->
                        val marker = when (line.kind) {
                            DiffLineKind.ADDED -> "+ "
                            DiffLineKind.REMOVED -> "− "
                            DiffLineKind.CONTEXT -> "  "
                        }
                        val color = when (line.kind) {
                            DiffLineKind.ADDED -> colors.primary
                            DiffLineKind.REMOVED -> colors.error
                            DiffLineKind.CONTEXT -> colors.onSurfaceVariant
                        }
                        Text(
                            marker + line.text,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 1.dp),
                            color = color,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}
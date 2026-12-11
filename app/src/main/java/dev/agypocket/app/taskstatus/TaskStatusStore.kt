package dev.agypocket.app.taskstatus

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.AtomicFile
import android.util.Log
import dev.agypocket.app.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

enum class PocketTaskPhase(val label: String, val active: Boolean = false) {
    RUNNING("正在运行", true),
    WAITING_FOR_APPROVAL("等待你确认", true),
    COMPLETED("任务已完成"),
    INTERRUPTED("任务已中断"),
    FAILED("任务未完成"),
}

data class PocketTaskStatus(
    val id: String,
    val conversationId: String?,
    val phase: PocketTaskPhase,
    val updatedAtMillis: Long,
) {
    val label get() = phase.label
}

/**
 * Local journal for the app's latest chat task. This tracks transitions only, not prompts or
 * authorization details. ACP turns cannot be resumed from this journal; a previous live state
 * is reconciled as interrupted when its owning ViewModel is created again.
 */
class TaskStatusStore(context: Context) {
    private val app = context.applicationContext
    private val journal = AtomicFile(File(app.filesDir, "task-status-v1.json"))
    private val _state = MutableStateFlow(read())
    val state: StateFlow<PocketTaskStatus?> = _state.asStateFlow()

    init {
        _state.value?.takeIf { it.phase.active }?.let { previous ->
            val interrupted = previous.copy(
                phase = PocketTaskPhase.INTERRUPTED,
                updatedAtMillis = System.currentTimeMillis(),
            )
            persist(interrupted)
            runCatching { app.getSystemService(NotificationManager::class.java).cancel(PENDING_NOTIFICATION) }
        }
    }

    @Synchronized
    fun start(conversationId: String?): String {
        val status = PocketTaskStatus(
            id = UUID.randomUUID().toString(),
            conversationId = conversationId?.takeIf { isTaskId(it) },
            phase = PocketTaskPhase.RUNNING,
            updatedAtMillis = System.currentTimeMillis(),
        )
        persist(status)
        runCatching { app.getSystemService(NotificationManager::class.java).cancel(PENDING_NOTIFICATION) }
        return status.id
    }

    fun waiting(id: String?) = advance(id, PocketTaskPhase.WAITING_FOR_APPROVAL)
    fun resume(id: String?) = advance(id, PocketTaskPhase.RUNNING)
    fun complete(id: String?, failed: Boolean = false) =
        advance(id, if (failed) PocketTaskPhase.FAILED else PocketTaskPhase.COMPLETED)
    fun interrupt(id: String?) = advance(id, PocketTaskPhase.INTERRUPTED)

    @Synchronized
    private fun advance(id: String?, next: PocketTaskPhase) {
        val previous = _state.value ?: return
        if (id == null || id != previous.id || !previous.phase.active || previous.phase == next) return
        val status = previous.copy(phase = next, updatedAtMillis = System.currentTimeMillis())
        persist(status)
        if (next == PocketTaskPhase.RUNNING || next == PocketTaskPhase.INTERRUPTED) {
            runCatching { app.getSystemService(NotificationManager::class.java).cancel(PENDING_NOTIFICATION) }
        } else {
            runCatching { notifyTask(status) }
        }
    }

    private fun read(): PocketTaskStatus? = try {
        val data = journal.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
        val json = JSONObject(data)
        val id = json.getString("id")
        val conversationId = json.optString("conversationId").takeIf { isTaskId(it) }
        if (isTaskId(id)) PocketTaskStatus(
            id = id,
            conversationId = conversationId,
            phase = PocketTaskPhase.valueOf(json.getString("phase")),
            updatedAtMillis = json.getLong("updatedAtMillis"),
        ) else null
    } catch (_: Exception) {
        null
    }

    private fun persist(status: PocketTaskStatus) {
        var stream: FileOutputStream? = null
        try {
            val output = journal.startWrite()
            stream = output
            val json = JSONObject()
                .put("id", status.id)
                .put("conversationId", status.conversationId.orEmpty())
                .put("phase", status.phase.name)
                .put("updatedAtMillis", status.updatedAtMillis)
            output.write(json.toString().toByteArray(Charsets.UTF_8))
            journal.finishWrite(output)
        } catch (failure: IOException) {
            stream?.let { runCatching { journal.failWrite(it) } }
            Log.w("PocketTaskStatus", "Unable to persist local task status", failure)
        }
        _state.value = status
    }

    private fun notifyTask(status: PocketTaskStatus) {
        val notifications = app.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL_ID, "任务与审批", NotificationManager.IMPORTANCE_DEFAULT)
            .apply {
                description = "任务完成、失败或需要你确认时提醒"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
        notifications.createNotificationChannel(channel)
        if (!notifications.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val launch = Intent(app, MainActivity::class.java).apply {
            action = OPEN_TASK_ACTION
            putExtra(EXTRA_CONVERSATION, status.conversationId)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            app, PENDING_NOTIFICATION, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle("Antigravity Pocket")
            .setContentText(status.label)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()
        notifications.notify(PENDING_NOTIFICATION, notification)
    }

    companion object {
        private const val CHANNEL_ID = "pocket_task_alerts"
        private const val PENDING_NOTIFICATION = 1002
        private const val OPEN_TASK_ACTION = "dev.agypocket.app.OPEN_TASK"
        private const val EXTRA_CONVERSATION = "task_conversation_id"
        private val idPattern = Regex("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}")
        private fun isTaskId(value: String) = idPattern.matches(value)

        fun notificationConversationId(intent: Intent?): String? =
            intent?.takeIf { it.action == OPEN_TASK_ACTION }
                ?.let { runCatching { it.getStringExtra(EXTRA_CONVERSATION) }.getOrNull() }
                ?.takeIf { isTaskId(it) }
    }
}

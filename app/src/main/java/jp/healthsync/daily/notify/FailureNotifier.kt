package jp.healthsync.daily.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import jp.healthsync.daily.HealthSyncApp
import jp.healthsync.daily.MainActivity
import jp.healthsync.daily.R
import jp.healthsync.daily.sync.FailedSend
import jp.healthsync.daily.sync.WorkDecision

/**
 * Posts one local notification per failure kind. Transient WorkManager retries
 * do not post. A successful resend that empties the queue cancels the item.
 */
object FailureNotifier {
    const val ACTION_SHOW_FAILED_QUEUE = "jp.healthsync.daily.SHOW_FAILED_QUEUE"
    const val ACTION_RETRY_FAILED = "jp.healthsync.daily.RETRY_FAILED"
    const val EXTRA_SHOW_FAILED_QUEUE = "show_failed_queue"
    const val EXTRA_RETRY_FAILED = "retry_failed"

    fun afterHealthRun(context: Context, decision: WorkDecision) {
        sync(context, healthSettled = runSettled(decision), locationSettled = false)
    }

    fun afterLocationRun(context: Context, decision: WorkDecision) {
        sync(context, healthSettled = false, locationSettled = runSettled(decision))
    }

    fun afterQueueRetry(context: Context, decision: WorkDecision) {
        val settled = runSettled(decision)
        sync(context, healthSettled = settled, locationSettled = settled)
    }

    /** Manual sends and app start: treat the current queue as settled. */
    fun syncSettled(context: Context) {
        sync(context, healthSettled = true, locationSettled = true)
    }

    fun sync(
        context: Context,
        healthSettled: Boolean,
        locationSettled: Boolean,
    ) {
        val app = context.applicationContext
        val graph = (app as? HealthSyncApp)?.graph ?: return
        graph.failedSends.syncLocation(graph.locationStore.daysNeedingUpload())
        val enabled = graph.settings.failureNotificationsEnabled()
        val queue = graph.failedSends.list()
        val decisions = decideFailureNotices(
            enabled = enabled,
            queue = queue,
            healthSettled = healthSettled,
            locationSettled = locationSettled,
        )
        apply(app, decisions, queue)
    }

    fun clearAll(context: Context) {
        val manager = NotificationManagerCompat.from(context.applicationContext)
        manager.cancel(HEALTH_FAILURE_NOTIFICATION_ID)
        manager.cancel(LOCATION_FAILURE_NOTIFICATION_ID)
    }

    private fun apply(
        context: Context,
        decisions: List<NoticeDecision>,
        queue: List<FailedSend>,
    ) {
        ensureChannel(context)
        val manager = NotificationManagerCompat.from(context)
        for (decision in decisions) {
            when (decision.op) {
                NoticeOp.CLEAR -> manager.cancel(notificationId(decision.kind))
                NoticeOp.KEEP -> Unit
                NoticeOp.SHOW -> {
                    val content = decision.content ?: buildFailureNotice(
                        decision.kind,
                        queue.filter { it.kind == failedSendKind(decision.kind) },
                    )
                    post(context, manager, content)
                }
            }
        }
    }

    private fun post(
        context: Context,
        manager: NotificationManagerCompat,
        content: FailureNoticeContent,
    ) {
        if (!NotificationPermissions.canPost(context)) return
        val id = notificationId(content.kind)
        val tap = activityIntent(context, retry = false, requestCode = id)
        val retry = activityIntent(context, retry = true, requestCode = id + 100)
        val notification = NotificationCompat.Builder(context, FAILURE_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_failure)
            .setContentTitle(content.title)
            .setContentText(content.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.text))
            .setContentIntent(tap)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setGroup(FAILURE_NOTIFICATION_GROUP)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .addAction(0, "まとめて再送", retry)
            .build()
        try {
            manager.notify(id, notification)
        } catch (_: SecurityException) {
            // Permission can disappear between the check and notify().
        }
    }

    private fun activityIntent(
        context: Context,
        retry: Boolean,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = if (retry) ACTION_RETRY_FAILED else ACTION_SHOW_FAILED_QUEUE
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_SHOW_FAILED_QUEUE, true)
            putExtra(EXTRA_RETRY_FAILED, retry)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            FAILURE_NOTIFICATION_CHANNEL_ID,
            "送信エラー",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "ヘルス送信や位置アップロードが最終的に失敗したときに知らせます"
        }
        manager.createNotificationChannel(channel)
    }
}

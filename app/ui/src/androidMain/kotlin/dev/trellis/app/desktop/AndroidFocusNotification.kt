package dev.trellis.app.desktop

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import dev.trellis.app.mobile.clockText

private const val CHANNEL_ID = "trellis-focus-timer"
private const val NOTIFICATION_ID = 0x464F4355
private const val DISMISSED_SESSION = "dismissed-session"
private const val TIMEOUT_ELAPSED_REALTIME = "timeout-elapsed-realtime"
// Notification.EXTRA_REQUEST_PROMOTED_ONGOING is public from API 36. The app compiles with API 35.
private const val REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

/** The system chronometer continues rendering while the Activity is in the background. */
@Composable
fun AndroidFocusNotificationEffect(runtime: AppRuntime, icon: Int, refreshToken: Int) {
    val context = LocalContext.current.applicationContext
    LaunchedEffect(context, runtime, icon, refreshToken) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "专注计时", NotificationManager.IMPORTANCE_LOW).apply {
                description = "显示正在进行的专注计时"
            },
        )
        snapshotFlow { runtime.focusNotificationState() }.collect { state ->
            if (state == null || focusNotificationPrefs(context).getString(DISMISSED_SESSION, null) == state.sessionId) {
                manager.cancel(NOTIFICATION_ID)
            } else if (manager.areNotificationsEnabled()) {
                val notification = buildNotification(context, manager, state, icon)
                // Notification permission can change between checking it and posting.
                try {
                    manager.notify(NOTIFICATION_ID, notification)
                } catch (_: SecurityException) {
                    // In-app timing remains available.
                }
            }
        }
    }
}

private fun focusSessionUri(sessionId: String): Uri =
    Uri.Builder().scheme("trellis").authority("focus").appendPath(sessionId).build()

internal fun focusTimerPendingIntent(context: Context, sessionId: String): PendingIntent? {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
    launch.data = focusSessionUri(sessionId)
    launch.putExtra(AndroidNav.FOCUS_SESSION_EXTRA, sessionId)
    launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    return PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE)
}

private fun buildNotification(
    context: Context,
    manager: NotificationManager,
    state: FocusNotificationState,
    icon: Int,
): Notification {
    val display = state.display
    val now = SystemClock.elapsedRealtime()
    val countdownDeadline = (display as? FocusNotificationDisplay.Running)
        ?.takeIf { it.countdown && it.anchorMs > now }?.anchorMs
    val dismiss = Intent(context, FocusNotificationDismissReceiver::class.java).apply {
        data = focusSessionUri(state.sessionId).buildUpon()
            .appendPath(countdownDeadline?.toString() ?: "dismiss").build()
        putExtra(AndroidNav.FOCUS_SESSION_EXTRA, state.sessionId)
        if (countdownDeadline != null) putExtra(TIMEOUT_ELAPSED_REALTIME, countdownDeadline)
    }
    val builder = Notification.Builder(context, CHANNEL_ID)
        .setSmallIcon(icon)
        .setContentTitle(state.title)
        .setOnlyAlertOnce(true)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setContentIntent(focusTimerPendingIntent(context, state.sessionId))
        .setDeleteIntent(PendingIntent.getBroadcast(context, 0, dismiss, PendingIntent.FLAG_IMMUTABLE))
        .setShowWhen(false)

    when {
        display is FocusNotificationDisplay.Running && (!display.countdown || display.anchorMs > now) -> {
            val offset = display.anchorMs - now
            builder.setContentText(if (display.countdown) "专注倒计时" else "专注正计时")
                .setOngoing(true)
                .setWhen(System.currentTimeMillis() + offset)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(display.countdown)
            // If the process is suspended at the deadline, remove the running display before it counts past zero.
            if (display.countdown) builder.setTimeoutAfter(offset)
            if (manager.canPromoteFocusNotification()) {
                builder.addExtras(Bundle().apply { putBoolean(REQUEST_PROMOTED_ONGOING, true) })
            }
        }
        display is FocusNotificationDisplay.Paused ->
            builder.setContentText("已暂停 · " + clockText(display.seconds)).setOngoing(true)
        display == FocusNotificationDisplay.PendingCredit -> builder.setContentText("待记入专注记录")
        else -> builder.setContentText("专注时间到")
    }
    return builder.build()
}

private fun NotificationManager.canPromoteFocusNotification(): Boolean =
    Build.VERSION.SDK_INT >= 36 && runCatching {
        NotificationManager::class.java.getMethod("canPostPromotedNotifications").invoke(this) == true
    }.getOrDefault(false)

private fun focusNotificationPrefs(context: Context) =
    context.getSharedPreferences(CHANNEL_ID, Context.MODE_PRIVATE)

class FocusNotificationDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getStringExtra(AndroidNav.FOCUS_SESSION_EXTRA) ?: return
        // Android can also send the delete intent on timeout. Allow the finished state to be shown.
        val deadline = intent.getLongExtra(TIMEOUT_ELAPSED_REALTIME, Long.MAX_VALUE)
        if (SystemClock.elapsedRealtime() >= deadline) return
        focusNotificationPrefs(context).edit().putString(DISMISSED_SESSION, sessionId).apply()
    }
}

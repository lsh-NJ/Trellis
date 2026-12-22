package dev.trellis.app.desktop

internal data class FocusNotificationState(
    val sessionId: String,
    val title: String,
    val display: FocusNotificationDisplay,
)

internal sealed interface FocusNotificationDisplay {
    // A running timer keeps the same monotonic start or deadline between UI ticks.
    data class Running(val anchorMs: Long, val countdown: Boolean) : FocusNotificationDisplay
    data class Paused(val seconds: Int) : FocusNotificationDisplay
    data object Finished : FocusNotificationDisplay
    data object PendingCredit : FocusNotificationDisplay
}

package com.peteybytes.sliver.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon

/**
 * Posts/cancels the "Accessibility is off — show Sliver manually" notification (task 16, AC7):
 * the notification half of this task's tile-*or*-notification manual-show fallback (see
 * `tile/SliverTileService.kt`'s doc comment for the QS-tile half).
 *
 * ## Why this can't live in [OverlayService], and why it's a *separate* notification
 *
 * [OverlayService] already owns a foreground-service notification (`CHANNEL_ID = "sliver_overlay"`,
 * `IMPORTANCE_MIN`, silent/collapsed housekeeping chrome — see that class's "Foreground
 * notification" section), but that notification only exists *while `OverlayService` is already
 * running*, i.e. **while the sliver is already showing**. The manual-show affordance is needed
 * precisely in the opposite situation — accessibility denied, nothing running, nothing will ever
 * start it on its own — so adding an action to the FGS notification is a non-starter: by
 * construction that notification isn't there yet when the user needs the fallback. This is
 * therefore a distinct notification, on its own channel, with its own lifecycle decoupled from
 * `OverlayService` entirely: [updateAccessibilityDeniedNotification] posts it whenever
 * accessibility is observed denied and cancels it once accessibility is observed granted, called
 * from `ui/config/OnboardingScreen.kt` on every grant-state re-check (task 5's existing
 * `ON_RESUME`-driven `rememberGrantState`) — see that file's `LaunchedEffect` call site.
 *
 * `IMPORTANCE_DEFAULT` (not `IMPORTANCE_MIN`, unlike the FGS channel) is used deliberately: this
 * notification exists specifically so the user *notices and can act on it* (tap "Show Sliver"),
 * the opposite intent from the FGS notification's "required Android housekeeping, stay out of the
 * way" role.
 *
 * ## Trigger point — no always-on background component when accessibility is denied
 *
 * By design (CONTEXT.md/plan.md's low-background-footprint stance), nothing runs persistently in
 * this app when accessibility is denied — no service exists to notice the grant state changed and
 * (re)post this notification on its own. The only code that reliably runs at all in that state is
 * whatever the user triggers by opening the app, so `OnboardingScreen`'s existing grant-state
 * re-check (already re-run on every `ON_RESUME`, task 5) is the natural, honest trigger point:
 * this notification's presence reflects "the last time the user had the app open, accessibility
 * was denied" rather than a live, continuously-updated signal. Documented as a known,
 * deliberate limitation rather than solved with a new always-on component, which would work against
 * this project's own stated low-footprint goals for a corner-case notification refresh.
 */
object ManualShowNotifier {
    private const val CHANNEL_ID = "sliver_manual_show"
    private const val NOTIFICATION_ID = 1002

    /**
     * Ensures the "show Sliver manually" notification is posted while [accessibilityGranted] is
     * false, and cancels it once true (mapping's normal path — well, mapping isn't built yet
     * either way, task P0-P6 — but at minimum the *normal* sliver-show path via
     * `SliverAccessibilityService` — is available again, so the fallback nag is no longer needed).
     */
    fun updateAccessibilityDeniedNotification(context: Context, accessibilityGranted: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (accessibilityGranted) {
            nm.cancel(NOTIFICATION_ID)
            return
        }
        ensureChannel(nm)
        nm.notify(NOTIFICATION_ID, buildNotification(context))
    }

    private fun ensureChannel(nm: NotificationManager) {
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Sliver manual-show",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Lets you show the Sliver overlay manually while Accessibility is off."
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(context: Context): Notification {
        val showIntent = OverlayService.manualShowIntent(context)
        val showPendingIntent = PendingIntent.getForegroundService(
            context,
            0,
            showIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val action = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_view),
            "Show Sliver",
            showPendingIntent,
        ).build()
        return Notification.Builder(context, CHANNEL_ID)
            .setContentTitle("Accessibility is off")
            .setContentText("Mapping is unavailable. Tap \"Show Sliver\" to display it manually.")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(false)
            .setAutoCancel(false)
            .addAction(action)
            .build()
    }
}

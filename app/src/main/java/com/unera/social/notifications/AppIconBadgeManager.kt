package com.unera.social.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.unera.social.MainActivity
import com.unera.social.R

/**
 * Manages the home-screen app icon badge count across:
 * 1. Standard Android 8+ launcher badges (NotificationChannel.setShowBadge(true) + NotificationCompat.setNumber(count))
 * 2. Common OEM launchers (Samsung, Huawei, Sony, HTC, etc.) via best-effort broadcasts/provider updates
 *
 * Note: Android launchers control the visual format (red dot vs numeric pill like "5" / "99+").
 */
object AppIconBadgeManager {

    private const val TAG = "AppIconBadgeManager"
    private const val PREFS_NAME = "feathered_app_badge_prefs"
    private const val KEY_BADGE_COUNT = "app_icon_badge_count"

    private const val BADGE_CHANNEL_ID = "feathered_badge_count"
    private const val BADGE_CHANNEL_NAME = "Notification Badge"
    private const val BADGE_CHANNEL_DESC = "Keeps your app icon badge count in sync with unread notifications"
    private const val BADGE_NOTIFICATION_ID = 9001

    fun ensureBadgeChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                if (nm.getNotificationChannel(BADGE_CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        BADGE_CHANNEL_ID,
                        BADGE_CHANNEL_NAME,
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = BADGE_CHANNEL_DESC
                        setShowBadge(true)
                        enableLights(false)
                        enableVibration(false)
                        setSound(null, null)
                    }
                    nm.createNotificationChannel(channel)
                }
            }.onFailure { e ->
                Log.w(TAG, "Could not create badge notification channel", e)
            }
        }
    }

    fun getBadgeCount(context: Context): Int {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_BADGE_COUNT, 0)
            .coerceAtLeast(0)
    }

    /**
     * Increments the persisted badge count when an FCM notification arrives in the background/killed state.
     * Returns the updated count so the caller can pass it to NotificationCompat.Builder.setNumber(count).
     */
    fun incrementBadgeCount(context: Context): Int {
        val appCtx = context.applicationContext
        val next = (getBadgeCount(appCtx) + 1).coerceAtLeast(1)
        saveBadgeCount(appCtx, next)
        applyOemLauncherBadge(appCtx, next)
        return next
    }

    /**
     * Syncs the app icon badge count to match the live unread notifications count.
     * Passing 0 clears the badge everywhere.
     */
    fun setBadgeCount(context: Context, rawCount: Int) {
        val appCtx = context.applicationContext
        val count = rawCount.coerceAtLeast(0)
        val previous = getBadgeCount(appCtx)
        saveBadgeCount(appCtx, count)

        applyOemLauncherBadge(appCtx, count)
        updateSystemBadgeNotification(appCtx, count)

        if (previous != count) {
            Log.d(TAG, "Updated app icon badge count: $previous -> $count")
        }
    }

    fun clearBadge(context: Context) {
        setBadgeCount(context, 0)
    }

    private fun saveBadgeCount(appCtx: Context, count: Int) {
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_BADGE_COUNT, count)
            .apply()
    }

    private fun updateSystemBadgeNotification(appCtx: Context, count: Int) {
        ensureBadgeChannel(appCtx)
        val manager = NotificationManagerCompat.from(appCtx)

        if (count <= 0) {
            runCatching { manager.cancel(BADGE_NOTIFICATION_ID) }
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ActivityCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val launchIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("offline_nav_target", "notifications")
        }

        val pendingIntent = PendingIntent.getActivity(
            appCtx,
            BADGE_NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val label = if (count == 1) {
            "1 unread notification"
        } else {
            "$count unread notifications"
        }

        val notification = NotificationCompat.Builder(appCtx, BADGE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF1877F2.toInt())
            .setContentTitle(appCtx.getString(R.string.app_name))
            .setContentText(label)
            .setNumber(count)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setGroup("feathered_badge_summary")
            .build()

        runCatching {
            manager.notify(BADGE_NOTIFICATION_ID, notification)
        }.onFailure { e ->
            Log.w(TAG, "Unable to update system badge notification", e)
        }
    }

    private fun applyOemLauncherBadge(appCtx: Context, count: Int) {
        val packageName = appCtx.packageName
        val launcherClassName = resolveLauncherClassName(appCtx) ?: return

        // Samsung / LG / generic BADGE_COUNT_UPDATE
        runCatching {
            val samsungIntent = Intent("android.intent.action.BADGE_COUNT_UPDATE").apply {
                putExtra("badge_count", count)
                putExtra("badge_count_package_name", packageName)
                putExtra("badge_count_class_name", launcherClassName)
            }
            appCtx.sendBroadcast(samsungIntent)
        }

        // Huawei EMUI launcher badge provider
        runCatching {
            val extras = Bundle().apply {
                putString("package", packageName)
                putString("class", launcherClassName)
                putInt("badgenumber", count)
            }
            appCtx.contentResolver.call(
                Uri.parse("content://com.huawei.android.launcher.settings/badge/"),
                "change_badge",
                null,
                extras
            )
        }

        // Sony Xperia launcher
        runCatching {
            val sonyIntent = Intent("com.sonyericsson.home.action.UPDATE_BADGE").apply {
                putExtra("com.sonyericsson.home.intent.extra.badge.ACTIVITY_NAME", launcherClassName)
                putExtra("com.sonyericsson.home.intent.extra.badge.SHOW_MESSAGE", count > 0)
                putExtra("com.sonyericsson.home.intent.extra.badge.MESSAGE", if (count > 0) count.toString() else "")
                putExtra("com.sonyericsson.home.intent.extra.badge.PACKAGE_NAME", packageName)
            }
            appCtx.sendBroadcast(sonyIntent)
        }

        // HTC Sense launcher
        runCatching {
            val htcIntent = Intent("com.htc.launcher.action.SET_NOTIFICATION").apply {
                putExtra("com.htc.launcher.extra.COMPONENT", "$packageName/$launcherClassName")
                putExtra("com.htc.launcher.extra.COUNT", count)
            }
            appCtx.sendBroadcast(htcIntent)
        }
    }

    private fun resolveLauncherClassName(context: Context): String? {
        return runCatching {
            context.packageManager
                .getLaunchIntentForPackage(context.packageName)
                ?.component
                ?.className
                ?: MainActivity::class.java.name
        }.getOrNull()
    }
}

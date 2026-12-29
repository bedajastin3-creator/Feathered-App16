package com.unera.social.notifications

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.unera.social.MainActivity
import com.unera.social.R
import com.unera.social.data.FcmTokenManager
import com.unera.social.model.Notification
import com.unera.social.model.NotificationType
import java.util.Locale

/**
 * Triggers Android heads-up pop-up notifications from the Notifications API
 * while the app is open/running, deduplicating against:
 * 1. Already-seen notification IDs persisted per user (never spams old history on first sync)
 * 2. FCM push notifications already delivered for the same event
 */
object ApiNotificationPopupHelper {

    private const val TAG = "ApiNotifPopup"
    private const val PREFS_NAME = "feathered_api_notif_popups"
    private const val MAX_TRACKED_ENTRIES = 250
    private const val MAX_POPUPS_PER_SYNC = 3
    private const val SUMMARY_ID = 1001

    private fun seededKey(userId: Long) = "seeded_$userId"
    private fun idsKey(userId: Long) = "ids_$userId"
    private fun keysKey(userId: Long) = "keys_$userId"

    /**
     * Records an incoming FCM push notification's dedup signature so a subsequent
     * Notifications API poll does not fire a duplicate pop-up banner.
     */
    fun recordFcmDelivered(
        context: Context,
        userId: Long,
        type: String,
        entityType: String,
        entityId: String,
        parentId: String
    ) {
        if (userId <= 0L) return
        val key = buildDedupKey(
            rawType = type,
            entityType = entityType,
            entityId = entityId.toLongOrNull(),
            parentId = parentId.toLongOrNull()
        ) ?: return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val keys = prefs.getStringSet(keysKey(userId), emptySet())?.toMutableList() ?: mutableListOf()
        if (!keys.contains(key)) {
            keys.add(key)
            prefs.edit()
                .putStringSet(keysKey(userId), keys.takeLast(MAX_TRACKED_ENTRIES).toSet())
                .apply()
        }
    }

    /**
     * Marks a batch of notifications as already seen/alerted without showing pop-ups
     * (used when the user opens the Notifications screen or reads notifications).
     */
    fun markSeen(context: Context, userId: Long, notifications: List<Notification>) {
        if (userId <= 0L || notifications.isEmpty()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(idsKey(userId), emptySet())?.toMutableList() ?: mutableListOf()
        val keys = prefs.getStringSet(keysKey(userId), emptySet())?.toMutableList() ?: mutableListOf()
        notifications.forEach { n ->
            if (n.id.isNotBlank() && !ids.contains(n.id)) ids.add(n.id)
            buildNotificationDedupKey(n)?.let { k -> if (!keys.contains(k)) keys.add(k) }
        }
        prefs.edit()
            .putBoolean(seededKey(userId), true)
            .putStringSet(idsKey(userId), ids.takeLast(MAX_TRACKED_ENTRIES).toSet())
            .putStringSet(keysKey(userId), keys.takeLast(MAX_TRACKED_ENTRIES).toSet())
            .apply()
    }

    /**
     * Compares newly fetched API notifications against already-alerted IDs and posts
     * Android heads-up pop-up notifications for any brand-new unread items.
     */
    fun onNotificationsFetched(
        context: Context,
        userId: Long,
        incoming: List<Notification>,
        totalUnreadCount: Int,
        suppressPopups: Boolean = false
    ) {
        if (userId <= 0L || incoming.isEmpty()) return
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val isSeeded = prefs.getBoolean(seededKey(userId), false)

        if (!isSeeded) {
            markSeen(appCtx, userId, incoming)
            return
        }

        val seenIds = prefs.getStringSet(idsKey(userId), emptySet())?.toMutableSet() ?: mutableSetOf()
        val seenKeys = prefs.getStringSet(keysKey(userId), emptySet())?.toMutableSet() ?: mutableSetOf()

        val brandNewUnread = if (suppressPopups) {
            emptyList()
        } else {
            incoming.filter { n ->
                val dedupKey = buildNotificationDedupKey(n)
                !n.isRead &&
                    n.id.isNotBlank() &&
                    n.id !in seenIds &&
                    (dedupKey == null || dedupKey !in seenKeys)
            }
        }

        // Record all incoming items immediately so none can alert twice
        val updatedIds = seenIds.toMutableList()
        val updatedKeys = seenKeys.toMutableList()
        incoming.forEach { n ->
            if (n.id.isNotBlank() && !updatedIds.contains(n.id)) updatedIds.add(n.id)
            buildNotificationDedupKey(n)?.let { k -> if (!updatedKeys.contains(k)) updatedKeys.add(k) }
        }
        prefs.edit()
            .putBoolean(seededKey(userId), true)
            .putStringSet(idsKey(userId), updatedIds.takeLast(MAX_TRACKED_ENTRIES).toSet())
            .putStringSet(keysKey(userId), updatedKeys.takeLast(MAX_TRACKED_ENTRIES).toSet())
            .apply()

        if (brandNewUnread.isEmpty()) return

        FcmTokenManager.createNotificationChannel(appCtx)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ActivityCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        brandNewUnread.take(MAX_POPUPS_PER_SYNC).forEach { notif ->
            postHeadsUpPopup(
                appCtx = appCtx,
                notif = notif,
                badgeCount = totalUnreadCount.coerceAtLeast(1)
            )
        }
    }

    private fun postHeadsUpPopup(
        appCtx: Context,
        notif: Notification,
        badgeCount: Int
    ) {
        val resolvedType = resolveRawType(notif)
        val resolvedEntityType = resolveEntityType(notif, resolvedType)
        val resolvedParentId = if (resolvedEntityType == "group_post") {
            notif.groupId?.takeIf { it > 0L }
        } else {
            notif.commentId?.takeIf { it > 0L }
        }

        val launchIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("type", resolvedType)
            putExtra("entityType", resolvedEntityType)
            putExtra("entityId", notif.entityId?.takeIf { it > 0L }?.toString().orEmpty())
            putExtra("parentId", resolvedParentId?.toString().orEmpty())
            putExtra("actorId", notif.user.id.takeIf { it > 0L }?.toString().orEmpty())
            putExtra("notificationId", notif.id)
            putExtra("reactionType", notif.reactionType)
            putExtra("previewText", notif.previewText.orEmpty())
        }

        val notificationId = buildNotificationIntId(notif, resolvedEntityType)
        val pendingIntent = PendingIntent.getActivity(
            appCtx,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = buildPopupTitle(notif, resolvedType)
        val body = buildPopupBody(notif)

        val notification = NotificationCompat.Builder(appCtx, FcmTokenManager.NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF1877F2.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setNumber(badgeCount)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(appCtx).notify(notificationId, notification)
            Log.d(TAG, "Posted heads-up popup for notif id=${notif.id}, entity=$resolvedEntityType:${notif.entityId}")
        }.onFailure { e ->
            Log.w(TAG, "Failed to post popup notification for id=${notif.id}", e)
        }
    }

    private fun resolveRawType(notif: Notification): String {
        val raw = notif.rawType.trim().lowercase(Locale.ROOT)
        if (raw.isNotBlank()) return raw
        return when (notif.type) {
            NotificationType.COMMENT -> "comment"
            NotificationType.REACTION, NotificationType.LIKE -> "reaction"
            NotificationType.SHARE -> "share"
            NotificationType.FOLLOW -> "follow"
            NotificationType.MESSAGE -> "message"
            NotificationType.GROUP_INVITE -> "group_invite"
            NotificationType.EVENT -> "event"
            NotificationType.MUSIC -> "song"
            else -> "notification"
        }
    }

    private fun resolveEntityType(notif: Notification, resolvedType: String): String {
        val raw = notif.entityType.trim().lowercase(Locale.ROOT)
        if (raw.isNotBlank()) return raw
        return when {
            notif.groupId != null && notif.groupId > 0L && notif.entityId != null && notif.entityId > 0L -> "group_post"
            notif.type == NotificationType.GROUP_INVITE -> "group_invite"
            notif.type == NotificationType.EVENT -> "event"
            notif.type == NotificationType.MUSIC -> "song"
            notif.type == NotificationType.FOLLOW -> "profile"
            notif.type == NotificationType.MESSAGE -> "message"
            notif.entityId != null && notif.entityId > 0L && resolvedType in listOf(
                "like", "react", "reaction", "comment", "reply", "discuss", "mention", "share", "post_comment", "post_reaction"
            ) -> "post"
            else -> ""
        }
    }

    private fun buildPopupTitle(notif: Notification, resolvedType: String): String {
        val actor = notif.user.name.trim().takeIf { it.isNotBlank() }
        val actionLabel = when {
            resolvedType.contains("mention") -> "New Mention"
            resolvedType.contains("reply") -> "New Reply"
            resolvedType.contains("comment") || resolvedType.contains("discuss") -> "New Comment"
            resolvedType.contains("react") || resolvedType.contains("like") -> "New Reaction"
            resolvedType.contains("share") -> "Post Shared"
            resolvedType.contains("follow") -> "New Follower"
            resolvedType.contains("group") -> "Group Update"
            resolvedType.contains("event") -> "Event Update"
            resolvedType.contains("song") -> "Music Update"
            resolvedType.contains("message") -> "New Message"
            else -> "Feathered Social"
        }
        return if (actor != null && actionLabel != "Feathered Social") {
            "$actor · $actionLabel"
        } else {
            actor ?: actionLabel
        }
    }

    private fun buildPopupBody(notif: Notification): String {
        val content = notif.content.trim()
        val preview = notif.previewText?.trim()?.takeIf { it.isNotBlank() }
        return when {
            content.isNotBlank() && preview != null && !content.contains(preview, ignoreCase = true) ->
                "$content\n\"$preview\""
            content.isNotBlank() -> content
            preview != null -> preview
            else -> "Tap to view in Feathered Social."
        }
    }

    private fun buildNotificationDedupKey(n: Notification): String? {
        val type = resolveRawType(n)
        val entity = resolveEntityType(n, type)
        val parent = if (entity == "group_post") n.groupId else n.commentId
        return buildDedupKey(type, entity, n.entityId, parent)
    }

    private fun buildDedupKey(
        rawType: String,
        entityType: String,
        entityId: Long?,
        parentId: Long?
    ): String? {
        val t = rawType.trim().lowercase(Locale.ROOT)
        val e = entityType.trim().lowercase(Locale.ROOT)
        if (e.isBlank() && (entityId == null || entityId <= 0L)) return null
        return "$t:$e:${entityId ?: 0L}:${parentId ?: 0L}"
    }

    private fun buildNotificationIntId(notif: Notification, resolvedEntityType: String): Int {
        val raw = ("api_${notif.id}_${resolvedEntityType}_${notif.entityId ?: 0L}").hashCode()
        val positive = (raw and 0x7FFFFFFF).coerceAtLeast(3000)
        return if (positive == SUMMARY_ID) positive + 1 else positive
    }
}

package com.unera.social.data

import android.content.Context
import android.util.Log
import com.unera.social.model.Notification
import com.unera.social.model.NotificationType
import com.unera.social.model.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * NotificationsDiskCache
 *
 * Persistent per-user cache for already-seen notifications stored under
 * `filesDir/feathered_data_cache/notifications_u{userId}.json`.
 *
 * Goals (minimizing database & network cost):
 * - Persist loaded notifications + seen/read IDs + pagination tail flag across restarts.
 * - Never re-request already-seen notifications on polling, bell reopen, or pagination.
 * - Preserve local read/deleted mutations immediately so stale unread states never return.
 */
object NotificationsDiskCache {
    private const val TAG = "NotificationsDiskCache"
    private const val CACHE_DIR_NAME = "feathered_data_cache"
    private const val MAX_CACHED_NOTIFICATIONS = 200
    private const val MAX_SEEN_IDS = 1000

    data class Snapshot(
        val notifications: List<Notification> = emptyList(),
        val seenIds: Set<String> = emptySet(),
        val readIds: Set<String> = emptySet(),
        val deletedIds: Set<String> = emptySet(),
        val allHistoryLoaded: Boolean = false,
        val lastSyncedAtMs: Long = 0L
    )

    @Volatile
    private var cacheDir: File? = null

    private val memorySnapshots = ConcurrentHashMap<Long, Snapshot>()

    fun init(context: Context) {
        if (cacheDir != null) return
        synchronized(this) {
            if (cacheDir == null) {
                cacheDir = File(context.applicationContext.filesDir, CACHE_DIR_NAME).apply {
                    if (!exists()) mkdirs()
                }
            }
        }
    }

    private fun fileFor(userId: Long): File? {
        val dir = cacheDir ?: return null
        return File(dir, "notifications_u$userId.json")
    }

    fun getMemorySnapshot(userId: Long): Snapshot? {
        if (userId <= 0L) return null
        return memorySnapshots[userId]
    }

    fun load(userId: Long): Snapshot {
        if (userId <= 0L) return Snapshot()
        memorySnapshots[userId]?.let { return it }
        val file = fileFor(userId) ?: return Snapshot()
        if (!file.exists()) return Snapshot()
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val notifications = mutableListOf<Notification>()
            val notifArr = root.optJSONArray("notifications")
            if (notifArr != null) {
                for (i in 0 until notifArr.length()) {
                    val obj = notifArr.optJSONObject(i) ?: continue
                    decodeNotification(obj)?.let { notifications.add(it) }
                }
            }
            val seenIds = decodeStringSet(root.optJSONArray("seenIds"))
            val readIds = decodeStringSet(root.optJSONArray("readIds"))
            val deletedIds = decodeStringSet(root.optJSONArray("deletedIds"))
            val allHistoryLoaded = root.optBoolean("allHistoryLoaded", false)
            val lastSyncedAtMs = root.optLong("lastSyncedAtMs", 0L)

            val reconciled = notifications
                .filterNot { it.id in deletedIds }
                .map { if (it.id in readIds) it.copy(isRead = true) else it }
                .distinctBy { it.id }

            Snapshot(
                notifications = reconciled,
                seenIds = seenIds,
                readIds = readIds,
                deletedIds = deletedIds,
                allHistoryLoaded = allHistoryLoaded,
                lastSyncedAtMs = lastSyncedAtMs
            ).also { memorySnapshots[userId] = it }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load notifications cache for u$userId: ${e.message}")
            Snapshot()
        }
    }

    suspend fun loadAsync(userId: Long): Snapshot = withContext(Dispatchers.IO) {
        load(userId)
    }

    /**
     * Merges a newly fetched page from the server into the cached snapshot.
     * Existing already-seen items are preserved without losing local read state,
     * and deleted IDs are never re-added.
     */
    fun mergePage(
        userId: Long,
        incoming: List<Notification>,
        isTailPage: Boolean,
        pageLimit: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Snapshot {
        if (userId <= 0L) return Snapshot()
        val current = load(userId)
        val filteredIncoming = incoming
            .filter { it.id.isNotBlank() && it.id !in current.deletedIds }
            .map { n -> if (n.id in current.readIds) n.copy(isRead = true) else n }

        val byId = LinkedHashMap<String, Notification>()
        if (isTailPage) {
            // Keep existing newer items first, then append unseen older items
            current.notifications.forEach { byId[it.id] = it }
            filteredIncoming.forEach { n ->
                val existing = byId[n.id]
                if (existing == null) {
                    byId[n.id] = n
                } else if (!existing.isRead && n.isRead) {
                    byId[n.id] = existing.copy(isRead = true)
                }
            }
        } else {
            // Prepend genuinely new server items at top, preserve already-seen items in order
            filteredIncoming.forEach { n ->
                val existing = current.notifications.find { it.id == n.id }
                byId[n.id] = if (existing != null) {
                    existing.copy(isRead = existing.isRead || n.isRead || n.id in current.readIds)
                } else {
                    n
                }
            }
            current.notifications.forEach { existing ->
                if (!byId.containsKey(existing.id)) {
                    byId[existing.id] = existing
                }
            }
        }

        val mergedList = byId.values.toList().take(MAX_CACHED_NOTIFICATIONS)
        val newSeenIds = LinkedHashSet<String>().apply {
            addAll(mergedList.map { it.id })
            addAll(current.seenIds)
        }.take(MAX_SEEN_IDS).toSet()
        val newReadIds = LinkedHashSet<String>().apply {
            addAll(current.readIds)
            mergedList.filter { it.isRead }.forEach { add(it.id) }
        }.take(MAX_SEEN_IDS).toSet()

        val reachedEnd = when {
            isTailPage -> incoming.size < pageLimit
            current.allHistoryLoaded -> true
            current.notifications.isEmpty() && incoming.size < pageLimit -> true
            else -> false
        }

        val updated = Snapshot(
            notifications = mergedList,
            seenIds = newSeenIds,
            readIds = newReadIds,
            deletedIds = current.deletedIds,
            allHistoryLoaded = reachedEnd,
            lastSyncedAtMs = nowMs
        )
        memorySnapshots[userId] = updated
        persistToDisk(userId, updated)
        return updated
    }

    fun markRead(userId: Long, notificationId: String, isRead: Boolean = true) {
        if (userId <= 0L || notificationId.isBlank()) return
        val current = load(userId)
        val updatedReadIds = current.readIds.toMutableSet().apply {
            if (isRead) add(notificationId) else remove(notificationId)
        }
        val updatedSeenIds = current.seenIds.toMutableSet().apply {
            add(notificationId)
        }
        val updatedList = current.notifications.map {
            if (it.id == notificationId) it.copy(isRead = isRead) else it
        }
        val updated = current.copy(
            notifications = updatedList,
            seenIds = updatedSeenIds,
            readIds = updatedReadIds
        )
        memorySnapshots[userId] = updated
        persistToDisk(userId, updated)
    }

    fun markAllRead(userId: Long) {
        if (userId <= 0L) return
        val current = load(userId)
        val updatedList = current.notifications.map { it.copy(isRead = true) }
        val updatedReadIds = LinkedHashSet<String>().apply {
            addAll(current.readIds)
            updatedList.forEach { add(it.id) }
        }.take(MAX_SEEN_IDS).toSet()
        val updatedSeenIds = LinkedHashSet<String>().apply {
            addAll(current.seenIds)
            updatedList.forEach { add(it.id) }
        }.take(MAX_SEEN_IDS).toSet()
        val updated = current.copy(
            notifications = updatedList,
            seenIds = updatedSeenIds,
            readIds = updatedReadIds
        )
        memorySnapshots[userId] = updated
        persistToDisk(userId, updated)
    }

    fun markDeleted(userId: Long, notificationId: String) {
        if (userId <= 0L || notificationId.isBlank()) return
        val current = load(userId)
        val updatedDeletedIds = LinkedHashSet<String>().apply {
            add(notificationId)
            addAll(current.deletedIds)
        }.take(MAX_SEEN_IDS).toSet()
        val updated = current.copy(
            notifications = current.notifications.filterNot { it.id == notificationId },
            deletedIds = updatedDeletedIds
        )
        memorySnapshots[userId] = updated
        persistToDisk(userId, updated)
    }

    fun clearMemory() {
        memorySnapshots.clear()
    }

    fun clearUser(userId: Long) {
        if (userId <= 0L) return
        memorySnapshots.remove(userId)
        runCatching { fileFor(userId)?.delete() }
    }

    private fun persistToDisk(userId: Long, snapshot: Snapshot) {
        val file = fileFor(userId) ?: return
        try {
            val root = JSONObject().apply {
                put("lastSyncedAtMs", snapshot.lastSyncedAtMs)
                put("allHistoryLoaded", snapshot.allHistoryLoaded)
                put("seenIds", JSONArray(snapshot.seenIds.toList()))
                put("readIds", JSONArray(snapshot.readIds.toList()))
                put("deletedIds", JSONArray(snapshot.deletedIds.toList()))
                put("notifications", JSONArray().apply {
                    snapshot.notifications.forEach { put(encodeNotification(it)) }
                })
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist notifications cache for u$userId: ${e.message}")
        }
    }

    private fun encodeUser(user: User): JSONObject = JSONObject().apply {
        put("id", user.id)
        put("name", user.name)
        put("username", user.username)
        put("profileImageUrl", user.profileImageUrl)
        put("isVerified", user.isVerified)
    }

    private fun decodeUser(obj: JSONObject?): User {
        if (obj == null) return User(0L, "User", "user", "")
        return User(
            id = obj.optLong("id", 0L),
            name = obj.optString("name", "User"),
            username = obj.optString("username", "user"),
            profileImageUrl = obj.optString("profileImageUrl", ""),
            isVerified = obj.optBoolean("isVerified", false)
        )
    }

    private fun encodeNotification(n: Notification): JSONObject = JSONObject().apply {
        put("id", n.id)
        put("user", encodeUser(n.user))
        put("content", n.content)
        put("timeAgo", n.timeAgo)
        put("type", n.type.name)
        put("isRead", n.isRead)
        put("rawType", n.rawType)
        put("reactionType", n.reactionType)
        put("entityType", n.entityType)
        if (n.entityId != null) put("entityId", n.entityId)
        if (n.commentId != null) put("commentId", n.commentId)
        if (n.groupId != null) put("groupId", n.groupId)
        if (n.groupName != null) put("groupName", n.groupName)
        if (n.inviteId != null) put("inviteId", n.inviteId)
        if (n.previewText != null) put("previewText", n.previewText)
        if (n.previewImage != null) put("previewImage", n.previewImage)
        put("actorsCount", n.actorsCount)
        put("actors", JSONArray().apply { n.actors.forEach { put(encodeUser(it)) } })
        put("timestamp", n.timestamp)
    }

    private fun decodeNotification(obj: JSONObject): Notification? {
        val id = obj.optString("id", "").trim()
        if (id.isBlank()) return null
        val typeName = obj.optString("type", NotificationType.LIKE.name)
        val type = runCatching { NotificationType.valueOf(typeName) }.getOrDefault(NotificationType.LIKE)
        val actorsArr = obj.optJSONArray("actors")
        val actors = mutableListOf<User>()
        if (actorsArr != null) {
            for (i in 0 until actorsArr.length()) {
                actorsArr.optJSONObject(i)?.let { actors.add(decodeUser(it)) }
            }
        }
        return Notification(
            id = id,
            user = decodeUser(obj.optJSONObject("user")),
            content = obj.optString("content", ""),
            timeAgo = obj.optString("timeAgo", "Just now"),
            type = type,
            isRead = obj.optBoolean("isRead", false),
            rawType = obj.optString("rawType", ""),
            reactionType = obj.optString("reactionType", ""),
            entityType = obj.optString("entityType", ""),
            entityId = if (obj.has("entityId") && !obj.isNull("entityId")) obj.optLong("entityId") else null,
            commentId = if (obj.has("commentId") && !obj.isNull("commentId")) obj.optLong("commentId") else null,
            groupId = if (obj.has("groupId") && !obj.isNull("groupId")) obj.optLong("groupId") else null,
            groupName = obj.optString("groupName").takeIf { it.isNotBlank() && it != "null" },
            inviteId = if (obj.has("inviteId") && !obj.isNull("inviteId")) obj.optLong("inviteId") else null,
            previewText = obj.optString("previewText").takeIf { it.isNotBlank() && it != "null" },
            previewImage = obj.optString("previewImage").takeIf { it.isNotBlank() && it != "null" },
            actorsCount = obj.optInt("actorsCount", 1),
            actors = actors,
            timestamp = obj.optLong("timestamp", System.currentTimeMillis())
        )
    }

    private fun decodeStringSet(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        val set = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optString(i, "").trim()
            if (v.isNotBlank()) set.add(v)
        }
        return set
    }
}

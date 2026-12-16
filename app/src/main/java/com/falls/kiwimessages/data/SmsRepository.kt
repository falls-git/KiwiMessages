package com.falls.kiwimessages.data

import android.content.ContentValues
import android.content.Context
import android.provider.Telephony
import com.falls.kiwimessages.domain.ParsedSmsMeta
import com.falls.kiwimessages.domain.SmsCategory
import com.falls.kiwimessages.domain.SmsClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SmsItem(
    val id: Long,
    val threadId: Long,
    val sender: String,
    val body: String,
    val timestamp: Long,
    val isRead: Boolean,
    val isSentByUser: Boolean,
    val meta: ParsedSmsMeta,
    val contactName: String? = null,
    val contactPhotoUri: String? = null
)

class SmsRepository(
    private val context: Context,
    private val contactResolver: ContactResolver? = null
) {
    private val cacheMutex = Mutex()
    private val itemsById = LinkedHashMap<Long, SmsItem>()
    private val cacheFile: File by lazy { File(context.filesDir, "sms_cache.json") }
    private var maxLoadedId: Long = 0L
    private var diskLoaded: Boolean = false

    private suspend fun ensureDiskCacheLoaded() {
        if (diskLoaded) return
        diskLoaded = true
        if (!cacheFile.exists()) return

        runCatching {
            val text = cacheFile.readText(Charsets.UTF_8)
            val root = JSONObject(text)
            val arr = root.optJSONArray("items") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optLong("id", -1L)
                if (id <= 0L) continue
                val categoryName = obj.optString("category", SmsCategory.PERSONAL.name)
                val category = runCatching { SmsCategory.valueOf(categoryName) }
                    .getOrDefault(SmsCategory.PERSONAL)
                val rawAmount = obj.opt("amount")
                val parsedAmount: Double? = when (rawAmount) {
                    is Number -> rawAmount.toDouble()
                    is String -> rawAmount.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
                    else -> null
                }
                val meta = ParsedSmsMeta(
                    category = category,
                    merchantOrSender = obj.optString("merchantOrSender").takeIf { it.isNotBlank() },
                    otpCode = obj.optString("otpCode").takeIf { it.isNotBlank() },
                    amount = parsedAmount
                )
                val item = SmsItem(
                    id = id,
                    threadId = obj.optLong("threadId", 0L),
                    sender = obj.optString("sender", ""),
                    body = obj.optString("body", ""),
                    timestamp = obj.optLong("timestamp", 0L),
                    isRead = obj.optBoolean("isRead", true),
                    isSentByUser = obj.optBoolean("isSentByUser", false),
                    meta = meta,
                    contactName = obj.optString("contactName").takeIf { it.isNotBlank() },
                    contactPhotoUri = obj.optString("contactPhotoUri").takeIf { it.isNotBlank() }
                )
                itemsById[id] = item
                if (id > maxLoadedId) maxLoadedId = id
            }
        }
    }

    private fun persistCacheToDisk() {
        runCatching {
            val arr = JSONArray()
            for (item in itemsById.values) {
                val obj = JSONObject().apply {
                    put("id", item.id)
                    put("threadId", item.threadId)
                    put("sender", item.sender)
                    put("body", item.body)
                    put("timestamp", item.timestamp)
                    put("isRead", item.isRead)
                    put("isSentByUser", item.isSentByUser)
                    put("category", item.meta.category.name)
                    put("merchantOrSender", item.meta.merchantOrSender ?: "")
                    put("otpCode", item.meta.otpCode ?: "")
                    put("amount", item.meta.amount ?: JSONObject.NULL)
                    put("contactName", item.contactName ?: "")
                    put("contactPhotoUri", item.contactPhotoUri ?: "")
                }
                arr.put(obj)
            }
            val root = JSONObject().apply {
                put("maxLoadedId", maxLoadedId)
                put("items", arr)
            }
            val tmpFile = File(context.filesDir, "sms_cache.json.tmp")
            tmpFile.writeText(root.toString(), Charsets.UTF_8)
            if (!tmpFile.renameTo(cacheFile)) {
                cacheFile.writeText(root.toString(), Charsets.UTF_8)
                tmpFile.delete()
            }
        }
    }

    private suspend fun refreshCachedContactsIfNeeded(hasContactsPermission: Boolean) {
        if (!hasContactsPermission || contactResolver == null || itemsById.isEmpty()) return
        val unresolvedSenders = itemsById.values
            .filter { it.contactName == null }
            .map { it.sender.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (unresolvedSenders.isEmpty()) return

        val resolvedMap = mutableMapOf<String, ResolvedContact>()
        for (sender in unresolvedSenders) {
            resolvedMap[sender] = contactResolver.resolveContact(sender)
        }

        var changed = false
        for ((id, item) in itemsById) {
            val resolved = resolvedMap[item.sender.trim()] ?: continue
            if (resolved.name != null || resolved.photoUri != null) {
                val updatedMeta = SmsClassifier.classify(
                    sender = item.sender,
                    body = item.body,
                    isKnownContact = resolved.name != null || item.meta.category == SmsCategory.PERSONAL
                )
                itemsById[id] = item.copy(
                    contactName = resolved.name ?: item.contactName,
                    contactPhotoUri = resolved.photoUri ?: item.contactPhotoUri,
                    meta = if (resolved.name != null && !item.isSentByUser) {
                        item.meta.copy(category = SmsCategory.PERSONAL)
                    } else {
                        updatedMeta
                    }
                )
                changed = true
            }
        }
        if (changed) {
            persistCacheToDisk()
        }
    }

    suspend fun getCachedMessages(): List<SmsItem> = withContext(Dispatchers.IO) {
        cacheMutex.withLock {
            ensureDiskCacheLoaded()
            itemsById.values.sortedByDescending { it.timestamp }
        }
    }

    suspend fun loadRecentSms(
        limit: Int? = null,
        hasContactsPermission: Boolean = false,
        forceFullReload: Boolean = false
    ): List<SmsItem> = withContext(Dispatchers.IO) {
        cacheMutex.withLock {
            ensureDiskCacheLoaded()

            if (forceFullReload) {
                itemsById.clear()
                maxLoadedId = 0L
            }

            if (itemsById.isNotEmpty() && limit == null && !forceFullReload) {
                val delta = querySms(
                    selection = "${Telephony.Sms._ID} > ?",
                    selectionArgs = arrayOf(maxLoadedId.toString()),
                    orderBy = "${Telephony.Sms.DATE} DESC",
                    hasContactsPermission = hasContactsPermission
                )
                if (delta.isNotEmpty()) {
                    for (item in delta) {
                        itemsById[item.id] = item
                        if (item.id > maxLoadedId) maxLoadedId = item.id
                    }
                    persistCacheToDisk()
                }
                refreshCachedContactsIfNeeded(hasContactsPermission)
                return@withContext itemsById.values.sortedByDescending { it.timestamp }
            }

            val orderBy = if (limit != null) {
                "${Telephony.Sms.DATE} DESC LIMIT$limit"
            } else {
                "${Telephony.Sms.DATE} DESC"
            }
            val loaded = querySms(
                selection = null,
                selectionArgs = null,
                orderBy = orderBy,
                hasContactsPermission = hasContactsPermission
            )
            for (item in loaded) {
                itemsById[item.id] = item
                if (item.id > maxLoadedId) maxLoadedId = item.id
            }
            if (loaded.isNotEmpty()) {
                persistCacheToDisk()
            }
            refreshCachedContactsIfNeeded(hasContactsPermission)
            itemsById.values.sortedByDescending { it.timestamp }
        }
    }

    suspend fun loadThreadMessages(
        threadId: Long,
        hasContactsPermission: Boolean = false
    ): List<SmsItem> = withContext(Dispatchers.IO) {
        querySms(
            selection = "${Telephony.Sms.THREAD_ID} = ?",
            selectionArgs = arrayOf(threadId.toString()),
            orderBy = "${Telephony.Sms.DATE} ASC",
            hasContactsPermission = hasContactsPermission
        )
    }

    suspend fun recordSentSms(recipient: String, body: String, threadId: Long? = null) =
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, recipient)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, System.currentTimeMillis())
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.SEEN, 1)
                if (threadId != null) {
                    put(Telephony.Sms.THREAD_ID, threadId)
                }
            }
            context.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, values)
        }

    suspend fun markThreadAsRead(threadId: Long) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
        }
        context.contentResolver.update(
            Telephony.Sms.CONTENT_URI,
            values,
            "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0",
            arrayOf(threadId.toString())
        )
        cacheMutex.withLock {
            ensureDiskCacheLoaded()
            var changed = false
            for ((id, item) in itemsById) {
                if (item.threadId == threadId && !item.isRead) {
                    itemsById[id] = item.copy(isRead = true)
                    changed = true
                }
            }
            if (changed) persistCacheToDisk()
        }
    }

    suspend fun markSenderAsRead(sender: String, threadId: Long? = null) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
        }
        if (threadId != null && threadId > 0L) {
            context.contentResolver.update(
                Telephony.Sms.CONTENT_URI,
                values,
                "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0",
                arrayOf(threadId.toString())
            )
            cacheMutex.withLock {
                ensureDiskCacheLoaded()
                var changed = false
                for ((id, item) in itemsById) {
                    if (item.threadId == threadId && !item.isRead) {
                        itemsById[id] = item.copy(isRead = true)
                        changed = true
                    }
                }
                if (changed) persistCacheToDisk()
            }
        } else {
            context.contentResolver.update(
                Telephony.Sms.CONTENT_URI,
                values,
                "${Telephony.Sms.ADDRESS} = ? AND ${Telephony.Sms.READ} = 0",
                arrayOf(sender)
            )
            cacheMutex.withLock {
                ensureDiskCacheLoaded()
                var changed = false
                for ((id, item) in itemsById) {
                    if (item.sender == sender && !item.isRead) {
                        itemsById[id] = item.copy(isRead = true)
                        changed = true
                    }
                }
                if (changed) persistCacheToDisk()
            }
        }
    }

    suspend fun markAllAsRead() = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
        }
        context.contentResolver.update(
            Telephony.Sms.CONTENT_URI,
            values,
            "${Telephony.Sms.READ} = 0",
            null
        )
        cacheMutex.withLock {
            ensureDiskCacheLoaded()
            var changed = false
            for ((id, item) in itemsById) {
                if (!item.isRead) {
                    itemsById[id] = item.copy(isRead = true)
                    changed = true
                }
            }
            if (changed) persistCacheToDisk()
        }
    }

    suspend fun deleteMessagesByIds(messageIds: Collection<Long>) = withContext(Dispatchers.IO) {
        if (messageIds.isEmpty()) return@withContext
        val placeholders = messageIds.joinToString(",") { "?" }
        val args = messageIds.map { it.toString() }.toTypedArray()
        context.contentResolver.delete(
            Telephony.Sms.CONTENT_URI,
            "${Telephony.Sms._ID} IN ($placeholders)",
            args
        )
        cacheMutex.withLock {
            ensureDiskCacheLoaded()
            var changed = false
            messageIds.forEach {
                if (itemsById.remove(it) != null) changed = true
            }
            if (changed) persistCacheToDisk()
        }
    }

    suspend fun deleteThread(threadId: Long) = withContext(Dispatchers.IO) {
        context.contentResolver.delete(
            Telephony.Sms.CONTENT_URI,
            "${Telephony.Sms.THREAD_ID} = ?",
            arrayOf(threadId.toString())
        )
        cacheMutex.withLock {
            ensureDiskCacheLoaded()
            val toRemove = itemsById.values.filter { it.threadId == threadId }.map { it.id }
            if (toRemove.isNotEmpty()) {
                toRemove.forEach { itemsById.remove(it) }
                persistCacheToDisk()
            }
        }
    }

    private suspend fun querySms(
        selection: String?,
        selectionArgs: Array<String>?,
        orderBy: String,
        hasContactsPermission: Boolean
    ): List<SmsItem> {
        data class RawSmsRow(
            val id: Long,
            val threadId: Long,
            val sender: String,
            val body: String,
            val timestamp: Long,
            val isRead: Boolean,
            val isSentByUser: Boolean
        )

        val rows = mutableListOf<RawSmsRow>()
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.READ,
            Telephony.Sms.TYPE
        )

        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            orderBy
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
            val threadIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.THREAD_ID)
            val addrIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val bodyIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val dateIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
            val readIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.READ)
            val typeIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.TYPE)

            while (cursor.moveToNext()) {
                val type = cursor.getInt(typeIdx)
                rows.add(
                    RawSmsRow(
                        id = cursor.getLong(idIdx),
                        threadId = cursor.getLong(threadIdx),
                        sender = cursor.getString(addrIdx).orEmpty(),
                        body = cursor.getString(bodyIdx).orEmpty(),
                        timestamp = cursor.getLong(dateIdx),
                        isRead = cursor.getInt(readIdx) == 1,
                        isSentByUser = type == Telephony.Sms.MESSAGE_TYPE_SENT ||
                                type == Telephony.Sms.MESSAGE_TYPE_OUTBOX ||
                                type == Telephony.Sms.MESSAGE_TYPE_QUEUED
                    )
                )
            }
        }

        if (rows.isEmpty()) return emptyList()

        val resolvedBySender = mutableMapOf<String, ResolvedContact>()
        if (hasContactsPermission && contactResolver != null) {
            val uniqueSenders = rows.map { it.sender.trim() }.filter { it.isNotEmpty() }.distinct()
            for (senderKey in uniqueSenders) {
                resolvedBySender[senderKey] = contactResolver.resolveContact(senderKey)
            }
        }

        return rows.map { row ->
            val resolved = resolvedBySender[row.sender.trim()]
            val meta = SmsClassifier.classify(
                sender = row.sender,
                body = row.body,
                isKnownContact = resolved?.name != null
            )
            SmsItem(
                id = row.id,
                threadId = row.threadId,
                sender = row.sender,
                body = row.body,
                timestamp = row.timestamp,
                isRead = row.isRead,
                isSentByUser = row.isSentByUser,
                meta = meta,
                contactName = resolved?.name,
                contactPhotoUri = resolved?.photoUri
            )
        }
    }
}
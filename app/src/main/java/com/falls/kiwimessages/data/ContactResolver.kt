package com.falls.kiwimessages.data

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ResolvedContact(
    val name: String?,
    val photoUri: String?
)

class ContactResolver(private val context: Context) {

    private val cache = HashMap<String, ResolvedContact>()

    fun clearCache() {
        cache.clear()
    }

    suspend fun resolveContact(phoneOrAddress: String): ResolvedContact = withContext(Dispatchers.IO) {
        val cleaned = phoneOrAddress.trim()
        if (cleaned.isEmpty()) return@withContext ResolvedContact(null, null)

        cache[cleaned]?.let { return@withContext it }

        var resolved = queryContact(cleaned)
        if (resolved.name == null) {
            val digits = cleaned.filter(Char::isDigit)
            if (digits.length > 10) {
                resolved = queryContact(digits.takeLast(10))
            }
        }
        cache[cleaned] = resolved
        resolved
    }

    suspend fun resolveName(phoneOrAddress: String): String? =
        resolveContact(phoneOrAddress).name

    private fun queryContact(address: String): ResolvedContact {
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(address)
        )
        val projection = arrayOf(
            ContactsContract.PhoneLookup.DISPLAY_NAME,
            ContactsContract.PhoneLookup.PHOTO_URI,
            ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI
        )

        return try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                    val photoIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.PHOTO_URI)
                    val thumbIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI)

                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    val photo = if (photoIdx >= 0) cursor.getString(photoIdx) else null
                    val thumb = if (thumbIdx >= 0) cursor.getString(thumbIdx) else null
                    ResolvedContact(
                        name = name?.takeIf { it.isNotBlank() },
                        photoUri = photo ?: thumb
                    )
                } else {
                    ResolvedContact(null, null)
                }
            } ?: ResolvedContact(null, null)
        } catch (_: SecurityException) {
            ResolvedContact(null, null)
        }
    }
}
package com.falls.kiwimessages.data

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import com.falls.kiwimessages.domain.ParsedSmsMeta
import com.falls.kiwimessages.domain.SmsCategory
import com.falls.kiwimessages.domain.SmsClassifier
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.DriveScopes
import com.google.api.services.drive.model.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class DriveBackupEntry(
    val id: String,
    val name: String,
    val createdTimeMillis: Long,
    val sizeBytes: Long
)

data class RestoredBackupPayload(
    val messages: List<SmsItem>,
    val darkThemeOverride: Boolean?,
    val exportedAtMillis: Long = 0L,
    val schemaVersion: Int = 1
)

class DriveBackupManager(private val context: Context) {

    companion object {
        const val MAX_BACKUPS = 5
        private const val TAG = "DriveBackupManager"
        private const val SCHEMA_VERSION = 2
        private const val BACKUP_PREFIX = "KiwiMessages_backup_"
        private const val BACKUP_SUFFIX = ".json"
        private const val GOOGLE_ACCOUNT_TYPE = "com.google"
        private val knownFileSizes = ConcurrentHashMap<String, Long>()
    }

    @Suppress("DEPRECATION")
    fun createChooseAccountIntent(selectedAccountName: String? = null): Intent {
        val selectedAccount = selectedAccountName
            ?.takeIf { it.isNotBlank() }
            ?.let { Account(it, GOOGLE_ACCOUNT_TYPE) }

        return AccountManager.newChooseAccountIntent(
            selectedAccount,
            null,
            arrayOf(GOOGLE_ACCOUNT_TYPE),
            null,
            null,
            null,
            null
        )
    }

    @Suppress("DEPRECATION")
    suspend fun fetchDriveAccessToken(
        accountName: String,
        consentLauncher: ActivityResultLauncher<Intent>
    ): String? = withContext(Dispatchers.IO) {
        val account = Account(accountName, GOOGLE_ACCOUNT_TYPE)
        val scope = "oauth2:${DriveScopes.DRIVE_APPDATA}"
        try {
            GoogleAuthUtil.getToken(context, account, scope)
        } catch (recoverable: UserRecoverableAuthException) {
            val intent = recoverable.intent
            if (intent != null) {
                withContext(Dispatchers.Main) {
                    consentLauncher.launch(intent)
                }
            }
            null
        } catch (authEx: GoogleAuthException) {
            throw IllegalStateException(authEx.message ?: "Google Drive auth failed", authEx)
        } catch (ioEx: IOException) {
            throw IllegalStateException(ioEx.message ?: "Network error during Drive auth", ioEx)
        }
    }

    private fun buildDriveService(accessToken: String): Drive {
        val httpTransport = NetHttpTransport()
        val jsonFactory = GsonFactory.getDefaultInstance()
        return Drive.Builder(httpTransport, jsonFactory) { request ->
            request.headers.authorization = "Bearer $accessToken"
        }
            .setApplicationName("KiwiMessages")
            .build()
    }

    private fun parseSizeFromBackupName(fileName: String): Long {
        val base = fileName.removeSuffix(BACKUP_SUFFIX)
        val lastUnderscore = base.lastIndexOf('_')
        if (lastUnderscore == -1) return 0L
        return base.substring(lastUnderscore + 1).toLongOrNull() ?: 0L
    }

    private fun File.toBackupEntry(fallbackSizeBytes: Long = 0L): DriveBackupEntry {
        val fileId = id.orEmpty()
        val fileName = name.orEmpty()
        val nameBytes = parseSizeFromBackupName(fileName)
        val cachedBytes = knownFileSizes[fileId] ?: 0L
        val apiBytes = size?.toLong() ?: 0L
        val resolvedSize = when {
            nameBytes > 0L -> nameBytes
            cachedBytes > 0L -> cachedBytes
            apiBytes > 0L -> apiBytes
            else -> fallbackSizeBytes
        }
        return DriveBackupEntry(
            id = fileId,
            name = fileName,
            createdTimeMillis = createdTime?.value ?: System.currentTimeMillis(),
            sizeBytes = resolvedSize
        )
    }

    private fun queryBackupFiles(drive: Drive, pageSize: Int): List<File> =
        drive.files().list()
            .setSpaces("appDataFolder")
            .setQ("name contains '$BACKUP_PREFIX' and trashed = false")
            .setOrderBy("createdTime desc")
            .setPageSize(pageSize)
            .setFields("files(id, name, createdTime, size)")
            .execute()
            .files
            .orEmpty()

    suspend fun listBackups(accessToken: String): List<DriveBackupEntry> = withContext(Dispatchers.IO) {
        val drive = buildDriveService(accessToken)
        queryBackupFiles(drive, pageSize = 20)
            .map { it.toBackupEntry() }
            .take(MAX_BACKUPS)
    }

    suspend fun createBackupAndPrune(
        accessToken: String,
        messages: List<SmsItem>,
        darkThemeOverride: Boolean?,
        onProgress: (String) -> Unit = {}
    ): List<DriveBackupEntry> = withContext(Dispatchers.IO) {
        val drive = buildDriveService(accessToken)
        onProgress("Preparing ${messages.size} messages...")
        val payloadJson = serializePayload(messages, darkThemeOverride)
        val jsonBytes = payloadJson.toByteArray(Charsets.UTF_8)
        val sizeLabel = formatBytes(jsonBytes.size.toLong())

        Log.d(
            TAG,
            "Creating backup: messages=${messages.size}, payloadBytes=${jsonBytes.size}"
        )

        onProgress("Uploading $sizeLabel (${messages.size} messages)...")
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "${BACKUP_PREFIX}${timestamp}_${jsonBytes.size}${BACKUP_SUFFIX}"

        val createdFile = uploadResumableToAppDataFolder(
            accessToken = accessToken,
            fileName = fileName,
            jsonBytes = jsonBytes
        )

        val createdId = createdFile.id.orEmpty()
        if (createdId.isNotBlank() && jsonBytes.isNotEmpty()) {
            knownFileSizes[createdId] = jsonBytes.size.toLong()
        }

        Log.d(
            TAG,
            "Uploaded backup id=$createdId, name=${createdFile.name}, localBytes=${jsonBytes.size}"
        )

        onProgress("Cleaning up old backups...")
        val queriedFiles = queryBackupFiles(drive, pageSize = 30)
        val mergedFiles = if (createdId.isNotBlank() && queriedFiles.none { it.id == createdId }) {
            listOf(createdFile) + queriedFiles
        } else {
            queriedFiles
        }

        mergedFiles.drop(MAX_BACKUPS).forEach { staleFile ->
            val staleId = staleFile.id
            if (!staleId.isNullOrBlank()) {
                knownFileSizes.remove(staleId)
                drive.files().delete(staleId).execute()
            }
        }

        mergedFiles.take(MAX_BACKUPS).map { file ->
            file.toBackupEntry(fallbackSizeBytes = jsonBytes.size.toLong())
        }
    }

    private fun uploadResumableToAppDataFolder(
        accessToken: String,
        fileName: String,
        jsonBytes: ByteArray
    ): File {
        val metadataBytes = JSONObject().apply {
            put("name", fileName)
            put("parents", JSONArray(listOf("appDataFolder")))
        }.toString().toByteArray(Charsets.UTF_8)

        val initUrl = URL(
            "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id,name,createdTime,size"
        )
        val initConn = (initUrl.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Content-Length", metadataBytes.size.toString())
            setRequestProperty("X-Upload-Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("X-Upload-Content-Length", jsonBytes.size.toString())
            connectTimeout = 15000
            readTimeout = 30000
        }

        val uploadSessionUri: String
        try {
            initConn.outputStream.use { out ->
                out.write(metadataBytes)
                out.flush()
            }
            val code = initConn.responseCode
            if (code !in 200..299) {
                val err = initConn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IOException("Drive upload init failed (HTTP $code): $err")
            }
            uploadSessionUri = initConn.getHeaderField("Location")
                ?: throw IOException("Drive upload missing Location header")
        } finally {
            initConn.disconnect()
        }

        val uploadConn = (URL(uploadSessionUri).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Content-Length", jsonBytes.size.toString())
            setFixedLengthStreamingMode(jsonBytes.size.toLong())
            connectTimeout = 15000
            readTimeout = 60000
        }

        try {
            uploadConn.outputStream.use { out ->
                out.write(jsonBytes)
                out.flush()
            }
            val code = uploadConn.responseCode
            val body = if (code in 200..299) {
                uploadConn.inputStream.bufferedReader().use { it.readText() }
            } else {
                val err = uploadConn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IOException("Drive upload failed (HTTP $code): $err")
            }
            val respJson = JSONObject(body)
            return File().apply {
                id = respJson.optString("id")
                name = respJson.optString("name", fileName)
            }
        } finally {
            uploadConn.disconnect()
        }
    }

    suspend fun downloadAndParseBackup(
        accessToken: String,
        fileId: String,
        onProgress: (String) -> Unit = {}
    ): RestoredBackupPayload = withContext(Dispatchers.IO) {
        val drive = buildDriveService(accessToken)
        onProgress("Downloading backup from Google Drive...")
        val output = ByteArrayOutputStream()
        drive.files().get(fileId).executeMediaAndDownloadTo(output)
        onProgress("Parsing backup messages...")
        val rawJson = output.toString(Charsets.UTF_8.name())
        deserializePayload(rawJson)
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }

    private fun serializePayload(
        messages: List<SmsItem>,
        darkThemeOverride: Boolean?
    ): String {
        val root = JSONObject()
        root.put("version", SCHEMA_VERSION)
        root.put("packageName", context.packageName)
        root.put("exportedAtMillis", System.currentTimeMillis())
        root.put("messageCount", messages.size)
        root.put(
            "darkThemeOverride",
            when (darkThemeOverride) {
                true -> "DARK"
                false -> "LIGHT"
                null -> "SYSTEM"
            }
        )

        val arr = JSONArray()
        for (item in messages) {
            val obj = JSONObject().apply {
                put("id", item.id)
                put("threadId", item.threadId)
                put("sender", item.sender)
                put("contactName", item.contactName ?: JSONObject.NULL)
                put("body", item.body)
                put("timestamp", item.timestamp)
                put("isRead", item.isRead)
                put("isSentByUser", item.isSentByUser)
                put("category", item.meta.category.name)
                put("otpCode", item.meta.otpCode ?: JSONObject.NULL)
                put("amount", item.meta.amount ?: JSONObject.NULL)
                put("isDebit", item.meta.isDebit ?: JSONObject.NULL)
                put("merchantOrSender", item.meta.merchantOrSender ?: JSONObject.NULL)
            }
            arr.put(obj)
        }
        root.put("messages", arr)
        return root.toString()
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (isNull(key) || !has(key)) return null
        val raw = opt(key) ?: return null
        val str = raw.toString()
        return str.ifEmpty { null }
    }

    private fun JSONObject.optNullableDouble(key: String): Double? {
        if (isNull(key) || !has(key)) return null
        val d = optDouble(key, Double.NaN)
        return d.takeIf { !it.isNaN() }
    }

    private fun JSONObject.optNullableBoolean(key: String): Boolean? {
        if (isNull(key) || !has(key)) return null
        return optBoolean(key)
    }

    private fun deserializePayload(rawJson: String): RestoredBackupPayload {
        val root = JSONObject(rawJson)
        val version = root.optInt("version", 1)
        val exportedAt = root.optLong("exportedAtMillis", 0L)

        val themeMode = root.optNullableString("darkThemeOverride") ?: "SYSTEM"
        val darkOverride: Boolean? = when (themeMode) {
            "DARK" -> true
            "LIGHT" -> false
            else -> null
        }

        val arr = root.optJSONArray("messages") ?: JSONArray()
        val restored = ArrayList<SmsItem>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val sender = obj.optNullableString("sender").orEmpty()
            val body = obj.optNullableString("body").orEmpty()
            val contact = obj.optNullableString("contactName")

            val categoryName = obj.optNullableString("category")
            val meta = if (categoryName != null) {
                val cat = runCatching {
                    SmsCategory.valueOf(categoryName)
                }.getOrDefault(SmsCategory.PERSONAL)
                ParsedSmsMeta(
                    category = cat,
                    otpCode = obj.optNullableString("otpCode"),
                    amount = obj.optNullableDouble("amount"),
                    isDebit = obj.optNullableBoolean("isDebit"),
                    merchantOrSender = obj.optNullableString("merchantOrSender")
                )
            } else {
                SmsClassifier.classify(
                    sender = sender,
                    body = body,
                    isKnownContact = contact != null
                )
            }

            restored.add(
                SmsItem(
                    id = obj.optLong("id", i.toLong()),
                    threadId = obj.optLong("threadId", 0L),
                    sender = sender,
                    body = body,
                    timestamp = obj.optLong("timestamp", 0L),
                    isRead = obj.optBoolean("isRead", true),
                    isSentByUser = obj.optBoolean("isSentByUser", false),
                    meta = meta,
                    contactName = contact
                )
            )
        }

        return RestoredBackupPayload(
            messages = restored,
            darkThemeOverride = darkOverride,
            exportedAtMillis = exportedAt,
            schemaVersion = version
        )
    }
}

package com.falls.kiwimessages

import android.Manifest
import android.accounts.AccountManager
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.provider.Telephony
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.falls.kiwimessages.data.AppPrefs
import com.falls.kiwimessages.data.ContactResolver
import com.falls.kiwimessages.data.DriveBackupEntry
import com.falls.kiwimessages.data.DriveBackupManager
import com.falls.kiwimessages.data.SmsContentObserver
import com.falls.kiwimessages.data.SmsItem
import com.falls.kiwimessages.data.SmsRepository
import com.falls.kiwimessages.ui.ChatSwipeAction
import com.falls.kiwimessages.ui.ConversationSummary
import com.falls.kiwimessages.ui.InboxScreen
import com.falls.kiwimessages.ui.MessageRulesPrefs
import com.falls.kiwimessages.ui.NewMessageScreen
import com.falls.kiwimessages.ui.ScheduleSendRequest
import com.falls.kiwimessages.ui.SettingsDialog
import com.falls.kiwimessages.ui.ThreadScreen
import com.falls.kiwimessages.ui.extractOtpCode
import com.falls.kiwimessages.ui.isPromotionalMessage
import com.falls.kiwimessages.util.NotificationHelper
import com.falls.kiwimessages.util.SmsSender
import com.falls.kiwimessages.util.isDefaultSmsApp
import com.falls.kiwimessages.util.rememberDefaultSmsLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private fun getCurrentVersionName(context: Context): String {
    return try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        info.versionName ?: "0.1.0"
    } catch (_: Exception) {
        "0.1.0"
    }
}

private data class GitHubReleaseInfo(
    val tagName: String,
    val changelog: String,
    val apkDownloadUrl: String
)

private class MessagesOtaUpdater(
    private val context: Context,
    private val owner: String = "falls-git",
    private val repo: String = "kiwimessages"
) {
    suspend fun checkForUpdate(currentVersionName: String): GitHubReleaseInfo? =
        withContext(Dispatchers.IO) {
            val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", context.packageName)
                connectTimeout = 8000
                readTimeout = 8000
            }
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val remoteVersion = json.optString("tag_name", "").removePrefix("v").trim()
                val localVersion = currentVersionName.removePrefix("v").trim()
                if (remoteVersion.isEmpty() || !isNewerVersion(remoteVersion, localVersion)) {
                    return@withContext null
                }
                val changelog = json.optString("body", "Update available.")
                val assets = json.optJSONArray("assets") ?: return@withContext null
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "")
                        break
                    }
                }
                if (apkUrl.isNullOrBlank()) null else GitHubReleaseInfo(remoteVersion, changelog, apkUrl)
            } catch (_: Exception) {
                null
            } finally {
                conn.disconnect()
            }
        }

    suspend fun downloadAndInstall(apkUrl: String): String? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            withContext(Dispatchers.Main) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
            return@withContext "Allow install from unknown sources, then try again"
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, "update.apk")
        val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", context.packageName)
            connectTimeout = 10000
            readTimeout = 15000
        }

        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                return@withContext "Download failed (HTTP ${conn.responseCode})"
            }
            conn.inputStream.use { input ->
                apkFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            withContext(Dispatchers.Main) {
                context.startActivity(installIntent)
            }
            null
        } catch (e: Exception) {
            e.message ?: "Failed to download update"
        } finally {
            conn.disconnect()
        }
    }

    private fun isNewerVersion(remote: String, local: String): Boolean {
        val rParts = remote.split(".").map { it.toIntOrNull() ?: 0 }
        val lParts = local.split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationHelper.clearAllNotifications(this)

        setContent {
            var folderRules by remember { mutableStateOf(MessageRulesPrefs.loadRules(this)) }
            var otpRetention by remember { mutableStateOf(MessageRulesPrefs.getOtpRetention(this)) }
            var promoRetention by remember { mutableStateOf(MessageRulesPrefs.getPromoRetention(this)) }
            var swipeLeftAction by remember { mutableStateOf(MessageRulesPrefs.getSwipeLeftAction(this)) }
            var swipeRightAction by remember { mutableStateOf(MessageRulesPrefs.getSwipeRightAction(this)) }
            val systemDark = isSystemInDarkTheme()
            val appPrefs = remember { AppPrefs(this) }
            val drivePrefs = remember {
                getSharedPreferences("kiwi_drive_backup_prefs", Context.MODE_PRIVATE)
            }
            var selectedGoogleAccount by remember {
                mutableStateOf(drivePrefs.getString("selected_google_account", null))
            }
            var darkThemeOverride by remember { mutableStateOf<Boolean?>(null) }
            val effectiveDarkTheme = darkThemeOverride ?: systemDark
            var accentOption by remember { mutableStateOf(appPrefs.getAccentOption()) }
            var defaultFilterKey by remember { mutableStateOf(appPrefs.getDefaultFilterKey()) }
            var filterOrderKeys by remember { mutableStateOf(appPrefs.getFilterOrder()) }
            var showSettingsDialog by remember { mutableStateOf(false) }

            val colorScheme = if (effectiveDarkTheme) darkColorScheme() else lightColorScheme()

            MaterialTheme(colorScheme = colorScheme) {
                LaunchedEffect(colorScheme.background) {
                    window.decorView.setBackgroundColor(colorScheme.background.toArgb())
                }
                val scope = rememberCoroutineScope()
                val snackbarHostState = remember { SnackbarHostState() }
                val lifecycleOwner = LocalLifecycleOwner.current
                val contactResolver = remember { ContactResolver(this) }
                val repository = remember { SmsRepository(this, contactResolver) }
                val driveBackupManager = remember { DriveBackupManager(this) }
                val otaUpdater = remember {
                    MessagesOtaUpdater(this, owner = "falls-git", repo = "messages")
                }

                var pendingUpdate by remember { mutableStateOf<GitHubReleaseInfo?>(null) }
                var isInstallingUpdate by remember { mutableStateOf(false) }

                var hasReadSms by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.READ_SMS
                        ) == PackageManager.PERMISSION_GRANTED
                    )
                }
                var hasReadContacts by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.READ_CONTACTS
                        ) == PackageManager.PERMISSION_GRANTED
                    )
                }
                var isDefaultSms by remember { mutableStateOf(isDefaultSmsApp(this)) }
                var messages by remember { mutableStateOf<List<SmsItem>>(emptyList()) }
                var activeThreadItem by remember { mutableStateOf<SmsItem?>(null) }
                var threadMessages by remember { mutableStateOf<List<SmsItem>>(emptyList()) }
                var pendingSend by remember { mutableStateOf<Pair<List<String>, String>?>(null) }
                var showNewMessageScreen by remember { mutableStateOf(false) }
                val inboxListState = rememberLazyListState()

                var starredIds by remember { mutableStateOf(setOf<Long>()) }
                var pinnedMessageIds by remember { mutableStateOf(setOf<Long>()) }
                var pinnedThreadIds by remember { mutableStateOf(setOf<Long>()) }
                var archivedThreadIds by remember { mutableStateOf(setOf<Long>()) }
                var mutedSenders by remember { mutableStateOf(setOf<String>()) }
                var blockedSenders by remember { mutableStateOf(setOf<String>()) }

                var backups by remember { mutableStateOf<List<DriveBackupEntry>>(emptyList()) }
                var isBackupBusy by remember { mutableStateOf(false) }
                var backupStatusMessage by remember { mutableStateOf<String?>(null) }
                var pendingDriveAction by remember { mutableStateOf<(() -> Unit)?>(null) }
                var pendingAccountAction by remember { mutableStateOf<((String) -> Unit)?>(null) }

                val accountPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) { res ->
                    val chosenEmail = res.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
                    val action = pendingAccountAction
                    pendingAccountAction = null
                    if (res.resultCode == Activity.RESULT_OK && !chosenEmail.isNullOrBlank()) {
                        selectedGoogleAccount = chosenEmail
                        drivePrefs.edit().putString("selected_google_account", chosenEmail).apply()
                        action?.invoke(chosenEmail)
                    } else {
                        isBackupBusy = false
                        backupStatusMessage = "Google account selection cancelled"
                    }
                }

                val authConsentLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) { res ->
                    if (res.resultCode == Activity.RESULT_OK) {
                        pendingDriveAction?.invoke()
                    } else {
                        isBackupBusy = false
                        backupStatusMessage = "Google Drive permission not granted"
                    }
                    pendingDriveAction = null
                }

                fun togglePinThreadWithLimit(threadId: Long) {
                    if (threadId in pinnedThreadIds) {
                        pinnedThreadIds = pinnedThreadIds - threadId
                    } else if (pinnedThreadIds.size >= 5) {
                        Toast.makeText(
                            this@MainActivity,
                            "You can pin up to 5 chats",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        pinnedThreadIds = pinnedThreadIds + threadId
                    }
                }

                fun runWithDriveAuth(
                    forceChooseAccount: Boolean = false,
                    onAuthorized: suspend (accountEmail: String, token: String) -> Unit
                ) {
                    isBackupBusy = true

                    val startTokenFlow: (String) -> Unit = { accountEmail ->
                        backupStatusMessage = "Authorizing $accountEmail..."
                        pendingDriveAction = {
                            runWithDriveAuth(forceChooseAccount = false, onAuthorized = onAuthorized)
                        }
                        scope.launch {
                            try {
                                val token = driveBackupManager.fetchDriveAccessToken(
                                    accountName = accountEmail,
                                    consentLauncher = authConsentLauncher
                                )
                                if (token != null) {
                                    pendingDriveAction = null
                                    onAuthorized(accountEmail, token)
                                }
                            } catch (e: Exception) {
                                pendingDriveAction = null
                                isBackupBusy = false
                                backupStatusMessage = e.message ?: "Google Drive error"
                            }
                        }
                    }

                    val existingAccount = selectedGoogleAccount?.takeIf { it.isNotBlank() }
                    if (forceChooseAccount || existingAccount == null) {
                        backupStatusMessage = "Select a Google account..."
                        pendingAccountAction = startTokenFlow
                        accountPickerLauncher.launch(
                            driveBackupManager.createChooseAccountIntent(existingAccount)
                        )
                    } else {
                        startTokenFlow(existingAccount)
                    }
                }

                fun refreshAll(forceFullReload: Boolean = false) {
                    if (!hasReadSms) return
                    scope.launch {
                        if (!forceFullReload) {
                            val cached = repository.getCachedMessages()
                            if (cached.isNotEmpty()) {
                                messages = cached
                            }
                        }

                        val updated = repository.loadRecentSms(
                            limit = null,
                            hasContactsPermission = hasReadContacts,
                            forceFullReload = forceFullReload
                        )
                        messages = updated
                        activeThreadItem?.let { current ->
                            threadMessages = repository.loadThreadMessages(
                                threadId = current.threadId,
                                hasContactsPermission = hasReadContacts
                            )
                        }
                    }
                }

                suspend fun insertRestoredMessages(
                    restoredMessages: List<SmsItem>,
                    existingMessages: List<SmsItem>,
                    onProgress: (String) -> Unit
                ): Int = withContext(Dispatchers.IO) {
                    val existingKeys = existingMessages
                        .map { "${it.sender.trim()}|${it.timestamp}|${it.body}" }
                        .toHashSet()

                    var insertedCount = 0
                    val total = restoredMessages.size
                    restoredMessages.forEachIndexed { index, item ->
                        if (index % 200 == 0) {
                            withContext(Dispatchers.Main) {
                                onProgress("Restoring messages ($index / $total)...")
                            }
                        }
                        if (item.sender.isBlank() && item.body.isBlank()) return@forEachIndexed
                        val key = "${item.sender.trim()}|${item.timestamp}|${item.body}"
                        if (key in existingKeys) return@forEachIndexed

                        val values = ContentValues().apply {
                            put(Telephony.Sms.ADDRESS, item.sender)
                            put(Telephony.Sms.BODY, item.body)
                            put(Telephony.Sms.DATE, item.timestamp)
                            put(Telephony.Sms.READ, if (item.isRead) 1 else 0)
                            put(Telephony.Sms.SEEN, 1)
                            put(
                                Telephony.Sms.TYPE,
                                if (item.isSentByUser) {
                                    Telephony.Sms.MESSAGE_TYPE_SENT
                                } else {
                                    Telephony.Sms.MESSAGE_TYPE_INBOX
                                }
                            )
                        }
                        val uri = contentResolver.insert(Telephony.Sms.CONTENT_URI, values)
                        if (uri != null) {
                            existingKeys.add(key)
                            insertedCount++
                        }
                    }
                    insertedCount
                }

                fun loadBackupsList(forceChooseAccount: Boolean = false) {
                    runWithDriveAuth(forceChooseAccount = forceChooseAccount) { accountEmail, token ->
                        backupStatusMessage = "Loading backups for $accountEmail..."
                        backups = driveBackupManager.listBackups(token)
                        isBackupBusy = false
                        backupStatusMessage = if (backups.isEmpty()) {
                            "No backups found on $accountEmail"
                        } else {
                            "$accountEmail • Showing last ${backups.size} backups"
                        }
                    }
                }

                fun performBackupNow() {
                    runWithDriveAuth(forceChooseAccount = selectedGoogleAccount.isNullOrBlank()) { accountEmail, token ->
                        backupStatusMessage = "Reading all messages on device..."
                        val allMessages = if (hasReadSms) {
                            repository.loadRecentSms(
                                limit = null,
                                hasContactsPermission = hasReadContacts,
                                forceFullReload = true
                            ).ifEmpty { messages }
                        } else {
                            messages
                        }

                        backups = driveBackupManager.createBackupAndPrune(
                            accessToken = token,
                            messages = allMessages,
                            darkThemeOverride = darkThemeOverride,
                            onProgress = { stepMsg ->
                                scope.launch(Dispatchers.Main) {
                                    backupStatusMessage = stepMsg
                                }
                            }
                        )
                        val latestSizeLabel = backups.firstOrNull()?.sizeBytes?.let { bytes ->
                            when {
                                bytes < 1024L -> "$bytes B"
                                bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
                                else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
                            }
                        }.orEmpty()
                        isBackupBusy = false
                        backupStatusMessage =
                            "Backed up ${allMessages.size} messages ($latestSizeLabel) to $accountEmail"
                    }
                }

                fun performRestoreBackup(entry: DriveBackupEntry) {
                    runWithDriveAuth(forceChooseAccount = selectedGoogleAccount.isNullOrBlank()) { accountEmail, token ->
                        val restored = driveBackupManager.downloadAndParseBackup(
                            accessToken = token,
                            fileId = entry.id,
                            onProgress = { stepMsg ->
                                scope.launch(Dispatchers.Main) {
                                    backupStatusMessage = stepMsg
                                }
                            }
                        )
                        darkThemeOverride = restored.darkThemeOverride

                        if (!isDefaultSms) {
                            messages = restored.messages
                            isBackupBusy = false
                            backupStatusMessage =
                                "Loaded ${restored.messages.size} messages in view (set as default SMS app to write to device)"
                            return@runWithDriveAuth
                        }

                        backupStatusMessage = "Checking existing device messages..."
                        val currentAll = if (hasReadSms) {
                            repository.loadRecentSms(
                                limit = null,
                                hasContactsPermission = hasReadContacts,
                                forceFullReload = true
                            )
                        } else {
                            messages
                        }

                        val inserted = insertRestoredMessages(
                            restoredMessages = restored.messages,
                            existingMessages = currentAll,
                            onProgress = { stepMsg ->
                                backupStatusMessage = stepMsg
                            }
                        )
                        if (hasReadSms) {
                            refreshAll(forceFullReload = true)
                        } else {
                            messages = restored.messages
                        }
                        isBackupBusy = false
                        backupStatusMessage =
                            "Restored $inserted new messages (${restored.messages.size} total in backup) from $accountEmail"
                    }
                }

                fun deleteThreadsWithUndo(targets: List<ConversationSummary>) {
                    if (targets.isEmpty()) return
                    val targetIds = targets.map { it.threadId }.toSet()
                    val backupItems = messages.filter { it.threadId in targetIds }
                    val label = if (targets.size == 1) {
                        "chat with ${targets.first().title}"
                    } else {
                        "${targets.size} chats"
                    }
                    scope.launch {
                        targetIds.forEach { repository.deleteThread(it) }
                        pinnedThreadIds = pinnedThreadIds - targetIds
                        refreshAll()

                        snackbarHostState.currentSnackbarData?.dismiss()
                        val result = snackbarHostState.showSnackbar(
                            message = "Deleted $label",
                            actionLabel = "Undo",
                            duration = SnackbarDuration.Short
                        )
                        if (result == SnackbarResult.ActionPerformed && backupItems.isNotEmpty()) {
                            withContext(Dispatchers.IO) {
                                for (item in backupItems) {
                                    val values = ContentValues().apply {
                                        put(Telephony.Sms.ADDRESS, item.sender)
                                        put(Telephony.Sms.BODY, item.body)
                                        put(Telephony.Sms.DATE, item.timestamp)
                                        put(Telephony.Sms.READ, if (item.isRead) 1 else 0)
                                        put(Telephony.Sms.SEEN, 1)
                                        put(
                                            Telephony.Sms.TYPE,
                                            if (item.isSentByUser) {
                                                Telephony.Sms.MESSAGE_TYPE_SENT
                                            } else {
                                                Telephony.Sms.MESSAGE_TYPE_INBOX
                                            }
                                        )
                                    }
                                    contentResolver.insert(Telephony.Sms.CONTENT_URI, values)
                                }
                            }
                            refreshAll()
                        }
                    }
                }

                fun dispatchSms(
                    recipient: String,
                    body: String,
                    threadId: Long?,
                    openCreatedThread: Boolean = false
                ) {
                    SmsSender.sendSms(this, recipient, body)
                        .onSuccess {
                            scope.launch {
                                repository.recordSentSms(recipient, body, threadId)
                                val updated = repository.loadRecentSms(
                                    hasContactsPermission = hasReadContacts
                                )
                                messages = updated
                                if (openCreatedThread) {
                                    showNewMessageScreen = false
                                    val matchingThreadMsg = updated.firstOrNull {
                                        it.sender.filter(Char::isDigit) == recipient.filter(Char::isDigit) ||
                                                it.sender.equals(recipient, ignoreCase = true)
                                    }
                                    if (matchingThreadMsg != null) {
                                        repository.markThreadAsRead(matchingThreadMsg.threadId)
                                        threadMessages = emptyList()
                                        activeThreadItem = matchingThreadMsg
                                        threadMessages = repository.loadThreadMessages(
                                            threadId = matchingThreadMsg.threadId,
                                            hasContactsPermission = hasReadContacts
                                        )
                                        messages = repository.loadRecentSms(
                                            hasContactsPermission = hasReadContacts
                                        )
                                    }
                                } else {
                                    activeThreadItem?.let { current ->
                                        threadMessages = repository.loadThreadMessages(
                                            threadId = current.threadId,
                                            hasContactsPermission = hasReadContacts
                                        )
                                    }
                                }
                            }
                        }
                        .onFailure { err ->
                            Toast.makeText(
                                this,
                                err.message ?: "Failed to send SMS",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                }

                fun runScheduleOrBatch(
                    recipient: String,
                    threadId: Long,
                    request: ScheduleSendRequest
                ) {
                    scope.launch {
                        val waitMs = request.scheduledAtMillis?.let { target ->
                            (target - System.currentTimeMillis()).coerceAtLeast(0L)
                        } ?: 0L

                        if (waitMs > 0L) {
                            Toast.makeText(
                                this@MainActivity,
                                "Scheduled ${request.messages.size} message(s)",
                                Toast.LENGTH_SHORT
                            ).show()
                            delay(waitMs)
                        }

                        request.messages.take(10).forEachIndexed { idx, msgText ->
                            if (idx > 0 && request.delaySeconds > 0) {
                                delay(request.delaySeconds * 1000L)
                            }
                            SmsSender.sendSms(this@MainActivity, recipient, msgText)
                                .onSuccess {
                                    repository.recordSentSms(recipient, msgText, threadId)
                                    refreshAll()
                                }
                                .onFailure { err ->
                                    Toast.makeText(
                                        this@MainActivity,
                                        err.message ?: "Failed to send SMS",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                        }
                    }
                }

                BackHandler(enabled = activeThreadItem != null || showNewMessageScreen) {
                    when {
                        activeThreadItem != null -> {
                            threadMessages = emptyList()
                            activeThreadItem = null
                        }
                        showNewMessageScreen -> showNewMessageScreen = false
                    }
                }

                val notificationPermLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { }

                val readContactsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasReadContacts = granted
                    contactResolver.clearCache()
                    if (granted && hasReadSms) {
                        refreshAll()
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val hasNotif = ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!hasNotif) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }

                val readSmsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasReadSms = granted
                    if (granted) {
                        refreshAll()
                        if (!hasReadContacts) {
                            readContactsLauncher.launch(Manifest.permission.READ_CONTACTS)
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val hasNotif = ContextCompat.checkSelfPermission(
                                this,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!hasNotif) {
                                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    } else {
                        Toast.makeText(
                            this,
                            "Grant SMS permission to view messages",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                val sendSmsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    val pending = pendingSend
                    val openNew = showNewMessageScreen
                    pendingSend = null
                    if (granted && pending != null) {
                        pending.first.forEach { recipient ->
                            dispatchSms(
                                recipient = recipient,
                                body = pending.second,
                                threadId = activeThreadItem?.threadId,
                                openCreatedThread = openNew && pending.first.size == 1
                            )
                        }
                    } else if (!granted) {
                        Toast.makeText(this, "SEND_SMS permission denied", Toast.LENGTH_SHORT).show()
                    }
                }

                val requestDefaultSms = rememberDefaultSmsLauncher { granted ->
                    isDefaultSms = granted
                    hasReadSms = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.READ_SMS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasReadSms) {
                        refreshAll()
                    } else {
                        readSmsLauncher.launch(Manifest.permission.READ_SMS)
                    }
                }

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            NotificationHelper.clearAllNotifications(this@MainActivity)
                            hasReadSms = ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                Manifest.permission.READ_SMS
                            ) == PackageManager.PERMISSION_GRANTED
                            hasReadContacts = ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                Manifest.permission.READ_CONTACTS
                            ) == PackageManager.PERMISSION_GRANTED
                            isDefaultSms = isDefaultSmsApp(this@MainActivity)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                LaunchedEffect(hasReadSms, hasReadContacts) {
                    if (hasReadSms) {
                        contactResolver.clearCache()
                        refreshAll()
                    }
                }

                LaunchedEffect(Unit) {
                    pendingUpdate = otaUpdater.checkForUpdate(getCurrentVersionName(this@MainActivity))
                    if (!hasReadSms) {
                        readSmsLauncher.launch(Manifest.permission.READ_SMS)
                    } else if (!hasReadContacts) {
                        readContactsLauncher.launch(Manifest.permission.READ_CONTACTS)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val hasNotif = ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!hasNotif) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }

                LaunchedEffect(otpRetention, messages.size) {
                    val maxAge = otpRetention.durationMillis ?: return@LaunchedEffect
                    val cutoff = System.currentTimeMillis() - maxAge
                    val expiredOtpIds = messages
                        .filter { !it.isSentByUser && it.timestamp < cutoff && extractOtpCode(it.body) != null }
                        .map { it.id }
                        .toSet()
                    if (expiredOtpIds.isNotEmpty()) {
                        repository.deleteMessagesByIds(expiredOtpIds)
                        refreshAll()
                    }
                }

                LaunchedEffect(promoRetention, messages.size) {
                    val maxAge = promoRetention.durationMillis ?: return@LaunchedEffect
                    val cutoff = System.currentTimeMillis() - maxAge
                    val expiredPromoIds = messages
                        .filter { !it.isSentByUser && it.timestamp < cutoff && isPromotionalMessage(it.body) }
                        .map { it.id }
                        .toSet()
                    if (expiredPromoIds.isNotEmpty()) {
                        repository.deleteMessagesByIds(expiredPromoIds)
                        refreshAll()
                    }
                }

                DisposableEffect(hasReadSms) {
                    if (!hasReadSms) return@DisposableEffect onDispose {}
                    val observer = SmsContentObserver(this@MainActivity) {
                        refreshAll()
                    }
                    observer.register()
                    onDispose {
                        observer.unregister()
                    }
                }

                pendingUpdate?.let { release ->
                    AlertDialog(
                        onDismissRequest = { if (!isInstallingUpdate) pendingUpdate = null },
                        title = { Text("Update ${release.tagName} available") },
                        text = { Text(release.changelog) },
                        confirmButton = {
                            TextButton(
                                enabled = !isInstallingUpdate,
                                onClick = {
                                    isInstallingUpdate = true
                                    scope.launch {
                                        val err = otaUpdater.downloadAndInstall(release.apkDownloadUrl)
                                        isInstallingUpdate = false
                                        if (err != null) {
                                            Toast.makeText(
                                                this@MainActivity,
                                                err,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        } else {
                                            pendingUpdate = null
                                        }
                                    }
                                }
                            ) {
                                Text(if (isInstallingUpdate) "Downloading..." else "Install")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                enabled = !isInstallingUpdate,
                                onClick = { pendingUpdate = null }
                            ) {
                                Text("Later")
                            }
                        }
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colorScheme.background)
                ) {
                    val isThreadOpen = activeThreadItem != null
                    val threadJumpScale by animateFloatAsState(
                        targetValue = if (isThreadOpen || showNewMessageScreen) 1f else 0.94f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        ),
                        label = "ThreadJumpScale"
                    )
                    val threadJumpAlpha by animateFloatAsState(
                        targetValue = if (isThreadOpen || showNewMessageScreen) 1f else 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "ThreadJumpAlpha"
                    )

                    InboxScreen(
                        messages = messages,
                        isDefaultSms = isDefaultSms,
                        accentColor = accentOption.color,
                        initialFilterKey = defaultFilterKey,
                        filterOrderKeys = filterOrderKeys,
                        onReorderFilters = { updatedOrder ->
                            filterOrderKeys = updatedOrder
                            appPrefs.setFilterOrder(updatedOrder)
                        },
                        folderRules = folderRules,
                        swipeLeftAction = swipeLeftAction,
                        swipeRightAction = swipeRightAction,
                        pinnedThreadIds = pinnedThreadIds,
                        archivedThreadIds = archivedThreadIds,
                        mutedSenders = mutedSenders,
                        blockedSenders = blockedSenders,
                        listState = inboxListState,
                        onRequestDefaultSms = requestDefaultSms,
                        onComposeClick = { showNewMessageScreen = true },
                        onSettingsClick = { showSettingsDialog = true },
                        onOpenThread = { item ->
                            val instantCachedThread = messages
                                .filter { it.threadId == item.threadId }
                                .sortedBy { it.timestamp }
                            threadMessages = instantCachedThread
                            activeThreadItem = item
                            scope.launch {
                                repository.markThreadAsRead(item.threadId)
                                threadMessages = repository.loadThreadMessages(
                                    threadId = item.threadId,
                                    hasContactsPermission = hasReadContacts
                                )
                                messages = repository.loadRecentSms(
                                    hasContactsPermission = hasReadContacts
                                )
                            }
                        },
                        onMarkAllRead = {
                            scope.launch {
                                repository.markAllAsRead()
                                refreshAll()
                            }
                        },
                        onRefreshClick = { refreshAll() },
                        onMarkConversationsRead = { convos ->
                            scope.launch {
                                convos.forEach { repository.markThreadAsRead(it.threadId) }
                                refreshAll()
                            }
                        },
                        onTogglePinConversation = { convo ->
                            togglePinThreadWithLimit(convo.threadId)
                        },
                        onArchiveConversations = { convos ->
                            val ids = convos.map { it.threadId }.toSet()
                            archivedThreadIds = archivedThreadIds + ids
                            pinnedThreadIds = pinnedThreadIds - ids
                        },
                        onUnarchiveThread = { threadId ->
                            archivedThreadIds = archivedThreadIds - threadId
                        },
                        onBlockSenders = { convos ->
                            val senders = convos.map { it.latestMessage.sender }.toSet()
                            val ids = convos.map { it.threadId }.toSet()
                            blockedSenders = blockedSenders + senders
                            pinnedThreadIds = pinnedThreadIds - ids
                        },
                        onUnblockSender = { sender ->
                            blockedSenders = blockedSenders - sender
                        },
                        onMuteSenders = { convos ->
                            val senders = convos.map { it.latestMessage.sender }.toSet()
                            val allMuted = senders.all { it in mutedSenders }
                            mutedSenders = if (allMuted) mutedSenders - senders else mutedSenders + senders
                        },
                        onDeleteConversations = { convos ->
                            deleteThreadsWithUndo(convos)
                        }
                    )

                    val selectedThread = activeThreadItem
                    if (selectedThread != null) {
                        val threadId = selectedThread.threadId
                        val sender = selectedThread.sender
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colorScheme.background)
                                .graphicsLayer {
                                    scaleX = threadJumpScale
                                    scaleY = threadJumpScale
                                    alpha = threadJumpAlpha
                                }
                        ) {
                            ThreadScreen(
                                recipient = sender,
                                displayName = selectedThread.contactName ?: sender,
                                contactPhotoUri = selectedThread.contactPhotoUri,
                                accentColor = accentOption.color,
                                messages = threadMessages,
                                starredIds = starredIds,
                                pinnedMessageIds = pinnedMessageIds,
                                isPinned = threadId in pinnedThreadIds,
                                isMuted = sender in mutedSenders,
                                onBack = {
                                    threadMessages = emptyList()
                                    activeThreadItem = null
                                },
                                onSendMessage = { text ->
                                    val hasSendPermission = ContextCompat.checkSelfPermission(
                                        this@MainActivity,
                                        Manifest.permission.SEND_SMS
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasSendPermission) {
                                        dispatchSms(
                                            recipient = sender,
                                            body = text,
                                            threadId = threadId
                                        )
                                    } else {
                                        pendingSend = listOf(sender) to text
                                        sendSmsLauncher.launch(Manifest.permission.SEND_SMS)
                                    }
                                },
                                onScheduleOrBatchSend = { request ->
                                    val hasSendPermission = ContextCompat.checkSelfPermission(
                                        this@MainActivity,
                                        Manifest.permission.SEND_SMS
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasSendPermission) {
                                        runScheduleOrBatch(sender, threadId, request)
                                    } else {
                                        pendingSend = listOf(sender) to request.messages.firstOrNull().orEmpty()
                                        sendSmsLauncher.launch(Manifest.permission.SEND_SMS)
                                    }
                                },
                                onDeleteMessages = { toDelete ->
                                    val ids = toDelete.map { it.id }.toSet()
                                    scope.launch {
                                        repository.deleteMessagesByIds(ids)
                                        starredIds = starredIds - ids
                                        pinnedMessageIds = pinnedMessageIds - ids
                                        refreshAll()
                                    }
                                },
                                onToggleStarMessages = { toStar ->
                                    val ids = toStar.map { it.id }.toSet()
                                    val allAlreadyStarred = ids.all { it in starredIds }
                                    starredIds = if (allAlreadyStarred) {
                                        starredIds - ids
                                    } else {
                                        starredIds + ids
                                    }
                                },
                                onTogglePinMessages = { toPin ->
                                    val ids = toPin.map { it.id }.toSet()
                                    val allAlreadyPinned = ids.all { it in pinnedMessageIds }
                                    pinnedMessageIds = if (allAlreadyPinned) {
                                        pinnedMessageIds - ids
                                    } else {
                                        pinnedMessageIds + ids
                                    }
                                },
                                onTogglePinChat = {
                                    togglePinThreadWithLimit(threadId)
                                },
                                onBlockChat = {
                                    blockedSenders = blockedSenders + sender
                                    pinnedThreadIds = pinnedThreadIds - threadId
                                    threadMessages = emptyList()
                                    activeThreadItem = null
                                },
                                onArchiveChat = {
                                    archivedThreadIds = archivedThreadIds + threadId
                                    pinnedThreadIds = pinnedThreadIds - threadId
                                    threadMessages = emptyList()
                                    activeThreadItem = null
                                },
                                onToggleMuteChat = {
                                    mutedSenders = if (sender in mutedSenders) {
                                        mutedSenders - sender
                                    } else {
                                        mutedSenders + sender
                                    }
                                }
                            )
                        }
                    } else if (showNewMessageScreen) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colorScheme.background)
                                .graphicsLayer {
                                    scaleX = threadJumpScale
                                    scaleY = threadJumpScale
                                    alpha = threadJumpAlpha
                                }
                        ) {
                            NewMessageScreen(
                                hasContactsPermission = hasReadContacts,
                                accentColor = accentOption.color,
                                onBack = { showNewMessageScreen = false },
                                onSendNewMessage = { recipients, body ->
                                    val hasSendPermission = ContextCompat.checkSelfPermission(
                                        this@MainActivity,
                                        Manifest.permission.SEND_SMS
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasSendPermission) {
                                        recipients.forEach { recipient ->
                                            dispatchSms(
                                                recipient = recipient,
                                                body = body,
                                                threadId = null,
                                                openCreatedThread = recipients.size == 1
                                            )
                                        }
                                    } else {
                                        pendingSend = recipients to body
                                        sendSmsLauncher.launch(Manifest.permission.SEND_SMS)
                                    }
                                }
                            )
                        }
                    }

                    if (showSettingsDialog) {
                        SettingsDialog(
                            isDarkTheme = effectiveDarkTheme,
                            isDefaultSms = isDefaultSms,
                            accentOption = accentOption,
                            defaultFilterKey = defaultFilterKey,
                            filterOrderKeys = filterOrderKeys,
                            folderRules = folderRules,
                            otpRetention = otpRetention,
                            promoRetention = promoRetention,
                            swipeLeftAction = swipeLeftAction,
                            swipeRightAction = swipeRightAction,
                            onRequestDefaultSms = requestDefaultSms,
                            onToggleDarkTheme = { enabled -> darkThemeOverride = enabled },
                            onSelectAccent = { chosen ->
                                accentOption = chosen
                                appPrefs.setAccentOption(chosen)
                            },
                            onSelectDefaultFilter = { filterKey ->
                                defaultFilterKey = filterKey
                                appPrefs.setDefaultFilterKey(filterKey)
                            },
                            onReorderFilters = { updatedOrder ->
                                filterOrderKeys = updatedOrder
                                appPrefs.setFilterOrder(updatedOrder)
                            },
                            onUpdateFolderRules = { updatedRules ->
                                folderRules = updatedRules
                                MessageRulesPrefs.saveRules(this@MainActivity, updatedRules)
                            },
                            onSelectOtpRetention = { chosen ->
                                otpRetention = chosen
                                MessageRulesPrefs.setOtpRetention(this@MainActivity, chosen)
                            },
                            onSelectPromoRetention = { chosen ->
                                promoRetention = chosen
                                MessageRulesPrefs.setPromoRetention(this@MainActivity, chosen)
                            },
                            onSelectSwipeLeftAction = { chosen ->
                                swipeLeftAction = chosen
                                MessageRulesPrefs.setSwipeLeftAction(this@MainActivity, chosen)
                            },
                            onSelectSwipeRightAction = { chosen ->
                                swipeRightAction = chosen
                                MessageRulesPrefs.setSwipeRightAction(this@MainActivity, chosen)
                            },
                            backups = backups,
                            isBackupBusy = isBackupBusy,
                            backupStatusMessage = backupStatusMessage,
                            onBackupNowClick = { performBackupNow() },
                            onRefreshBackupsClick = { loadBackupsList(forceChooseAccount = true) },
                            onOpenBackupSection = {
                                if (!selectedGoogleAccount.isNullOrBlank()) {
                                    loadBackupsList(forceChooseAccount = false)
                                }
                            },
                            onRestoreBackupClick = { entry -> performRestoreBackup(entry) },
                            onDismiss = { showSettingsDialog = false }
                        )
                    }

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 84.dp)
                    )
                }
            }
        }
    }
}
package com.falls.kiwimessages.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.falls.kiwimessages.MainActivity
import com.falls.kiwimessages.data.ContactResolver
import com.falls.kiwimessages.domain.ParsedSmsMeta
import com.falls.kiwimessages.receiver.NotificationActionReceiver
import com.falls.kiwimessages.ui.extractOtpCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object NotificationHelper {
    const val CHANNEL_ID = "incoming_sms_channel"
    const val ACTION_COPY_OTP = "com.falls.kiwimessages.ACTION_COPY_OTP"
    const val EXTRA_OTP_CODE = "extra_otp_code"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Incoming SMS",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for incoming SMS messages and OTPs"
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun clearAllNotifications(context: Context) {
        val manager = context.applicationContext.getSystemService(NotificationManager::class.java)
        manager?.cancelAll()
    }

    fun showSmsNotification(
        context: Context,
        sender: String,
        body: String,
        parsed: ParsedSmsMeta,
        threadId: Long? = null
    ) {
        ensureChannel(context)
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val notifId = (System.currentTimeMillis() and 0x7FFFFFFF).toInt()

        CoroutineScope(Dispatchers.IO).launch {
            val hasContactsPerm = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED
            val resolved = if (hasContactsPerm) {
                ContactResolver(appContext).resolveContact(sender)
            } else {
                null
            }
            val title = resolved?.name ?: parsed.merchantOrSender ?: sender
            val largeIconBitmap = resolved?.photoUri?.let { uriStr ->
                runCatching {
                    appContext.contentResolver.openInputStream(Uri.parse(uriStr))?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }.getOrNull()
            }

            val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentPendingIntent = PendingIntent.getActivity(
                appContext,
                notifId,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val remoteInput = RemoteInput.Builder(NotificationActionReceiver.KEY_REPLY_TEXT)
                .setLabel("Type a reply...")
                .build()

            val replyIntent = Intent(appContext, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_REPLY
                putExtra(NotificationActionReceiver.EXTRA_SENDER, sender)
                putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
                if (threadId != null) {
                    putExtra(NotificationActionReceiver.EXTRA_THREAD_ID, threadId)
                }
            }
            val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val replyPendingIntent = PendingIntent.getBroadcast(
                appContext,
                notifId + 2,
                replyIntent,
                replyFlags
            )
            val replyAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_send,
                "Reply",
                replyPendingIntent
            ).addRemoteInput(remoteInput).build()

            val deleteIntent = Intent(appContext, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_DELETE
                putExtra(NotificationActionReceiver.EXTRA_SENDER, sender)
                putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
                if (threadId != null) {
                    putExtra(NotificationActionReceiver.EXTRA_THREAD_ID, threadId)
                }
            }
            val deletePendingIntent = PendingIntent.getBroadcast(
                appContext,
                notifId + 3,
                deleteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val otp = parsed.otpCode?.takeIf { it.isNotBlank() } ?: extractOtpCode(body)

            val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle(title)
                .setContentText(
                    if (otp != null) "OTP: $otp —$body" else body
                )
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(contentPendingIntent)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .addAction(replyAction)

            if (!otp.isNullOrBlank()) {
                val copyIntent = Intent(appContext, OtpCopyReceiver::class.java).apply {
                    action = ACTION_COPY_OTP
                    putExtra(EXTRA_OTP_CODE, otp)
                    putExtra(EXTRA_NOTIFICATION_ID, notifId)
                }
                val copyPendingIntent = PendingIntent.getBroadcast(
                    appContext,
                    notifId + 1,
                    copyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(
                    android.R.drawable.ic_menu_save,
                    "Copy OTP · $otp",
                    copyPendingIntent
                )
            }

            builder.addAction(android.R.drawable.ic_menu_delete, "Delete", deletePendingIntent)

            if (largeIconBitmap != null) {
                builder.setLargeIcon(largeIconBitmap)
            }

            manager.notify(notifId, builder.build())
        }
    }
}

class OtpCopyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != NotificationHelper.ACTION_COPY_OTP) return
        val otp = intent.getStringExtra(NotificationHelper.EXTRA_OTP_CODE) ?: return
        val notifId = intent.getIntExtra(NotificationHelper.EXTRA_NOTIFICATION_ID, -1)

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("OTP", otp))

        if (notifId != -1) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.cancel(notifId)
        }
    }
}
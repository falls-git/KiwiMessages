package com.falls.kiwimessages.receiver

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.widget.Toast
import androidx.core.app.RemoteInput
import com.falls.kiwimessages.data.SmsRepository
import com.falls.kiwimessages.util.SmsSender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_REPLY = "com.falls.kiwimessages.ACTION_NOTIFICATION_REPLY"
        const val ACTION_DELETE = "com.falls.kiwimessages.ACTION_NOTIFICATION_DELETE"
        const val EXTRA_SENDER = "extra_sender"
        const val EXTRA_THREAD_ID = "extra_thread_id"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
        const val KEY_REPLY_TEXT = "key_reply_text"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val sender = intent.getStringExtra(EXTRA_SENDER) ?: return
        val threadId = intent.getLongExtra(EXTRA_THREAD_ID, -1L).takeIf { it > 0L }
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, sender.hashCode())
        val appContext = context.applicationContext
        val notificationManager =
            appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        when (intent.action) {
            ACTION_DELETE -> {
                notificationManager.cancel(notifId)
            }

            ACTION_REPLY -> {
                val replyText = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(KEY_REPLY_TEXT)
                    ?.toString()
                    ?.trim()
                    .orEmpty()

                if (replyText.isEmpty()) return

                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        SmsSender.sendSms(appContext, sender, replyText).onSuccess {
                            val values = ContentValues().apply {
                                put(Telephony.Sms.ADDRESS, sender)
                                put(Telephony.Sms.BODY, replyText)
                                put(Telephony.Sms.DATE, System.currentTimeMillis())
                                put(Telephony.Sms.READ, 1)
                                put(Telephony.Sms.SEEN, 1)
                                if (threadId != null) {
                                    put(Telephony.Sms.THREAD_ID, threadId)
                                }
                            }
                            appContext.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, values)
                            SmsRepository(appContext).markSenderAsRead(sender, threadId)
                            notificationManager.cancel(notifId)
                        }.onFailure { err ->
                            launch(Dispatchers.Main) {
                                Toast.makeText(
                                    appContext,
                                    err.message ?: "Reply failed",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
package com.falls.kiwimessages.util

import android.content.Context
import android.telephony.SmsManager

object SmsSender {
    fun sendSms(context: Context, phoneNumber: String, message: String): Result<Unit> {
        val cleanNumber = phoneNumber.trim()
        val cleanBody = message.trim()
        if (cleanNumber.isEmpty() || cleanBody.isEmpty()) {
            return Result.failure(IllegalArgumentException("Recipient and message cannot be empty"))
        }

        return runCatching {
            val smsManager = context.getSystemService(SmsManager::class.java)
                ?: error("SmsManager unavailable")
            val parts = smsManager.divideMessage(cleanBody)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(cleanNumber, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(cleanNumber, null, cleanBody, null, null)
            }
        }
    }
}
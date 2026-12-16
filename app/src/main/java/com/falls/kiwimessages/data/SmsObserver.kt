package com.falls.kiwimessages.data

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Telephony

class SmsContentObserver(
    private val context: Context,
    private val debounceMs: Long = 250L,
    private val onSmsChanged: () -> Unit
) : ContentObserver(Handler(Looper.getMainLooper())) {

    private val handler = Handler(Looper.getMainLooper())
    private val pendingRefresh = Runnable { onSmsChanged() }
    private var isRegistered = false

    fun register() {
        if (isRegistered) return
        context.contentResolver.registerContentObserver(
            Telephony.Sms.CONTENT_URI,
            true,
            this
        )
        isRegistered = true
    }

    fun unregister() {
        if (!isRegistered) return
        handler.removeCallbacks(pendingRefresh)
        context.contentResolver.unregisterContentObserver(this)
        isRegistered = false
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        handler.removeCallbacks(pendingRefresh)
        handler.postDelayed(pendingRefresh, debounceMs)
    }
}
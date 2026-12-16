package com.falls.kiwimessages.data

import android.content.Context
import androidx.compose.ui.graphics.Color

enum class AccentOption(val key: String, val label: String, val colorHex: Long) {
    GREEN("green", "Green", 0xFF16A34A),
    RED("red", "Coral Red", 0xFFFF4949),
    BLUE("blue", "Blue", 0xFF2563EB),
    AMBER("amber", "Amber", 0xFFD97706),
    PURPLE("purple", "Purple", 0xFF7C3AED),
    SLATE("slate", "Slate", 0xFF334155);

    val color: Color get() = Color(colorHex)

    companion object {
        fun fromKey(key: String?): AccentOption =
            entries.firstOrNull { it.key == key } ?: GREEN
    }
}

class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("mymessages_prefs", Context.MODE_PRIVATE)

    fun getAccentOption(): AccentOption =
        AccentOption.fromKey(prefs.getString(KEY_ACCENT, AccentOption.GREEN.key))

    fun setAccentOption(option: AccentOption) {
        prefs.edit().putString(KEY_ACCENT, option.key).apply()
    }

    fun getDefaultFilterKey(): String =
        prefs.getString(KEY_DEFAULT_FILTER, "ALL") ?: "ALL"

    fun setDefaultFilterKey(filterKey: String) {
        prefs.edit().putString(KEY_DEFAULT_FILTER, filterKey).apply()
    }

    fun getFilterOrder(): List<String> {
        val raw = prefs.getString(KEY_FILTER_ORDER, null) ?: return defaultOrder
        val parsed = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val missing = defaultOrder.filter { it !in parsed }
        return (parsed + missing).filter { it in defaultOrder }
    }

    fun setFilterOrder(order: List<String>) {
        prefs.edit().putString(KEY_FILTER_ORDER, order.joinToString(",")).apply()
    }

    companion object {
        private const val KEY_ACCENT = "accent_option"
        private const val KEY_DEFAULT_FILTER = "default_filter_key"
        private const val KEY_FILTER_ORDER = "filter_order"

        val defaultOrder = listOf("ALL", "UNREAD", "PERSONAL", "TRANSACTIONS", "OTP", "PROMOS")
    }
}
package com.falls.kiwimessages.ui

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SmsFolderRule(
    val id: String,
    val keyword: String,
    val folderName: String
)

enum class OtpRetention(val key: String, val label: String, val durationMillis: Long?) {
    OFF("OFF", "Off", null),
    HOURS_24("24H", "24 hours", 24L * 60L * 60L * 1000L),
    DAYS_7("7D", "7 days", 7L * 24L * 60L * 60L * 1000L),
    DAYS_30("30D", "1 month", 30L * 24L * 60L * 60L * 1000L);

    companion object {
        fun fromKey(key: String?): OtpRetention =
            entries.firstOrNull { it.key == key } ?: OFF
    }
}

enum class ChatSwipeAction(val key: String, val label: String) {
    DELETE("DELETE", "Delete chat"),
    ARCHIVE("ARCHIVE", "Archive chat"),
    MARK_READ("MARK_READ", "Mark as read"),
    TAB_CHANGE("TAB_CHANGE", "Switch tab"),
    NONE("NONE", "Do nothing");

    companion object {
        fun fromKey(key: String?, fallback: ChatSwipeAction): ChatSwipeAction =
            entries.firstOrNull { it.key == key } ?: fallback
    }
}

object MessageRulesPrefs {
    private const val PREFS_NAME = "falls_messages_rules_prefs"
    private const val KEY_RULES = "folder_rules_json"
    private const val KEY_OTP_RETENTION = "otp_retention_key"
    private const val KEY_PROMO_RETENTION = "promo_retention_key"
    private const val KEY_SWIPE_LEFT_ACTION = "swipe_left_action"
    private const val KEY_SWIPE_RIGHT_ACTION = "swipe_right_action"

    fun loadRules(context: Context): List<SmsFolderRule> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_RULES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val keyword = obj.optString("keyword", "").trim()
                    val folder = obj.optString("folderName", "").trim()
                    if (keyword.isNotEmpty() && folder.isNotEmpty()) {
                        add(
                            SmsFolderRule(
                                id = obj.optString("id", "${keyword}_${folder}_$i"),
                                keyword = keyword,
                                folderName = folder
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveRules(context: Context, rules: List<SmsFolderRule>) {
        val arr = JSONArray()
        rules.forEach { rule ->
            arr.put(
                JSONObject().apply {
                    put("id", rule.id)
                    put("keyword", rule.keyword)
                    put("folderName", rule.folderName)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RULES, arr.toString())
            .apply()
    }

    fun getOtpRetention(context: Context): OtpRetention {
        val key = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_OTP_RETENTION, OtpRetention.OFF.key)
        return OtpRetention.fromKey(key)
    }

    fun setOtpRetention(context: Context, retention: OtpRetention) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_OTP_RETENTION, retention.key)
            .apply()
    }

    fun getPromoRetention(context: Context): OtpRetention {
        val key = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PROMO_RETENTION, OtpRetention.OFF.key)
        return OtpRetention.fromKey(key)
    }

    fun setPromoRetention(context: Context, retention: OtpRetention) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PROMO_RETENTION, retention.key)
            .apply()
    }

    // Default: Swipe Left -> Archive
    fun getSwipeLeftAction(context: Context): ChatSwipeAction {
        val key = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SWIPE_LEFT_ACTION, ChatSwipeAction.ARCHIVE.key)
        return ChatSwipeAction.fromKey(key, ChatSwipeAction.ARCHIVE)
    }

    fun setSwipeLeftAction(context: Context, action: ChatSwipeAction) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SWIPE_LEFT_ACTION, action.key)
            .apply()
    }

    // Default: Swipe Right -> Delete
    fun getSwipeRightAction(context: Context): ChatSwipeAction {
        val key = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SWIPE_RIGHT_ACTION, ChatSwipeAction.DELETE.key)
        return ChatSwipeAction.fromKey(key, ChatSwipeAction.DELETE)
    }

    fun setSwipeRightAction(context: Context, action: ChatSwipeAction) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SWIPE_RIGHT_ACTION, action.key)
            .apply()
    }
}

private val otpKeywordRegex = Regex(
    pattern = """(otp|one[\s-]?time[\s-]?(password|code|pin)|auto[\s-]?verify|verification[\s-]?code|verify[\s-]?code|security[\s-]?code|login[\s-]?code|auth[\s-]?code|2fa|passcode|pin|code)""",
    option = RegexOption.IGNORE_CASE
)
private val otpCodeRegex = Regex(pattern = """(?<!\d)\d{4,8}(?!\d)""")

private val promoKeywordRegex = Regex(
    pattern = """\b(offer|sale|discount|cashback|coupon|promo|deal|voucher|flat\s*\d+%?|save\s*(rs\.?|inr|₹)?\s*\d+|unsubscribe|opt[\s-]?out|limited\s+time)\b""",
    option = RegexOption.IGNORE_CASE
)

fun extractOtpCode(body: String): String? {
    val matches = otpCodeRegex.findAll(body).map { it.value }.toList()
    if (matches.isEmpty()) return null

    if (otpKeywordRegex.containsMatchIn(body)) {
        return matches.firstOrNull { it.length == 6 } ?: matches.firstOrNull()
    }
    return null
}

fun isPromotionalMessage(body: String): Boolean {
    if (extractOtpCode(body) != null) return false
    return promoKeywordRegex.containsMatchIn(body)
}

fun matchingCustomFolder(body: String, sender: String, rules: List<SmsFolderRule>): String? {
    for (rule in rules) {
        val kw = rule.keyword.trim()
        if (kw.isNotEmpty() &&
            (body.contains(kw, ignoreCase = true) || sender.contains(kw, ignoreCase = true))
        ) {
            return rule.folderName.trim()
        }
    }
    return null
}
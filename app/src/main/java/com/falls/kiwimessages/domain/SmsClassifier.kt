package com.falls.kiwimessages.domain

enum class SmsCategory {
    PERSONAL,
    TRANSACTION,
    PROMOTION,
    OTP
}

data class ParsedSmsMeta(
    val category: SmsCategory,
    val otpCode: String? = null,
    val amount: Double? = null,
    val isDebit: Boolean? = null,
    val merchantOrSender: String? = null
)

object SmsClassifier {
    private val otpRegex = Regex(
        """(?i)\b(?:otp|code|verification|pin|password)\b[^0-9]{0,20}(\d{4,8})\b|\b(\d{4,8})\b[^a-zA-Z0-9]{0,20}\b(?:is your otp|otp|verification code)\b"""
    )
    private val amountRegex = Regex("""(?i)(?:rs\.?|inr|₹)\s*([0-9,]+(?:\.[0-9]{1,2})?)""")
    private val debitKeywords = listOf("debited", "spent", "paid", "sent", "withdrawn", "purchase", "dr")
    private val creditKeywords = listOf("credited", "received", "deposited", "refund", "cr")
    private val promoKeywords = listOf(
        "offer", "discount", "sale", "cashback", "win", "free", "apply now", "loan", "pre-approved"
    )

    fun classify(sender: String, body: String, isKnownContact: Boolean): ParsedSmsMeta {
        val cleanSender = sender.trim()
        val isPhoneNumber = cleanSender.matches(Regex("""^\+?[0-9]{10,13}$"""))
        if (isKnownContact || isPhoneNumber) {
            return ParsedSmsMeta(category = SmsCategory.PERSONAL)
        }

        if (cleanSender.endsWith("-P", ignoreCase = true)) {
            return ParsedSmsMeta(category = SmsCategory.PROMOTION)
        }

        val otpMatch = otpRegex.find(body)
        val otp = otpMatch?.groups?.get(1)?.value ?: otpMatch?.groups?.get(2)?.value
        if (otp != null) {
            return ParsedSmsMeta(category = SmsCategory.OTP, otpCode = otp)
        }

        val lowerBody = body.lowercase()
        val amountMatch = amountRegex.find(body)
        val amount = amountMatch?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()

        val hasDebit = debitKeywords.any { lowerBody.contains(it) }
        val hasCredit = creditKeywords.any { lowerBody.contains(it) }

        if (amount != null && (hasDebit || hasCredit)) {
            return ParsedSmsMeta(
                category = SmsCategory.TRANSACTION,
                amount = amount,
                isDebit = hasDebit && !hasCredit,
                merchantOrSender = extractSenderHeader(cleanSender)
            )
        }

        if (promoKeywords.any { lowerBody.contains(it) }) {
            return ParsedSmsMeta(category = SmsCategory.PROMOTION)
        }

        return ParsedSmsMeta(category = SmsCategory.TRANSACTION)
    }

    private fun extractSenderHeader(header: String): String {
        return header.substringAfter("-").substringBeforeLast("-")
    }
}
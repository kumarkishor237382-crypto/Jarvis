package com.jarvis.assistant.tools

/**
 * Code-enforced safety checks for blocked apps, sensitive fields/Luhn card numbers, and risky labels.
 */
object BlockedApps {

    private val BLOCKED_KEYWORDS = listOf(
        "bank",
        "banking",
        "wallet",
        "payment",
        "paypal",
        "paytm",
        "phonepe",
        "gpay",
        "tez",
        "venmo",
        "cashapp",
        "zelle",
        "stripe",
        "bhim",
        "upi",
        "credential",
        "authenticator",
        "totp",
        "authy",
        "1password",
        "bitwarden",
        "lastpass",
        "dashlane",
        "keepass",
        "password",
        "passcode",
        "binance",
        "coinbase",
        "metamask",
        "robinhood",
        "zerodha",
        "groww"
    )

    private val BLOCKED_PACKAGES = setOf(
        "com.google.android.apps.walletnfcrel",
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.paypal.android.p2pmobile",
        "com.venmo",
        "com.squareup.cash",
        "com.google.android.apps.authenticator2",
        "com.authy.authy",
        "com.azure.authenticator",
        "com.agilebits.onepassword",
        "com.x8bit.bitwarden",
        "com.lastpass.lpandroid",
        "com.dashlane",
        "keepass2android.keepass2android"
    )

    private val SENSITIVE_FIELD_HINTS = listOf(
        "password",
        "passcode",
        "pin",
        "cvv",
        "cvc",
        "security code",
        "card number",
        "credit card",
        "debit card",
        "ssn",
        "aadhaar",
        "otp"
    )

    private val RISKY_TAP_LABELS = listOf(
        "confirm payment",
        "place order",
        "checkout",
        "purchase",
        "transfer",
        "send money",
        "publish",
        "unsend",
        "delete",
        "remove",
        "send",
        "post",
        "pay",
        "buy",
        "order",
        "book"
    )

    private val SENSITIVE_NOTIFICATION_HINTS = listOf(
        "otp",
        "one-time password",
        "one time password",
        "verification code",
        "security code",
        "login code",
        "auth code",
        "cvv",
        "pin is",
        "debited",
        "credited",
        "upi",
        "bank",
        "a/c",
        "acct"
    )

    fun isBlockedAppOrPackage(packageName: String?, appName: String? = null): Boolean {
        val pkg = packageName?.lowercase().orEmpty()
        val app = appName?.lowercase().orEmpty()
        if (pkg in BLOCKED_PACKAGES) return true
        return BLOCKED_KEYWORDS.any { kw -> pkg.contains(kw) || app.contains(kw) }
    }

    fun isSensitiveTextInput(isPasswordNode: Boolean, nodeLabel: String, textToType: String): Boolean {
        if (isPasswordNode) return true
        val lowerLabel = nodeLabel.lowercase()
        if (SENSITIVE_FIELD_HINTS.any { lowerLabel.contains(it) }) return true
        return containsLuhnCardNumber(textToType)
    }

    fun isRiskyTapLabel(label: String): Boolean {
        val normalized = label.lowercase().trim()
        if (normalized.isEmpty() || normalized == "(no label)") return false
        return RISKY_TAP_LABELS.any { risky ->
            Regex("""\b${Regex.escape(risky)}\b""").containsMatchIn(normalized)
        }
    }

    fun isSensitiveNotification(packageName: String?, appName: String?, title: String, text: String): Boolean {
        if (isBlockedAppOrPackage(packageName, appName)) return true
        val combined = "$title $text".lowercase()
        if (SENSITIVE_NOTIFICATION_HINTS.any { combined.contains(it) }) return true
        return containsLuhnCardNumber(combined)
    }

    private fun containsLuhnCardNumber(input: String): Boolean {
        val candidates = Regex("""[\d\s-]{13,25}""").findAll(input)
        for (match in candidates) {
            val digits = match.value.filter { it.isDigit() }
            if (digits.length in 13..19 && passesLuhn(digits)) {
                return true
            }
        }
        return false
    }

    private fun passesLuhn(digits: String): Boolean {
        var sum = 0
        var alternate = false
        for (i in digits.length - 1 downTo 0) {
            var n = digits[i] - '0'
            if (alternate) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            alternate = !alternate
        }
        return sum % 10 == 0
    }
}

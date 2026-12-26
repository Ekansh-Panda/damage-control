package com.example.core

object SafetyPolicy {

    val DEFAULT_SENSITIVE_PATTERNS: List<String> = listOf(
        "bank",
        "pay",
        "wallet",
        "dialer",
        "messaging",
        "telecom",
        "com.android.mms",
        "com.android.phone",
        "com.google.android.apps.messaging",
        "com.google.android.dialer",
    )

    fun matchSensitivePattern(packageName: String, patterns: Collection<String>): String? {
        if (packageName.isBlank()) return null
        val normalizedPkg = packageName.lowercase()
        return patterns.firstOrNull { raw ->
            val pattern = raw.trim().lowercase()
            pattern.isNotEmpty() && normalizedPkg.contains(pattern)
        }
    }

    fun normalizePattern(raw: String): String? {
        val cleaned = raw.trim().lowercase()
        return cleaned.takeIf { it.length >= 2 }
    }
}

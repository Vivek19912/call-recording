package com.baba.callvault.system.storage

/**
 * Click-to-dial phone validation — mirrors
 * `src/lib/dial/validation.ts` in WhatsApp Max.
 *
 * Rules: preserve a valid international `+` prefix, restore the
 * E.164 `+` for unambiguous Indian forms (see [formatForDial]),
 * never invent a country code otherwise; reject empty /
 * placeholder / malformed values. Pure — unit tested without Android.
 */
object DialPhoneValidation {

    private val PLACEHOLDERS = setOf(
        "n/a", "na", "nil", "null", "undefined", "none",
        "-", "--", "---", "test", "unknown", "tbd"
    )

    /**
     * Exactly `91` + a valid 10-digit Indian mobile (national part
     * starts 6–9 per DoT mobile-series allocation). Landline, service
     * and short-code ranges are deliberately excluded: only an
     * unambiguous Indian mobile may gain a `+`.
     */
    private val INDIAN_MOBILE_WITH_CC = Regex("^91[6-9]\\d{9}$")

    /**
     * Indian domestic trunk `0` + a valid 10-digit Indian mobile.
     * Scoped to the India country context (this fleet dials Indian
     * CRM numbers): a bare trunk-0 number is otherwise ambiguous.
     * Numbers already carrying any country code never reach here —
     * they pass through untouched.
     */
    private val INDIAN_MOBILE_WITH_TRUNK = Regex("^0[6-9]\\d{9}$")

    /**
     * Dial-ready form of a CRM number: the exact string placed after
     * `tel:` in the ACTION_DIAL intent.
     *
     * - Separators (spaces, dashes, dots, parens, slashes), trunk
     *   extensions (`x123`/`ext`) and `;`-suffixes are stripped.
     * - An explicit leading `+` is authoritative and preserved
     *   (`+91 …` stays `+91…`; stray extra plus signs collapse).
     * - `919876543210` (91 + valid Indian mobile, no `+`) → `+919876543210`.
     * - `09876543210` (Indian trunk + valid mobile) → `+919876543210`.
     * - Everything else keeps its digits unchanged: a 10-digit local
     *   (`9876543210`), a foreign number with country code
     *   (`447911123456`), and any ambiguous shape are never rewritten
     *   — no country code is ever invented for them.
     */
    fun formatForDial(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var value = raw.trim()
        value = Regex("""\s*(ext\.?|x)\d+\s*$""", RegexOption.IGNORE_CASE)
            .replace(value, "").trim()
        value = value.split(";").firstOrNull()?.trim().orEmpty()
        val hasPlus = value.startsWith("+")
        val digits = value.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        if (hasPlus) return "+$digits"
        if (INDIAN_MOBILE_WITH_CC.matches(digits)) return "+$digits"
        if (INDIAN_MOBILE_WITH_TRUNK.matches(digits)) return "+91${digits.drop(1)}"
        return digits
    }

    /**
     * Canonical stored/dial form. Historically digits-only (or
     * `+`-preserving); now also restores the E.164 `+` for the
     * unambiguous Indian forms above, so the row the phone fetches
     * and the `tel:` URI agree. Idempotent: formatting twice never
     * adds a second prefix.
     */
    fun normalize(raw: String?): String = formatForDial(raw)

    fun isPlaceholder(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return true
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return true
        if (PLACEHOLDERS.contains(trimmed.lowercase())) return true
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return true
        if (digits.all { it == digits[0] }) return true
        if ((digits.startsWith("12345") || digits.startsWith("01234")) && digits.length <= 10) return true
        return false
    }

    fun isDialable(raw: String?): Boolean {
        if (isPlaceholder(raw)) return false
        val digits = formatForDial(raw).filter { it.isDigit() }
        if (digits.length < 7 || digits.length > 15) return false
        if (!digits.first().isDigit() || digits.first() == '0') return false
        return true
    }

    /** `tel:` URI for ACTION_DIAL, or null when not dialable. */
    fun toTelUri(raw: String?): String? {
        if (!isDialable(raw)) return null
        return "tel:${formatForDial(raw)}"
    }
}

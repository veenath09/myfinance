package lk.myfinance.domain

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

enum class Currency { LKR, USD }

/**
 * All amounts are stored as Long minor units (cents). LKR is the home currency;
 * USD values are converted using a user-set rate (LKR per 1 USD).
 */
object Money {
    private val grouping = DecimalFormat("#,##0", DecimalFormatSymbols(Locale.US))

    fun convert(minor: Long, from: Currency, to: Currency, lkrPerUsd: Double): Long {
        if (from == to) return minor
        require(lkrPerUsd > 0) { "Exchange rate must be positive" }
        return when (from) {
            Currency.USD -> (minor * lkrPerUsd).roundToLong()
            Currency.LKR -> (minor / lkrPerUsd).roundToLong()
        }
    }

    /** "LKR 1,350", "LKR 1,350.50", "$12.40", "−LKR 200". */
    fun format(minor: Long, currency: Currency, showSign: Boolean = false): String {
        val sign = when {
            minor < 0 -> "−"
            showSign && minor > 0 -> "+"
            else -> ""
        }
        return sign + symbol(currency) + number(abs(minor), currency)
    }

    fun symbol(currency: Currency): String = when (currency) {
        Currency.LKR -> "LKR "
        Currency.USD -> "$"
    }

    /** Number part only: LKR drops ".00", USD always shows two decimals. */
    fun number(minor: Long, currency: Currency): String {
        val a = abs(minor)
        val major = grouping.format(a / 100)
        val cents = a % 100
        return when {
            currency == Currency.USD -> "$major.${cents.toString().padStart(2, '0')}"
            cents == 0L -> major
            else -> "$major.${cents.toString().padStart(2, '0')}"
        }
    }

    /** Parses user or SMS text such as "1,350.5" into minor units. Returns null when invalid. */
    fun parseMajor(text: String): Long? {
        val cleaned = text.trim().replace(",", "").replace(" ", "")
        if (cleaned.isEmpty()) return null
        if (!Regex("""\d+(\.\d{0,2})?""").matches(cleaned)) return null
        val parts = cleaned.split('.')
        val major = parts[0].toLongOrNull() ?: return null
        val centsText = parts.getOrNull(1).orEmpty().padEnd(2, '0').take(2)
        val cents = if (centsText.isEmpty()) 0 else centsText.toLong()
        return major * 100 + cents
    }
}

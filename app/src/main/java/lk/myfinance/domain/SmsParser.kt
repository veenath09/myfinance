package lk.myfinance.domain

enum class TxnType { DEBIT, CREDIT, TRANSFER }

data class ParsedSms(
    val type: TxnType,
    val amountMinor: Long,
    val currency: Currency,
    val accountLast4: String?,
    val merchant: String?,
    val reference: String?,
    val balanceMinor: Long?,
    val isCard: Boolean,
    val isAtm: Boolean,
)

sealed interface ParseResult {
    data class Parsed(val sms: ParsedSms) : ParseResult
    data class Ignored(val reason: String) : ParseResult
    /** Looked financial but could not be understood: shown in an "Unparsed" list. */
    data object Unparsed : ParseResult
    data object NotFinancial : ParseResult
}

/**
 * Rule-based parser for bank and card transaction SMS. Sri Lankan banks use different
 * wording, so it relies on general patterns (amount + debit/credit keyword + account
 * hint) instead of one template per bank. New templates can be added in [extraIgnore]
 * or by tightening the patterns below as real messages are collected.
 */
object SmsParser {

    /** Default sender-ID fragments. Matching is case-insensitive "contains". */
    val DEFAULT_SENDERS = setOf(
        "COMBANK", "COMMERCIAL", "SAMPATH", "HNB", "BOC", "BANKOFCEYLON", "PEOPLES", "NSB",
        "NDB", "SEYLAN", "DFCC", "PANASIA", "AMANA", "CARGILLS", "NTB", "NATIONS", "UNION",
        "HSBC", "SCB", "STANCHART", "FRIMI", "GENIE", "SAMPATHBANK", "LOLC", "CDB",
    )

    private val ignorePattern = Regex(
        """\b(otp|one[- ]time (pass(word|code)|pin)|verification code|declined|unsuccessful|failed|""" +
            """will be debited|is due|due date|due on|minimum (amount|payment|due)|e-?statement|offer|promo(tion)?|""" +
            """congratulations|win |cashback offer|pre-?auth(orization)?|on hold|blocked)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val amountPattern = Regex(
        """(LKR|SLR|Rs\.?|USD|US\$|\$)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE,
    )

    private val balancePattern = Regex(
        """\b(?:avl\.?|avail(?:able)?\.?|a/?v\.?|ledger)?\s*bal(?:ance)?\.?\s*(?:is|:|-)?\s*(?:LKR|SLR|Rs\.?|USD|\$)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE,
    )

    private val debitWords = Regex(
        """\b(debited|debit|dr|purchased?|spent|withdrawn|withdrawal|paid|payment of|charged|pos txn|transferred to|sent to|txn of|transaction of)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val creditWords = Regex(
        """\b(credited|credit|cr|deposited|deposit|received|refund(?:ed)?|reversal|reversed|transferred from|salary)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val maskedDigits = Regex("""[Xx*#]{2,}[-\s]?(\d{3,4})\b""")
    private val endingDigits = Regex("""ending(?:\s+with)?\s*(?:no\.?)?\s*:?\s*(\d{4})\b""", RegexOption.IGNORE_CASE)
    private val accountDigits = Regex(
        """\b(?:a/?c|acc(?:ount)?|acct|card)\s*(?:no\.?|number|#)?\s*[:\-]?\s*(\d{4,})\b""",
        RegexOption.IGNORE_CASE,
    )

    private const val STOP =
        """(?=\s+(?:on|from|to|ref|reference|avl|avail|available|bal|balance|via|using|dated?|at|with|for|txn|is|was|credited|debited)\b|[,;:]|\.(?:\s|$)|\s+\d{1,2}[/-]|$)"""
    private val merchantAfterAt = Regex("""\b(?:at|@)\s+([A-Za-z0-9&'._\-/ ]{2,40}?)$STOP""", RegexOption.IGNORE_CASE)
    private val merchantAfterTo = Regex("""\b(?:to|for)\s+([A-Za-z0-9&'._\-/ ]{2,40}?)$STOP""", RegexOption.IGNORE_CASE)
    private val merchantAfterFrom = Regex("""\b(?:from|by)\s+([A-Za-z0-9&'._\-/ ]{2,40}?)$STOP""", RegexOption.IGNORE_CASE)

    private val referencePattern = Regex(
        """\b(?:ref(?:erence)?|txn\s?id|trx\s?id|rrn|trace)\s*(?:no\.?|number|#)?\s*[:\-]?\s*([A-Za-z0-9]{5,})""",
        RegexOption.IGNORE_CASE,
    )

    private val notMerchantStart = Regex(
        """^(your|ur|the|a/?c|acc|account|acct|card|lkr|rs|usd|you|xx|\*\*)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun isAllowedSender(sender: String, allowList: Set<String>): Boolean {
        val s = sender.uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (s.isEmpty()) return false
        return allowList.any { s.contains(it.uppercase().replace(Regex("[^A-Z0-9]"), "")) }
    }

    /** A phone number (only digits/+) is a person, not a bank. */
    fun isPersonalNumber(sender: String): Boolean = Regex("""^\+?[0-9 ()\-]{6,}$""").matches(sender.trim())

    /**
     * Safety footers banks add to every message ("Do not share OTP", "To Inq Call 011…").
     * Removed before anything else so a warning about OTPs doesn't make a real transaction look like an OTP.
     */
    private val boilerplate = Regex(
        """(get protected\s*-?\s*)?(please\s+)?(do not|don'?t|never)\s+share\s+(your\s+)?(otp|pin|password)s?(\s+with\s+anyone)?\.?|""" +
            """get protected\.?|(to\s+)?(inq(uiries)?|enquiries|inquiries|for (inquiries|enquiries))\s*(call|:)?\s*[0-9 +\-]{7,}""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(sender: String, rawBody: String, allowList: Set<String> = DEFAULT_SENDERS): ParseResult {
        if (isPersonalNumber(sender)) return ParseResult.NotFinancial
        val body = rawBody.replace(boilerplate, " ").replace(Regex("""\s+"""), " ").trim()
        val allowed = isAllowedSender(sender, allowList)

        val amounts = amountPattern.findAll(body).toList()
        if (amounts.isEmpty()) return if (allowed && debitOrCredit(body) != null) ParseResult.Unparsed else ParseResult.NotFinancial

        ignorePattern.find(body)?.let { return ParseResult.Ignored(it.value.lowercase()) }

        val type = debitOrCredit(body)
        val last4 = findLast4(body)

        // Unknown sender: accept only when it clearly looks like a bank transaction message.
        if (!allowed && (type == null || last4 == null)) return ParseResult.NotFinancial
        if (type == null) return ParseResult.Unparsed

        val balanceMatch = balancePattern.find(body)
        val balanceRange = balanceMatch?.range
        val txnAmount = amounts.firstOrNull { m -> balanceRange == null || m.range.first !in balanceRange }
            ?: return ParseResult.Unparsed
        val amountMinor = Money.parseMajor(txnAmount.groupValues[2]) ?: return ParseResult.Unparsed
        if (amountMinor <= 0) return ParseResult.Unparsed

        val code = txnAmount.groupValues[1].uppercase()
        val currency = if (code.contains("USD") || code.contains("$")) Currency.USD else Currency.LKR
        val balanceMinor = balanceMatch?.groupValues?.get(1)?.let { Money.parseMajor(it) }

        val lower = body.lowercase()
        val isAtm = Regex("""\batm\b""").containsMatchIn(lower) && type == TxnType.DEBIT
        val isCard = Regex("""\b(card|visa|master ?card|amex)\b""").containsMatchIn(lower)
        val merchant = if (isAtm) "ATM" else findMerchant(body, type)
        val reference = referencePattern.find(body)?.groupValues?.get(1)?.uppercase()

        return ParseResult.Parsed(
            ParsedSms(type, amountMinor, currency, last4, merchant, reference, balanceMinor, isCard, isAtm),
        )
    }

    /** "Payment of LKR X received", "Thank you for your payment": money coming in (usually a card repayment). */
    private val paymentReceived = Regex(
        """\bpayment\b.{0,60}\b(received|credited)\b|thank you for (your|the) payment""",
        RegexOption.IGNORE_CASE,
    )

    private fun debitOrCredit(body: String): TxnType? {
        if (paymentReceived.containsMatchIn(body)) return TxnType.CREDIT
        // "credit card" says nothing about direction.
        val text = body.replace(Regex("""credit\s+card""", RegexOption.IGNORE_CASE), "ccard")
        val d = debitWords.find(text)?.range?.first
        val c = creditWords.find(text)?.range?.first
        return when {
            d == null && c == null -> null
            d == null -> TxnType.CREDIT
            c == null -> TxnType.DEBIT
            d <= c -> TxnType.DEBIT
            else -> TxnType.CREDIT
        }
    }

    fun findLast4(body: String): String? {
        maskedDigits.find(body)?.let { return it.groupValues[1].takeLast(4) }
        endingDigits.find(body)?.let { return it.groupValues[1] }
        accountDigits.find(body)?.let { return it.groupValues[1].takeLast(4) }
        return null
    }

    private fun findMerchant(body: String, type: TxnType): String? {
        // Credits: "from X", "at X", then "for X" (Sampath: "credited to AC **1234 for Remittance").
        val patterns = if (type == TxnType.CREDIT) listOf(merchantAfterFrom, merchantAfterAt, merchantAfterTo)
        else listOf(merchantAfterAt, merchantAfterTo)
        for (p in patterns) {
            for (m in p.findAll(body)) {
                val candidate = cleanMerchant(m.groupValues[1]) ?: continue
                return candidate
            }
        }
        return null
    }

    /** Payment-channel words banks put before the name: "for eCom PickMe", "POS KEELLS". */
    private val channelPrefix = Regex("""^(e-?com(merce)?|pos|ipg|online|internet|web|qr|lankaqr|ceft|slips)\s+""", RegexOption.IGNORE_CASE)
    /** Trailing terminal/merchant IDs ("10000001", "SMPHLD07") and a bare "ID" before ":[…]". */
    private val trailingId = Regex("""(\s+(\S*\d\S*|id))+$""", RegexOption.IGNORE_CASE)

    private fun cleanMerchant(raw: String): String? {
        val m = raw.trim().trim('.', '-', '/', ' ').replace(Regex("""\s+"""), " ")
            .replace(channelPrefix, "")
            .let { if (it.contains(' ')) it.replace(trailingId, "") else it }
            .trim()
        if (m.length < 2) return null
        if (notMerchantStart.containsMatchIn(m)) return null
        if (m.all { it.isDigit() || it == ' ' }) return null
        return m.uppercase()
    }

    /** Uppercase, single spaces, no trailing branch/location numbers: used for rules and dedupe. */
    fun merchantKey(merchant: String?): String? = merchant
        ?.uppercase()
        ?.replace(Regex("""[^A-Z0-9& ]"""), " ")
        ?.trim()
        ?.replace(Regex("""\s+\d+$"""), "")
        ?.replace(Regex("""\s+"""), " ")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}

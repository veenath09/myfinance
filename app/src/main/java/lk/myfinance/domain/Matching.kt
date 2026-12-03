package lk.myfinance.domain

import kotlin.math.abs

/** Minimal view of a stored transaction used for duplicate and transfer checks. */
data class TxnFingerprint(
    val id: Long,
    val type: TxnType,
    val amountMinor: Long,
    val currency: Currency,
    val last4: String?,
    val reference: String?,
    val at: Long,
)

object Matching {
    const val DUPLICATE_WINDOW_MS = 2 * 60 * 1000L
    const val TRANSFER_WINDOW_MS = 10 * 60 * 1000L

    /** Same reference, or same type, amount and account within two minutes. */
    fun findDuplicate(new: TxnFingerprint, recent: List<TxnFingerprint>): TxnFingerprint? = recent.firstOrNull { old ->
        if (old.id == new.id) return@firstOrNull false
        val sameRef = new.reference != null && new.reference == old.reference && new.amountMinor == old.amountMinor
        val sameShape = old.amountMinor == new.amountMinor &&
            old.currency == new.currency &&
            old.type == new.type &&
            (old.last4 == null || new.last4 == null || old.last4 == new.last4) &&
            abs(old.at - new.at) <= DUPLICATE_WINDOW_MS
        sameRef || sameShape
    }

    /**
     * A debit from one of my accounts and a credit of the same amount into another of my
     * accounts within ten minutes is a transfer, not spending.
     */
    fun findTransferPair(new: TxnFingerprint, recent: List<TxnFingerprint>, myLast4: Set<String>): TxnFingerprint? {
        if (new.type == TxnType.TRANSFER || new.last4 == null || new.last4 !in myLast4) return null
        return recent.firstOrNull { old ->
            old.id != new.id &&
                old.type != TxnType.TRANSFER &&
                old.type != new.type &&
                old.amountMinor == new.amountMinor &&
                old.currency == new.currency &&
                old.last4 != null && old.last4 in myLast4 && old.last4 != new.last4 &&
                abs(old.at - new.at) <= TRANSFER_WINDOW_MS
        }
    }
}

/** Default category names; must match the seeded categories. */
object Categorizer {
    private val rules: List<Pair<Regex, String>> = listOf(
        "PICKME FOOD|UBER ?EATS|FOODPANDA|RESTAURANT|CAFE|KFC|PIZZA|MCDONALD|BURGER|BAKERY|HOTEL|DINING|KOTTU|STARBUCKS" to "Food & Dining",
        "KEELLS|CARGILLS|FOOD ?CITY|ARPICO|GLOMARK|LAUGFS SUPER|SPAR|SUPERMARKET|GROCERY|SATHOSA" to "Groceries",
        "PICKME|UBER|KANGAROO|TAXI|FUEL|CEYPETCO|LIOC|IOC|PETROL|FILLING|SHED|PARKING|HIGHWAY|EXPRESSWAY|RAILWAY" to "Transport",
        "CEB|LECO|ELECTRICITY|WATER BOARD|NWSDB|SLT|DIALOG|MOBITEL|HUTCH|AIRTEL|BROADBAND|FIBRE|RELOAD" to "Bills & Utilities",
        "NETFLIX|SPOTIFY|YOUTUBE|APPLE\\.COM|ITUNES|GOOGLE ?PLAY|AMAZON PRIME|DISNEY|ICLOUD|CHATGPT|OPENAI|ANTHROPIC" to "Subscriptions",
        "DARAZ|KAPRUKA|ODEL|NOLIMIT|FASHION BUG|COOL PLANET|AMAZON|ALIEXPRESS|TEMU|SHOP|STORE|MALL" to "Shopping",
        "PHARMACY|HOSPITAL|HEALTHGUARD|OSU SALA|CLINIC|LAB|DOCTOR|ASIRI|NAWALOKA|LANKA HOSPITAL|DURDANS" to "Health",
        "CINEMA|SCOPE|PVR|EAP|MOVIE|LIBERTY|GAME|STEAM|PLAYSTATION" to "Entertainment",
        "AIRLINE|SRILANKAN|AIRASIA|BOOKING\\.COM|AGODA|AIRBNB|EMIRATES|QATAR" to "Travel",
        "SCHOOL|UNIVERSITY|TUITION|COURSE|UDEMY|COURSERA|BOOKSHOP|SARASAVI" to "Education",
        "LEASING|LOAN|EMI|INSTALLMENT|INSTALMENT" to "EMI/Loans",
        "INSURANCE|AIA|CEYLINCO|ALLIANZ|JANASHAKTHI|UNION ASSURANCE|SOFTLOGIC LIFE" to "Insurance",
    ).map { (p, c) -> Regex("""\b($p)""") to c }

    fun suggest(merchantKey: String?, type: TxnType, isAtm: Boolean): String {
        if (type == TxnType.CREDIT) return "Income"
        if (type == TxnType.TRANSFER) return "Transfers"
        if (isAtm) return "Cash withdrawal"
        val key = merchantKey ?: return "Other"
        return rules.firstOrNull { it.first.containsMatchIn(key) }?.second ?: "Other"
    }
}

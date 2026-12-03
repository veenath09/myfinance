package lk.myfinance.data

import lk.myfinance.domain.SmsParser

/** Spending at one place ("where") over a period. Amounts are LKR minor units. */
data class PlaceTotal(val key: String, val name: String, val totalMinor: Long, val count: Int, val lastAt: Long)

/** A group's total and the places inside it, biggest first. */
data class GroupTotal(val group: MerchantGroup, val totalMinor: Long, val count: Int, val places: List<PlaceTotal>)

object Insights {
    /** Key used for grouping: the cleaned merchant name, or "OTHER" when the SMS didn't say where. */
    fun keyOf(t: Txn): String = t.merchantKey ?: SmsParser.merchantKey(t.merchant) ?: UNKNOWN

    const val UNKNOWN = "UNKNOWN"

    /** "PICKME FOOD" → "Pickme Food". Codes without vowels (KFC) stay as they are. */
    fun displayName(key: String): String = if (key == UNKNOWN) "Unknown place" else pretty(key)

    /** Title-case shouty bank text; leaves names that already have lower case alone. */
    fun pretty(text: String): String =
        if (text.any { it.isLowerCase() }) text
        else text.split(' ').joinToString(" ") { w ->
            // Keep codes as they are: "KFC", "7-11", "LK". Everything else becomes "Word".
            val code = w.length <= 2 || w.any { it.isDigit() } || w.none { it in "AEIOU" }
            if (code) w else w.lowercase().replaceFirstChar { it.uppercase() }
        }

    fun byPlace(spends: List<Txn>, toLkr: (Txn) -> Long): List<PlaceTotal> =
        spends.groupBy { keyOf(it) }
            .map { (key, list) -> PlaceTotal(key, displayName(key), list.sumOf(toLkr), list.size, list.maxOf { it.occurredAt }) }
            .sortedByDescending { it.totalMinor }

    fun byGroup(groups: List<MerchantGroup>, places: List<PlaceTotal>): List<GroupTotal> {
        val byKey = places.associateBy { it.key }
        return groups.map { g ->
            val inside = g.memberSet.mapNotNull { byKey[it] }.sortedByDescending { it.totalMinor }
            GroupTotal(g, inside.sumOf { it.totalMinor }, inside.sumOf { it.count }, inside)
        }.sortedByDescending { it.totalMinor }
    }

    /** Quick-start groups. A place is suggested if its name contains a word and none of the excluded words. */
    data class Preset(val name: String, val words: List<String>, val exclude: List<String> = emptyList())

    val PRESETS = listOf(
        Preset("Ride apps", listOf("PICKME", "UBER", "KANGAROO", "TAXI", "CAB"), exclude = listOf("FOOD", "EATS", "MART")),
        Preset("Food delivery", listOf("PICKME FOOD", "UBER EATS", "FOODPANDA", "DOMINOS", "PIZZA HUT", "KFC", "MCDONALD")),
        Preset("Supermarkets", listOf("KEELLS", "CARGILLS", "ARPICO", "GLOMARK", "SPAR", "LAUGFS SUPER", "FOOD CITY")),
        Preset("Fuel", listOf("CEYPETCO", "LANKA IOC", "IOC", "FILLING", "FUEL", "SINOPEC", "UNITED PETROLEUM", "RM PARKS", "SHED")),
        Preset("Online shopping", listOf("DARAZ", "AMAZON", "ALIEXPRESS", "TEMU", "KAPRUKA", "ALIBABA")),
        Preset("Subscriptions", listOf("NETFLIX", "SPOTIFY", "YOUTUBE", "APPLE", "GOOGLE", "ICLOUD", "DISNEY", "CHATGPT", "OPENAI", "CLAUDE")),
    )

    fun suggest(preset: Preset, keys: Collection<String>): Set<String> = keys.filter { k ->
        preset.words.any { k.contains(it) } && preset.exclude.none { k.contains(it) }
    }.toSet()
}

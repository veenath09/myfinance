package lk.myfinance.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

enum class Period { DAY, WEEK, MONTH }
enum class Strength { SOFT, FIRM, HARD }
enum class LimitScope { TOTAL, CATEGORY, MERCHANT }

data class LimitRule(
    val id: Long,
    val name: String,
    val scope: LimitScope,
    val categoryId: Long? = null,
    /** Comma-separated merchant keys, e.g. "PICKME FOOD,UBER EATS". */
    val merchants: String? = null,
    val capMinor: Long? = null,
    val countCap: Int? = null,
    val period: Period,
    /** Minutes after midnight. When set, only spending inside the window counts. May wrap midnight. */
    val windowStartMin: Int? = null,
    val windowEndMin: Int? = null,
    val strength: Strength = Strength.SOFT,
    val rollover: Boolean = false,
    val thresholds: List<Int> = listOf(50, 80, 100),
    val active: Boolean = true,
)

/** One debit, already converted to LKR minor units. */
data class SpendItem(
    val id: Long,
    val amountMinor: Long,
    val categoryId: Long?,
    val merchantKey: String?,
    val at: Long,
)

data class LimitStatus(
    val rule: LimitRule,
    val spentMinor: Long,
    val count: Int,
    /** Cap including any rollover from yesterday (daily limits only). */
    val effectiveCapMinor: Long?,
    val rolloverMinor: Long,
    val fraction: Double,
    val breached: Boolean,
    val periodStart: ZonedDateTime,
    val periodEnd: ZonedDateTime,
) {
    val remainingMinor: Long? get() = effectiveCapMinor?.let { it - spentMinor }
    val percent: Int get() = if (fraction.isInfinite()) 999 else (fraction * 100).toInt()
}

data class Crossing(val threshold: Int, val breached: Boolean, val status: LimitStatus)

object LimitsEngine {

    /** Monthly limits follow the finance month ([monthStartDay]); weeks start on Monday. */
    fun periodBounds(period: Period, now: ZonedDateTime, monthStartDay: Int = 1): Pair<ZonedDateTime, ZonedDateTime> {
        val day = now.toLocalDate()
        val fm = FinanceMonth.of(day, monthStartDay)
        val start = when (period) {
            Period.DAY -> day
            Period.WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            Period.MONTH -> FinanceMonth.start(fm, monthStartDay)
        }.atStartOfDay(now.zone)
        val end = when (period) {
            Period.DAY -> start.plusDays(1)
            Period.WEEK -> start.plusWeeks(1)
            Period.MONTH -> FinanceMonth.endExclusive(fm, monthStartDay).atStartOfDay(now.zone)
        }
        return start to end
    }

    fun inWindow(rule: LimitRule, at: Long, zone: ZoneId): Boolean {
        val s = rule.windowStartMin ?: return true
        val e = rule.windowEndMin ?: return true
        val t = Instant.ofEpochMilli(at).atZone(zone).toLocalTime()
        val m = t.hour * 60 + t.minute
        return if (s <= e) m in s until e else (m >= s || m < e)
    }

    fun matches(rule: LimitRule, item: SpendItem, zone: ZoneId): Boolean {
        val scopeOk = when (rule.scope) {
            LimitScope.TOTAL -> true
            LimitScope.CATEGORY -> rule.categoryId != null && item.categoryId == rule.categoryId
            LimitScope.MERCHANT -> {
                val keys = rule.merchants.orEmpty().split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }
                val key = item.merchantKey ?: return false
                keys.any { key.contains(it) }
            }
        }
        return scopeOk && inWindow(rule, item.at, zone)
    }

    private fun sumIn(rule: LimitRule, items: List<SpendItem>, from: ZonedDateTime, to: ZonedDateTime, zone: ZoneId): Pair<Long, Int> {
        val a = from.toInstant().toEpochMilli()
        val b = to.toInstant().toEpochMilli()
        var sum = 0L
        var n = 0
        for (i in items) if (i.at in a until b && matches(rule, i, zone)) {
            sum += i.amountMinor
            n++
        }
        return sum to n
    }

    fun status(rule: LimitRule, items: List<SpendItem>, now: ZonedDateTime, monthStartDay: Int = 1): LimitStatus {
        val zone = now.zone
        val (start, end) = periodBounds(rule.period, now, monthStartDay)
        val (spent, count) = sumIn(rule, items, start, end, zone)

        var rollover = 0L
        if (rule.rollover && rule.period == Period.DAY && rule.capMinor != null) {
            val (yStart, yEnd) = periodBounds(Period.DAY, now.minusDays(1))
            val (ySpent, _) = sumIn(rule, items, yStart, yEnd, zone)
            rollover = (rule.capMinor - ySpent).coerceIn(0, rule.capMinor)
        }
        val cap = rule.capMinor?.plus(rollover)

        val amountFraction = when {
            cap == null -> 0.0
            cap == 0L -> if (spent > 0) Double.POSITIVE_INFINITY else 0.0
            else -> spent.toDouble() / cap
        }
        val countFraction = when (val c = rule.countCap) {
            null -> 0.0
            0 -> if (count > 0) Double.POSITIVE_INFINITY else 0.0
            else -> count.toDouble() / c
        }
        val breached = (cap != null && spent > cap) || (rule.countCap != null && count > rule.countCap)
        return LimitStatus(rule, spent, count, cap, rollover, maxOf(amountFraction, countFraction), breached, start, end)
    }

    /**
     * Called when [newItem] arrives. Returns the highest threshold it newly crossed, or null.
     * [existing] must not contain [newItem].
     */
    fun crossing(rule: LimitRule, existing: List<SpendItem>, newItem: SpendItem, now: ZonedDateTime, monthStartDay: Int = 1): Crossing? {
        if (!rule.active || !matches(rule, newItem, now.zone)) return null
        val before = status(rule, existing, now, monthStartDay)
        val after = status(rule, existing + newItem, now, monthStartDay)
        if (after.breached && !before.breached) return Crossing(100, true, after)
        val crossed = rule.thresholds.sorted().filter { t ->
            before.fraction * 100 < t && after.fraction * 100 >= t
        }.maxOrNull() ?: return null
        return Crossing(crossed, after.breached, after)
    }

    /**
     * Loosening a HARD limit has to wait out a cooling-off period. Tightening applies at once.
     */
    fun isLoosening(old: LimitRule, new: LimitRule?): Boolean {
        if (new == null || !new.active) return old.active
        fun cap(r: LimitRule) = r.capMinor ?: Long.MAX_VALUE
        fun cnt(r: LimitRule) = r.countCap ?: Int.MAX_VALUE
        return cap(new) > cap(old) ||
            cnt(new) > cnt(old) ||
            new.strength.ordinal < old.strength.ordinal ||
            new.windowStartMin != old.windowStartMin ||
            new.windowEndMin != old.windowEndMin ||
            new.scope != old.scope ||
            new.categoryId != old.categoryId ||
            new.merchants != old.merchants ||
            new.period.ordinal > old.period.ordinal ||
            (new.rollover && !old.rollover)
    }

    fun minutesOf(t: LocalTime) = t.hour * 60 + t.minute
}

package lk.myfinance.data

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Totals for one day. Amounts are LKR minor units. */
data class DayTotals(val date: LocalDate, val spent: Long, val income: Long, val payments: Int)

/** Totals for one month. "Kept" is what's left: income minus spending (negative when you spent more). */
data class MonthTotals(val month: YearMonth, val income: Long, val spent: Long, val payments: Int) {
    val kept: Long get() = income - spent
    val savingsRate: Int? get() = if (income > 0) ((kept * 100) / income).toInt() else null
}

object Analytics {
    /** One entry per calendar day in [from, toExclusive), including days with nothing. */
    fun daily(
        txns: List<Txn>, from: LocalDate, toExclusive: LocalDate,
        isSpend: (Txn) -> Boolean, isIncome: (Txn) -> Boolean, toLkr: (Txn) -> Long,
        zone: ZoneId = ZoneId.systemDefault(),
        /** Which day a transaction is shown on; moved incomes are pinned inside their finance month. */
        dayOf: (Txn) -> LocalDate = { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() },
    ): List<DayTotals> {
        val byDay = txns.groupBy(dayOf)
        return generateSequence(from) { it.plusDays(1) }.takeWhile { it < toExclusive }.map { d ->
            val list = byDay[d].orEmpty()
            val spends = list.filter(isSpend)
            DayTotals(d, spends.sumOf(toLkr), list.filter(isIncome).sumOf(toLkr), spends.size)
        }.toList()
    }

    /** One entry per month from [first] to [last] inclusive. */
    fun monthly(
        txns: List<Txn>, first: YearMonth, last: YearMonth,
        isSpend: (Txn) -> Boolean, isIncome: (Txn) -> Boolean, toLkr: (Txn) -> Long,
        zone: ZoneId = ZoneId.systemDefault(),
        /** The (finance) month a transaction counts toward. */
        monthOf: (Txn) -> YearMonth = { YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone)) },
    ): List<MonthTotals> {
        val byMonth = txns.groupBy(monthOf)
        return generateSequence(first) { it.plusMonths(1) }.takeWhile { it <= last }.map { m ->
            val list = byMonth[m].orEmpty()
            val spends = list.filter(isSpend)
            MonthTotals(m, list.filter(isIncome).sumOf(toLkr), spends.sumOf(toLkr), spends.size)
        }.toList()
    }

    /** Running total of spending, day by day. */
    fun cumulative(days: List<DayTotals>): List<Long> = days.runningFold(0L) { acc, d -> acc + d.spent }.drop(1)

    /** Spending up to and including day number [dayOfMonth] of the month (capped at the month's length). */
    fun spentByDay(days: List<DayTotals>, dayOfMonth: Int): Long = days.take(dayOfMonth.coerceAtMost(days.size)).sumOf { it.spent }

    /** Percent change from [before] to [now]; null when there's nothing to compare against. */
    fun change(now: Long, before: Long): Int? = if (before > 0) (((now - before) * 100) / before).toInt() else null

    /** "12.5k", "1.2M": short labels for chart axes. */
    fun compact(lkrMinor: Long): String {
        val v = lkrMinor / 100.0
        return when {
            v >= 1_000_000 -> trim(v / 1_000_000) + "M"
            v >= 1_000 -> trim(v / 1_000) + "k"
            else -> v.toLong().toString()
        }
    }

    private fun trim(x: Double): String = if (x >= 100 || x == Math.floor(x)) x.toLong().toString() else "%.1f".format(x).trimEnd('0').trimEnd('.')
}

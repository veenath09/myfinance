package lk.myfinance.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * A "finance month" can start on any day 1–28 (for example the 25th, when salary arrives).
 *
 * Naming: a month that starts on the 16th or later is named after the month it mostly falls in,
 * which is the next calendar month. With a start day of 25, "December 2026" runs 25 Nov – 24 Dec.
 * With a start day of 10, "December 2026" runs 10 Dec – 9 Jan. Start day 1 is the plain calendar month.
 */
object FinanceMonth {
    const val MAX_START_DAY = 28

    fun clampDay(day: Int) = day.coerceIn(1, MAX_START_DAY)

    /** First day of finance month [m]. */
    fun start(m: YearMonth, startDay: Int): LocalDate {
        val d = clampDay(startDay)
        return when {
            d == 1 -> m.atDay(1)
            d > 15 -> m.minusMonths(1).atDay(d)
            else -> m.atDay(d)
        }
    }

    /** Day after the last day of finance month [m]. */
    fun endExclusive(m: YearMonth, startDay: Int): LocalDate = start(m.plusMonths(1), startDay)

    /** Last day of finance month [m]. */
    fun last(m: YearMonth, startDay: Int): LocalDate = endExclusive(m, startDay).minusDays(1)

    fun lengthInDays(m: YearMonth, startDay: Int): Int = ChronoUnit.DAYS.between(start(m, startDay), endExclusive(m, startDay)).toInt()

    /** Which finance month [date] falls in (by date alone). */
    fun of(date: LocalDate, startDay: Int): YearMonth {
        val cal = YearMonth.from(date)
        return listOf(cal.minusMonths(1), cal, cal.plusMonths(1)).first { m ->
            !date.isBefore(start(m, startDay)) && date.isBefore(endExclusive(m, startDay))
        }
    }

    /** 1-based day number of [date] inside finance month [m] (1 = first day). */
    fun dayIndex(date: LocalDate, m: YearMonth, startDay: Int): Int =
        ChronoUnit.DAYS.between(start(m, startDay), date).toInt() + 1

    /** yyyyMM, as stored on a transaction that's been moved to another month. */
    fun key(m: YearMonth): Int = m.year * 100 + m.monthValue
    fun fromKey(k: Int): YearMonth = YearMonth.of(k / 100, k % 100)
}

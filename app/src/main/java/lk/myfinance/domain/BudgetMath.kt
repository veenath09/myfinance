package lk.myfinance.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.max

enum class Pace { ON_TRACK, AHEAD, OVER }
enum class GoalState { ON_TRACK, BEHIND, DONE }

object BudgetMath {

    fun leftToAssign(expectedIncomeMinor: Long, assignedMinor: Long): Long = expectedIncomeMinor - assignedMinor

    /**
     * AHEAD (amber) when the share of the budget spent is more than 10 points ahead of
     * the share of the month that has passed.
     */
    /** [dayIndex] is today's day number in the (finance) month, [daysInMonth] its length. */
    fun pace(spentMinor: Long, budgetMinor: Long, dayIndex: Int, daysInMonth: Int): Pace {
        if (budgetMinor <= 0) return if (spentMinor > 0) Pace.OVER else Pace.ON_TRACK
        if (spentMinor > budgetMinor) return Pace.OVER
        val monthFraction = dayIndex.toDouble() / daysInMonth
        val spentFraction = spentMinor.toDouble() / budgetMinor
        return if (spentFraction > monthFraction + 0.10) Pace.AHEAD else Pace.ON_TRACK
    }

    /**
     * What can still be spent today.
     *
     * monthlySpendable = budget for spending categories (no savings).
     * Money still owed this month ([upcomingPlansMinor]) is held back, the rest is spread
     * across the days left, then today's spending is taken off. A daily cap, if set, also applies.
     */
    fun safeToSpendToday(
        monthlySpendableMinor: Long,
        spentBeforeTodayMinor: Long,
        spentTodayMinor: Long,
        upcomingPlansMinor: Long,
        today: LocalDate,
        dailyCapMinor: Long?,
        /** Last day of the (finance) month today is in. */
        monthLastDay: LocalDate = today.withDayOfMonth(today.lengthOfMonth()),
    ): Long {
        val daysLeft = (ChronoUnit.DAYS.between(today, monthLastDay) + 1).coerceAtLeast(1).toInt()
        val pool = monthlySpendableMinor - spentBeforeTodayMinor - upcomingPlansMinor
        val perDay = if (pool <= 0) 0 else pool / daysLeft
        val fromBudget = perDay - spentTodayMinor
        val fromCap = dailyCapMinor?.let { it - spentTodayMinor }
        return if (fromCap == null) fromBudget else minOf(fromBudget, fromCap)
    }

    fun monthsLeft(today: LocalDate, deadline: LocalDate): Int {
        val months = ChronoUnit.DAYS.between(today, deadline) / 30.44
        return max(1, ceil(months).toInt())
    }

    fun goalMonthlyNeeded(targetMinor: Long, savedMinor: Long, today: LocalDate, deadline: LocalDate?): Long? {
        if (deadline == null) return null
        val remaining = targetMinor - savedMinor
        if (remaining <= 0) return 0
        return remaining / monthsLeft(today, deadline)
    }

    fun goalState(targetMinor: Long, savedMinor: Long, start: LocalDate, deadline: LocalDate?, today: LocalDate): GoalState {
        if (savedMinor >= targetMinor) return GoalState.DONE
        if (deadline == null) return GoalState.ON_TRACK
        if (!today.isBefore(deadline)) return GoalState.BEHIND
        val total = ChronoUnit.DAYS.between(start, deadline).coerceAtLeast(1)
        val elapsed = ChronoUnit.DAYS.between(start, today).coerceIn(0, total)
        val expected = targetMinor * elapsed / total
        return if (savedMinor + targetMinor / 20 < expected) GoalState.BEHIND else GoalState.ON_TRACK
    }

    /** Next due date on or after [from] for a recurring plan. */
    fun nextDue(due: LocalDate, recurrence: Recurrence, from: LocalDate): LocalDate {
        var d = due
        if (recurrence == Recurrence.NONE) return d
        while (d.isBefore(from)) d = when (recurrence) {
            Recurrence.MONTHLY -> d.plusMonths(1)
            Recurrence.YEARLY -> d.plusYears(1)
            Recurrence.NONE -> return d
        }
        return d
    }

    /** Monthly amount to set aside so [amountMinor] is ready by [due]. */
    fun setAsidePerMonth(amountMinor: Long, alreadySetAside: Long, today: LocalDate, due: LocalDate): Long {
        val remaining = (amountMinor - alreadySetAside).coerceAtLeast(0)
        return remaining / monthsLeft(today, due)
    }
}

enum class Recurrence { NONE, MONTHLY, YEARLY }

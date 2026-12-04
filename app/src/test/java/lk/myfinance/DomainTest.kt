package lk.myfinance

import lk.myfinance.domain.BudgetMath
import lk.myfinance.domain.Categorizer
import lk.myfinance.domain.Currency
import lk.myfinance.domain.FinanceMonth
import lk.myfinance.domain.GoalState
import lk.myfinance.domain.LimitRule
import lk.myfinance.domain.LimitScope
import lk.myfinance.domain.LimitsEngine
import lk.myfinance.domain.Matching
import lk.myfinance.domain.Money
import lk.myfinance.domain.Pace
import lk.myfinance.domain.Period
import lk.myfinance.domain.Recurrence
import lk.myfinance.domain.SpendItem
import lk.myfinance.domain.Strength
import lk.myfinance.domain.TxnFingerprint
import lk.myfinance.domain.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

class MoneyTest {
    @Test fun formats() {
        assertEquals("LKR 1,350", Money.format(135_000, Currency.LKR))
        assertEquals("LKR 1,350.50", Money.format(135_050, Currency.LKR))
        assertEquals("$12.40", Money.format(1_240, Currency.USD))
        assertEquals("−LKR 200", Money.format(-20_000, Currency.LKR))
        assertEquals("+$1.00", Money.format(100, Currency.USD, showSign = true))
    }

    @Test fun converts() {
        assertEquals(1_240L, Money.convert(372_000, Currency.LKR, Currency.USD, 300.0))
        assertEquals(390_000L, Money.convert(1_300, Currency.USD, Currency.LKR, 300.0))
    }

    @Test fun parses() {
        assertEquals(135_050L, Money.parseMajor("1,350.5"))
        assertEquals(100L, Money.parseMajor("1"))
        assertNull(Money.parseMajor("abc"))
        assertNull(Money.parseMajor("1.234"))
    }
}

class LimitsEngineTest {
    private val zone = ZoneId.of("Asia/Colombo")
    private val now = ZonedDateTime.of(2026, 12, 3, 20, 0, 0, 0, zone) // Thursday
    private fun at(day: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone).toInstant().toEpochMilli()
    private fun item(id: Long, lkr: Long, day: Int, h: Int, cat: Long? = 1, merchant: String? = "KEELLS") =
        SpendItem(id, lkr * 100, cat, merchant, at(day, h))

    private val daily = LimitRule(1, "Daily", LimitScope.TOTAL, capMinor = 6_000_00, period = Period.DAY, strength = Strength.HARD)

    @Test fun dailyStatusOnlyCountsToday() {
        val s = LimitsEngine.status(daily, listOf(item(1, 2_000, 3, 9), item(2, 5_000, 2, 9)), now)
        assertEquals(2_000_00L, s.spentMinor)
        assertFalse(s.breached)
    }

    @Test fun rolloverAddsYesterdaysUnspent() {
        val rule = daily.copy(rollover = true)
        val s = LimitsEngine.status(rule, listOf(item(1, 4_000, 2, 9)), now)
        assertEquals(2_000_00L, s.rolloverMinor)
        assertEquals(8_000_00L, s.effectiveCapMinor)
    }

    @Test fun crossingReportsThresholdsAndBreach() {
        val existing = listOf(item(1, 2_000, 3, 9))
        val c80 = LimitsEngine.crossing(daily, existing, item(2, 3_000, 3, 10), now)
        assertEquals(80, c80?.threshold)
        val breach = LimitsEngine.crossing(daily, existing + item(2, 3_000, 3, 10), item(3, 1_500, 3, 11), now)
        assertTrue(breach!!.breached)
        assertNull(LimitsEngine.crossing(daily, existing, item(4, 10, 3, 12), now))
    }

    @Test fun weekStartsMonday() {
        val (start, _) = LimitsEngine.periodBounds(Period.WEEK, now)
        assertEquals(LocalDate.of(2026, 11, 30), start.toLocalDate())
    }

    @Test fun lateNightWindowWrapsMidnight() {
        val rule = LimitRule(
            2, "No delivery after 11", LimitScope.MERCHANT, merchants = "PICKME FOOD,UBER EATS",
            capMinor = 0, period = Period.DAY, windowStartMin = 23 * 60, windowEndMin = 5 * 60, strength = Strength.HARD,
        )
        val late = SpendItem(9, 1_000_00, 1, "PICKME FOOD", ZonedDateTime.of(2026, 12, 3, 23, 30, 0, 0, zone).toInstant().toEpochMilli())
        val early = SpendItem(10, 1_000_00, 1, "PICKME FOOD", at(3, 19))
        val lateNow = ZonedDateTime.of(2026, 12, 3, 23, 40, 0, 0, zone)
        assertTrue(LimitsEngine.crossing(rule, emptyList(), late, lateNow)!!.breached)
        assertNull(LimitsEngine.crossing(rule, emptyList(), early, lateNow))
    }

    @Test fun orderCountCap() {
        val rule = LimitRule(3, "Orders", LimitScope.MERCHANT, merchants = "PICKME FOOD", countCap = 2, period = Period.MONTH)
        val items = listOf(item(1, 500, 1, 12, merchant = "PICKME FOOD"), item(2, 500, 2, 12, merchant = "PICKME FOOD"))
        assertFalse(LimitsEngine.status(rule, items, now).breached)
        assertTrue(LimitsEngine.crossing(rule, items, item(3, 500, 3, 12, merchant = "PICKME FOOD"), now)!!.breached)
    }

    @Test fun categoryScope() {
        val rule = LimitRule(4, "Food", LimitScope.CATEGORY, categoryId = 7, capMinor = 1_000_00, period = Period.WEEK)
        val s = LimitsEngine.status(rule, listOf(item(1, 800, 2, 9, cat = 7), item(2, 900, 2, 9, cat = 8)), now)
        assertEquals(800_00L, s.spentMinor)
    }

    @Test fun looseningDetection() {
        assertTrue(LimitsEngine.isLoosening(daily, daily.copy(capMinor = 7_000_00)))
        assertTrue(LimitsEngine.isLoosening(daily, daily.copy(strength = Strength.SOFT)))
        assertTrue(LimitsEngine.isLoosening(daily, null))
        assertFalse(LimitsEngine.isLoosening(daily, daily.copy(capMinor = 5_000_00)))
        assertFalse(LimitsEngine.isLoosening(daily, daily.copy(name = "Renamed")))
    }
}

class BudgetMathTest {
    private val dec3 = LocalDate.of(2026, 12, 3)

    @Test fun pace() {
        assertEquals(Pace.ON_TRACK, BudgetMath.pace(500, 10_000, 3, 31))
        assertEquals(Pace.AHEAD, BudgetMath.pace(3_000, 10_000, 3, 31))
        assertEquals(Pace.OVER, BudgetMath.pace(11_000, 10_000, 3, 31))
    }

    @Test fun safeToSpend() {
        // 29 days left including today. (100,000 - 13,000 - 0) / 29 = 3,000; minus 1,000 today.
        val v = BudgetMath.safeToSpendToday(100_000_00, 13_000_00, 1_000_00, 0, dec3, null)
        assertEquals(2_000_00L, v)
        val capped = BudgetMath.safeToSpendToday(100_000_00, 13_000_00, 1_000_00, 0, dec3, 1_500_00)
        assertEquals(500_00L, capped)
    }

    @Test fun safeToSpendFollowsFinanceMonth() {
        // Month runs 25 Nov – 24 Dec: on 3 Dec, 22 days left including today. (66,000 - 0) / 22 = 3,000.
        val v = BudgetMath.safeToSpendToday(66_000_00, 0, 0, 0, dec3, null, LocalDate.of(2026, 12, 24))
        assertEquals(3_000_00L, v)
    }

    @Test fun goals() {
        val needed = BudgetMath.goalMonthlyNeeded(250_000_00, 48_000_00, dec3, LocalDate.of(2027, 4, 1))
        assertEquals(50_500_00L, needed)
        assertEquals(GoalState.DONE, BudgetMath.goalState(100, 100, dec3, null, dec3))
        assertEquals(
            GoalState.BEHIND,
            BudgetMath.goalState(250_000_00, 10_000_00, LocalDate.of(2026, 6, 1), LocalDate.of(2027, 4, 1), dec3),
        )
    }

    @Test fun recurringDue() {
        assertEquals(LocalDate.of(2026, 12, 5), BudgetMath.nextDue(LocalDate.of(2026, 1, 5), Recurrence.MONTHLY, dec3))
        assertEquals(LocalDate.of(2027, 4, 1), BudgetMath.nextDue(LocalDate.of(2025, 4, 1), Recurrence.YEARLY, dec3))
    }
}

class MatchingTest {
    private fun fp(id: Long, type: TxnType, amt: Long, last4: String?, at: Long, ref: String? = null) =
        TxnFingerprint(id, type, amt, Currency.LKR, last4, ref, at)

    @Test fun duplicates() {
        val old = fp(1, TxnType.DEBIT, 1000, "1234", 0)
        assertNotNull(Matching.findDuplicate(fp(2, TxnType.DEBIT, 1000, "1234", 60_000), listOf(old)))
        assertNull(Matching.findDuplicate(fp(2, TxnType.DEBIT, 1000, "1234", 10 * 60_000), listOf(old)))
        assertNotNull(Matching.findDuplicate(fp(2, TxnType.DEBIT, 1000, "9999", 10 * 60_000, "R1"), listOf(old.copy(reference = "R1"))))
    }

    @Test fun transfers() {
        val debit = fp(1, TxnType.DEBIT, 5000, "1234", 0)
        val credit = fp(2, TxnType.CREDIT, 5000, "9012", 120_000)
        assertNotNull(Matching.findTransferPair(credit, listOf(debit), setOf("1234", "9012")))
        assertNull(Matching.findTransferPair(credit, listOf(debit), setOf("9012")))
    }

    @Test fun categories() {
        assertEquals("Food & Dining", Categorizer.suggest("PICKME FOOD", TxnType.DEBIT, false))
        assertEquals("Transport", Categorizer.suggest("PICKME", TxnType.DEBIT, false))
        assertEquals("Groceries", Categorizer.suggest("KEELLS SUPER", TxnType.DEBIT, false))
        assertEquals("Income", Categorizer.suggest("ACME", TxnType.CREDIT, false))
        assertEquals("Other", Categorizer.suggest(null, TxnType.DEBIT, false))
    }
}

class FinanceMonthTest {
    private val dec = YearMonth.of(2026, 12)

    @Test fun startDayOneIsTheCalendarMonth() {
        assertEquals(LocalDate.of(2026, 12, 1), FinanceMonth.start(dec, 1))
        assertEquals(LocalDate.of(2026, 12, 31), FinanceMonth.last(dec, 1))
        assertEquals(dec, FinanceMonth.of(LocalDate.of(2026, 12, 31), 1))
        assertEquals(31, FinanceMonth.lengthInDays(dec, 1))
    }

    @Test fun lateStartDayIsNamedAfterTheMonthItEndsIn() {
        // Payday 25th: "December" = 25 Nov – 24 Dec.
        assertEquals(LocalDate.of(2026, 11, 25), FinanceMonth.start(dec, 25))
        assertEquals(LocalDate.of(2026, 12, 24), FinanceMonth.last(dec, 25))
        assertEquals(dec, FinanceMonth.of(LocalDate.of(2026, 11, 25), 25))
        assertEquals(YearMonth.of(2026, 11), FinanceMonth.of(LocalDate.of(2026, 11, 24), 25))
        assertEquals(YearMonth.of(2027, 1), FinanceMonth.of(LocalDate.of(2026, 12, 25), 25))
        assertEquals(9, FinanceMonth.dayIndex(LocalDate.of(2026, 12, 3), dec, 25))
        assertEquals(30, FinanceMonth.lengthInDays(dec, 25))
    }

    @Test fun earlyStartDayIsNamedAfterTheMonthItStartsIn() {
        assertEquals(LocalDate.of(2026, 12, 10), FinanceMonth.start(dec, 10))
        assertEquals(LocalDate.of(2027, 1, 9), FinanceMonth.last(dec, 10))
        assertEquals(YearMonth.of(2026, 11), FinanceMonth.of(LocalDate.of(2026, 12, 9), 10))
    }

    @Test fun yearBoundaryAndKeys() {
        assertEquals(YearMonth.of(2027, 1), FinanceMonth.of(LocalDate.of(2026, 12, 28), 28))
        assertEquals(LocalDate.of(2026, 12, 28), FinanceMonth.start(YearMonth.of(2027, 1), 28))
        assertEquals(202612, FinanceMonth.key(dec))
        assertEquals(dec, FinanceMonth.fromKey(202612))
        assertEquals(28, FinanceMonth.clampDay(31))
    }

    @Test fun monthlyLimitUsesFinanceMonth() {
        val now = ZonedDateTime.of(2026, 12, 3, 12, 0, 0, 0, ZoneId.of("Asia/Colombo"))
        val (start, end) = LimitsEngine.periodBounds(Period.MONTH, now, 25)
        assertEquals(LocalDate.of(2026, 11, 25), start.toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 25), end.toLocalDate())
        val (cs, _) = LimitsEngine.periodBounds(Period.MONTH, now)
        assertEquals(LocalDate.of(2026, 12, 1), cs.toLocalDate())
    }
}

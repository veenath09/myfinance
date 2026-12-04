package lk.myfinance.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lk.myfinance.data.BudgetKind
import lk.myfinance.data.BudgetLine
import lk.myfinance.data.Category
import lk.myfinance.data.IncomeSource
import lk.myfinance.data.Plan
import lk.myfinance.data.Settings
import lk.myfinance.data.SpendLimit
import lk.myfinance.data.Txn
import lk.myfinance.domain.BudgetMath
import lk.myfinance.domain.FinanceMonth
import lk.myfinance.domain.LimitScope
import lk.myfinance.domain.LimitStatus
import lk.myfinance.domain.LimitsEngine
import lk.myfinance.domain.Period
import lk.myfinance.domain.TxnType
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime

data class MonthSnapshot(
    val month: YearMonth,
    val today: LocalDate,
    val settings: Settings,
    val cats: Map<Long, Category>,
    val txns: List<Txn>,
    val spendByCat: Map<Long?, Long>,
    val spentMonth: Long,
    val spentToday: Long,
    val incomeReceived: Long,
    val receivedBySource: Map<Long, Long>,
    val expectedIncome: Long,
    val income: List<IncomeSource>,
    val lines: List<BudgetLine>,
    val assigned: Long,
    val spendable: Long?,
    val upcomingPlans: Long,
    val upcomingPlanList: List<Plan>,
    val safeToday: Long?,
    val daily: LimitStatus?,
    val limitStatuses: List<LimitStatus>,
    val limits: List<SpendLimit>,
)

@Composable
fun rememberSnapshot(requested: YearMonth? = null): MonthSnapshot {
    val ledger = ledger()
    val settings by ledger.settingsState.collectAsStateWithLifecycle()
    // No month asked for: the finance month today is in.
    val month = requested ?: FinanceMonth.of(LocalDate.now(ledger.zone), settings.monthStartDay)
    val monthFlow = remember(month) { ledger.txnsInMonth(month) }
    val recentFlow = remember(settings.monthStartDay) { ledger.recentTxns() }
    val budgetFlow = remember(month) { ledger.budgetFor(month) }
    val txns by monthFlow.collectAsStateWithLifecycle(emptyList())
    val recent by recentFlow.collectAsStateWithLifecycle(emptyList())
    val lines by budgetFlow.collectAsStateWithLifecycle(emptyList())
    val categories by ledger.categories.collectAsStateWithLifecycle()
    val plans by ledger.plans.collectAsStateWithLifecycle()
    val income by ledger.income.collectAsStateWithLifecycle()
    val limits by ledger.limits.collectAsStateWithLifecycle()

    return remember(month, txns, recent, lines, settings, categories, plans, income, limits) {
        val today = LocalDate.now(ledger.zone)
        val now = ZonedDateTime.now(ledger.zone)
        val cats = categories.associateBy { it.id }
        val spendTxns = txns.filter { ledger.isSpend(it, cats) }
        val spendByCat = spendTxns.groupBy { it.categoryId }.mapValues { (_, l) -> l.sumOf { ledger.toLkr(it.amountMinor, it.currency, settings) } }
        val spentMonth = spendByCat.values.sum()
        val spentToday = spendTxns.filter { ledger.dayOf(it.occurredAt) == today }.sumOf { ledger.toLkr(it.amountMinor, it.currency, settings) }

        val incomeTxns = txns.filter { t -> t.type == TxnType.CREDIT && (t.categoryId?.let { cats[it]?.isIncome } ?: true) }
        val incomeReceived = incomeTxns.sumOf { ledger.toLkr(it.amountMinor, it.currency, settings) }
        val receivedBySource = incomeTxns.filter { it.incomeSourceId != null }.groupBy { it.incomeSourceId!! }
            .mapValues { (_, l) -> l.sumOf { ledger.toLkr(it.amountMinor, it.currency, settings) } }
        val expectedIncome = income.sumOf { it.expectedMinor }

        val assigned = lines.sumOf { it.assignedMinor }
        val spendable = when {
            lines.isNotEmpty() -> lines.filter { it.kind != BudgetKind.SAVINGS }.sumOf { it.assignedMinor }
            expectedIncome > 0 -> expectedIncome
            else -> null
        }

        val sd = settings.monthStartDay
        val endOfMonth = FinanceMonth.last(month, sd)
        val upcoming = plans.filter {
            val d = LocalDate.ofEpochDay(it.dueDay)
            !d.isBefore(today) && !d.isAfter(endOfMonth)
        }
        val upcomingPlans = upcoming.sumOf { it.amountMinor }

        val items = ledger.spendItems(recent, cats, settings)
        val statuses = limits.filter { it.active }.map { LimitsEngine.status(it.toRule(), items, now, sd) }
        val daily = statuses.firstOrNull { it.rule.scope == LimitScope.TOTAL && it.rule.period == Period.DAY && it.rule.capMinor != null && it.rule.windowStartMin == null }

        val isCurrent = month == FinanceMonth.of(today, sd)
        val safe = when {
            !isCurrent -> null
            spendable != null -> BudgetMath.safeToSpendToday(
                spendable, spentMonth - spentToday, spentToday, upcomingPlans, today, daily?.effectiveCapMinor, endOfMonth,
            )
            daily != null -> daily.remainingMinor
            else -> null
        }

        MonthSnapshot(
            month, today, settings, cats, txns, spendByCat, spentMonth, spentToday, incomeReceived, receivedBySource,
            expectedIncome, income, lines, assigned, spendable, upcomingPlans, upcoming, safe, daily, statuses, limits,
        )
    }
}

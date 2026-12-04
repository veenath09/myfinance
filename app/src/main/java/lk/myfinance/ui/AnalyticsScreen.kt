package lk.myfinance.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lk.myfinance.data.Analytics
import lk.myfinance.data.BudgetKind
import lk.myfinance.data.DayTotals
import lk.myfinance.data.MonthTotals
import lk.myfinance.data.Txn
import lk.myfinance.domain.FinanceMonth
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val monthLong = DateTimeFormatter.ofPattern("MMMM yyyy")
private val monthOnly = DateTimeFormatter.ofPattern("MMMM")
private val monthShortYear = DateTimeFormatter.ofPattern("MMM yyyy")
private val dayLong = DateTimeFormatter.ofPattern("EEEE, d MMMM")
private val dayRow = DateTimeFormatter.ofPattern("EEE d")
private val dayShort = DateTimeFormatter.ofPattern("d MMM")

/** Analytics: today, the month's income and expenses, day by day, the last 12 months, and categories. */
@Composable
fun AnalyticsScreen(nav: (String) -> Unit) {
    val ledger = ledger()
    val e = MaterialTheme.ext
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now()
    val settings by ledger.settingsState.collectAsStateWithLifecycle()
    val sd = settings.monthStartDay
    val thisMonth = FinanceMonth.of(today, sd)
    var month by rememberSaveable(sd) { mutableStateOf(thisMonth) }
    var pickedDay by rememberSaveable(month) { mutableStateOf<Int?>(null) }

    // Load the 12 months ending at the chosen month (also covers "last month" for comparisons),
    // plus a month either side for incomes moved between months.
    val first = month.minusMonths(11)
    val from = FinanceMonth.start(first.minusMonths(1), sd).atStartOfDay(zone).toInstant().toEpochMilli()
    val to = FinanceMonth.endExclusive(month.plusMonths(1), sd).atStartOfDay(zone).toInstant().toEpochMilli()
    val txns by remember(from, to) { ledger.db.txns().observeBetween(from, to) }.collectAsStateWithLifecycle(emptyList())
    val cats by ledger.categories.collectAsStateWithLifecycle()
    val byId = cats.associateBy { it.id }
    val snap = rememberSnapshot(month)

    val isSpend: (Txn) -> Boolean = { ledger.isSpend(it, byId) }
    val isIncome: (Txn) -> Boolean = { ledger.isIncome(it, byId) }
    val toLkr: (Txn) -> Long = { ledger.toLkr(it.amountMinor, it.currency) }

    val monthOf: (Txn) -> YearMonth = { ledger.financeMonthOf(it, sd) }
    // A moved income is shown on its finance month's first (or last) day.
    fun daysOf(m: YearMonth) = Analytics.daily(
        txns.filter { monthOf(it) == m }, FinanceMonth.start(m, sd), FinanceMonth.endExclusive(m, sd), isSpend, isIncome, toLkr, zone,
    ) { t -> ledger.dateOf(t).coerceIn(FinanceMonth.start(m, sd), FinanceMonth.last(m, sd)) }
    val months = Analytics.monthly(txns, first, month, isSpend, isIncome, toLkr, zone, monthOf)
    val days = daysOf(month)
    val prev = month.minusMonths(1)
    val prevDays = daysOf(prev)
    val isCurrent = month == thisMonth
    val daysInMonth = FinanceMonth.lengthInDays(month, sd)
    val upTo = if (isCurrent) FinanceMonth.dayIndex(today, month, sd) else daysInMonth
    val cur = months.last()
    val dailyLimit = snap.daily?.rule?.capMinor?.takeIf { it > 0 }
    val budget = snap.lines.filter { it.kind != BudgetKind.SAVINGS }.sumOf { it.assignedMinor }.takeIf { it > 0 }

    ScreenList("Analytics") {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ month = month.minusMonths(1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous month") }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(month.format(monthLong), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    if (sd != 1) Text(monthRange(month, sd), fontSize = 12.sp, color = e.muted)
                }
                IconButton({ month = month.plusMonths(1) }, enabled = !isCurrent) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next month") }
            }
        }

        // ---- Today ----
        if (isCurrent) item {
            val t = days[upTo - 1]
            val before = days.take(upTo - 1)
            val usual = if (before.isNotEmpty()) before.sumOf { it.spent } / before.size else null
            val yesterday = before.lastOrNull()
            KCard {
                Text("Today you spent", fontSize = 13.sp, color = e.muted)
                Amount(ledger.whole(t.spent), size = 32, weight = FontWeight.Bold)
                Text(
                    "${t.payments} ${if (t.payments == 1) "payment" else "payments"}" + if (t.income > 0) " · ${ledger.whole(t.income)} came in" else "",
                    fontSize = 13.sp, color = e.muted,
                )
                snap.daily?.remainingMinor?.let { left ->
                    Text(
                        if (left >= 0) "${ledger.whole(left)} left of your daily limit" else "Over your daily limit by ${ledger.whole(-left)}",
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        color = if (left >= 0) MaterialTheme.colorScheme.primary else e.locked,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outline)
                Row(Modifier.fillMaxWidth()) {
                    Stat("Yesterday", yesterday?.let { ledger.whole(it.spent) } ?: "—", Modifier.weight(1f))
                    Stat("Your usual day", usual?.let { ledger.whole(it) } ?: "—", Modifier.weight(1f))
                }
            }
        }

        // ---- The month: income, expenses, what's left ----
        item {
            val prevSoFar = Analytics.spentByDay(prevDays, upTo)
            val spentSoFar = Analytics.spentByDay(days, upTo)
            val change = Analytics.change(spentSoFar, prevSoFar)
            KCard {
                Text(if (isCurrent) "${month.format(monthOnly)} so far" else month.format(monthOnly), fontSize = 13.sp, color = e.muted)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Stat("Income", ledger.whole(cur.income), Modifier.weight(1f), dot = e.chartIncome)
                    Stat("Expenses", ledger.whole(cur.spent), Modifier.weight(1f), dot = e.chartExpense)
                }
                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outline)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text(if (cur.kept >= 0) "Left over" else "Spent more than earned", fontSize = 12.sp, color = e.muted)
                        Amount(ledger.whole(cur.kept, showSign = true), size = 22, weight = FontWeight.Bold,
                            color = if (cur.kept >= 0) MaterialTheme.colorScheme.primary else e.locked)
                    }
                    cur.savingsRate?.let { r -> Text("${if (r >= 0) "Kept" else "Short"} ${kotlin.math.abs(r)}% of income", fontSize = 13.sp, color = e.muted) }
                }
                Text(
                    "Average ${ledger.whole(if (upTo > 0) spentSoFar / upTo else 0)} a day" +
                        when {
                            change == null -> ""
                            change == 0 -> " · same as ${prev.format(monthOnly)}"
                            isCurrent -> " · ${kotlin.math.abs(change)}% ${if (change > 0) "more" else "less"} than by ${prevDays.getOrNull(upTo - 1)?.date?.format(dayShort) ?: prev.format(DateTimeFormatter.ofPattern("MMM"))}"
                            else -> " · ${kotlin.math.abs(change)}% ${if (change > 0) "more" else "less"} than ${prev.format(monthOnly)}"
                        },
                    fontSize = 13.sp, color = e.muted, modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        // ---- Pace ----
        item {
            val now = Analytics.cumulative(days).take(upTo)
            val last = Analytics.cumulative(prevDays)
            val nowTotal = now.lastOrNull() ?: 0
            val lastSame = last.getOrNull(upTo - 1) ?: last.lastOrNull() ?: 0
            KCard {
                Text("Are you on pace?", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        nowTotal > lastSame -> "Ahead of ${prev.format(monthOnly)} by ${ledger.whole(nowTotal - lastSame)}"
                        nowTotal < lastSame -> "Behind ${prev.format(monthOnly)} by ${ledger.whole(lastSame - nowTotal)}"
                        else -> "Level with ${prev.format(monthOnly)}"
                    },
                    fontSize = 13.sp, color = e.muted,
                )
                PaceChart(
                    thisMonth = now, lastMonth = last, budget = budget, daysInMonth = daysInMonth, firstDay = FinanceMonth.start(month, sd),
                    summary = "Spending so far ${ledger.whole(nowTotal)}, ${prev.format(monthOnly)} by the same day ${ledger.whole(lastSame)}" +
                        (budget?.let { ", budget ${ledger.whole(it)}" } ?: ""),
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }

        // ---- Day by day ----
        item {
            val shown = days.take(upTo)
            val sel = pickedDay ?: (upTo - 1)
            val overDays = if (dailyLimit != null) shown.count { it.spent > dailyLimit } else 0
            KCard {
                Text("Day by day", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (dailyLimit != null) "$overDays of ${shown.size} days over your daily limit" else "Tap a day to see it",
                    fontSize = 13.sp, color = e.muted,
                )
                DailyBars(
                    days = days, limit = dailyLimit, selected = sel, onSelect = { if (it < upTo) pickedDay = it },
                    summary = "Daily spending for ${month.format(monthLong)}. Highest ${shown.maxByOrNull { it.spent }?.let { "${ledger.whole(it.spent)} on ${it.date.format(dayShort)}" } ?: "none"}.",
                    modifier = Modifier.padding(top = 12.dp),
                )
                days.getOrNull(sel)?.let { d -> DayDetail(d, txns.filter { ledger.dayOf(it.occurredAt) == d.date }, byId) }
            }
        }

        // ---- Every day, as a table ----
        item {
            val active = days.take(upTo).filter { it.spent > 0 || it.income > 0 }.reversed()
            KCard {
                Row(Modifier.fillMaxWidth()) {
                    Text("Every day", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text("Spent", fontSize = 12.sp, color = e.muted, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                    Text("Income", fontSize = 12.sp, color = e.muted, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                }
                if (active.isEmpty()) Text("Nothing yet this month.", fontSize = 13.sp, color = e.muted, modifier = Modifier.padding(top = 8.dp))
                active.forEach { d ->
                    Row(
                        Modifier.fillMaxWidth().clickable { pickedDay = d.date.dayOfMonth - 1 }.padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(if (d.date == today) "Today" else d.date.format(dayRow), fontSize = 14.sp, modifier = Modifier.weight(0.7f))
                        val over = dailyLimit != null && d.spent > dailyLimit
                        Text(if (d.spent > 0) ledger.whole(d.spent) else "—", fontSize = 14.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 1,
                            fontWeight = if (over) FontWeight.SemiBold else FontWeight.Normal)
                        Text(if (d.income > 0) "+" + ledger.whole(d.income) else "—", fontSize = 14.sp, color = if (d.income > 0) MaterialTheme.colorScheme.primary else e.muted,
                            modifier = Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 1)
                    }
                }
                if (dailyLimit != null) Text("Bold = over your daily limit", fontSize = 11.sp, color = e.muted, modifier = Modifier.padding(top = 4.dp))
            }
        }

        // ---- 12 months ----
        item {
            val withData = months.filter { it.income > 0 || it.spent > 0 }
            KCard {
                Text("Income and expenses by month", style = MaterialTheme.typography.titleMedium)
                Text("Tap a month to open it", fontSize = 13.sp, color = e.muted)
                MonthBars(
                    months = months, selected = months.lastIndex,
                    onSelect = { i -> month = months[i].month },
                    summary = "Last 12 months. " + withData.joinToString(". ") { "${it.month.format(monthOnly)}: income ${ledger.whole(it.income)}, expenses ${ledger.whole(it.spent)}" },
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
        item {
            KCard {
                Row(Modifier.fillMaxWidth()) {
                    Text("Month", fontSize = 12.sp, color = e.muted, modifier = Modifier.weight(1f))
                    Text("Income", fontSize = 12.sp, color = e.muted, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                    Text("Expenses", fontSize = 12.sp, color = e.muted, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                    Text("Left", fontSize = 12.sp, color = e.muted, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                }
                months.reversed().filter { it.income > 0 || it.spent > 0 || it.month == month }.forEach { m -> MonthRow(m, m.month == month) { month = m.month } }
            }
        }

        // ---- Categories this month vs last ----
        item {
            val now = txns.filter { isSpend(it) && monthOf(it) == month }
            val before = txns.filter { isSpend(it) && monthOf(it) == prev }
            fun totals(list: List<Txn>) = list.groupBy { it.categoryId?.let { id -> byId[id]?.name } ?: "Uncategorised" }.mapValues { (_, l) -> l.sumOf(toLkr) }
            val a = totals(now).entries.sortedByDescending { it.value }
            val b = totals(before)
            val total = a.sumOf { it.value }
            KCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Where it went", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text("Places & groups", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, modifier = Modifier.clickable { nav("spending") }.padding(4.dp))
                }
                if (a.isEmpty()) Text("No spending this month yet.", fontSize = 13.sp, color = e.muted)
                a.take(8).forEach { (name, sum) ->
                    val ch = Analytics.change(sum, b[name] ?: 0)
                    Column(Modifier.padding(top = 10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                when { ch == null -> "new"; ch > 0 -> "▲ $ch%"; ch < 0 -> "▼ ${-ch}%"; else -> "same" },
                                fontSize = 12.sp, color = e.muted, modifier = Modifier.padding(end = 10.dp),
                            )
                            Text(ledger.whole(sum), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Bar(if (total > 0) sum.toFloat() / total else 0f, e.chartExpense, Modifier.padding(top = 6.dp))
                    }
                }
                if (a.isNotEmpty()) Text("▲▼ compared with ${prev.format(monthOnly)}", fontSize = 11.sp, color = e.muted, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** Analytics shows whole rupees (or whole dollars): cents add noise to totals and averages. */
private fun lk.myfinance.data.Ledger.whole(lkrMinor: Long, showSign: Boolean = false) = fmt(Math.round(lkrMinor / 100.0) * 100, showSign)

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier, dot: androidx.compose.ui.graphics.Color? = null) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            dot?.let { Dot(it, 8.dp) }
            Text(label, fontSize = 12.sp, color = MaterialTheme.ext.muted)
        }
        Amount(value, size = 18, weight = FontWeight.Bold)
    }
}

@Composable
private fun DayDetail(d: DayTotals, dayTxns: List<Txn>, byId: Map<Long, lk.myfinance.data.Category>) {
    val ledger = ledger()
    val e = MaterialTheme.ext
    HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outline)
    Text(if (d.date == LocalDate.now()) "Today" else d.date.format(dayLong), fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Stat("Spent", ledger.whole(d.spent), Modifier.weight(1f), dot = e.chartExpense)
        Stat("Income", ledger.whole(d.income), Modifier.weight(1f), dot = e.chartIncome)
    }
    if (dayTxns.isEmpty()) Text("No transactions.", fontSize = 13.sp, color = e.muted, modifier = Modifier.padding(top = 6.dp))
    dayTxns.take(12).forEach { t -> TxnRow(t, t.categoryId?.let { byId[it] }) }
    if (dayTxns.size > 12) Text("+ ${dayTxns.size - 12} more in Transactions", fontSize = 12.sp, color = e.muted)
}

@Composable
private fun MonthRow(m: MonthTotals, selected: Boolean, onClick: () -> Unit) {
    val ledger = ledger()
    val e = MaterialTheme.ext
    val w = if (selected) FontWeight.SemiBold else FontWeight.Normal
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(m.month.format(monthShortYear), fontSize = 13.sp, fontWeight = w, modifier = Modifier.weight(1f))
        Text(Analytics.compact(m.income), fontSize = 13.sp, fontWeight = w, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        Text(Analytics.compact(m.spent), fontSize = 13.sp, fontWeight = w, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        Text((if (m.kept >= 0) "+" else "−") + Analytics.compact(kotlin.math.abs(m.kept)), fontSize = 13.sp, fontWeight = w,
            color = if (m.kept >= 0) MaterialTheme.colorScheme.primary else e.locked, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
    }
}

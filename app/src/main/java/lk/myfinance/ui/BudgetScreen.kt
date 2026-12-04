package lk.myfinance.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lk.myfinance.data.BudgetKind
import lk.myfinance.data.Category
import lk.myfinance.data.IncomeSource
import lk.myfinance.domain.BudgetMath
import lk.myfinance.domain.FinanceMonth
import lk.myfinance.domain.Pace
import java.time.YearMonth

@Composable
fun BudgetScreen(nav: (String) -> Unit) {
    val ledger = ledger()
    val settings by ledger.settingsState.collectAsStateWithLifecycle()
    val sd = settings.monthStartDay
    val current = FinanceMonth.of(java.time.LocalDate.now(ledger.zone), sd)
    var month by remember(sd) { mutableStateOf(current) }
    LaunchedEffect(month) { ledger.ensureBudget(month) }
    val snap = rememberSnapshot(month)
    val accounts by ledger.accounts.collectAsStateWithLifecycle()
    val e = MaterialTheme.ext
    var editingIncome by remember { mutableStateOf<IncomeSource?>(null) }
    var addingIncome by remember { mutableStateOf(false) }
    var editingLine by remember { mutableStateOf<Category?>(null) }
    var moving by remember { mutableStateOf<lk.myfinance.data.Txn?>(null) }
    val isCurrent = month == current

    ScreenList("") {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ month = month.minusMonths(1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous month") }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(month.format(monthFmt), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    if (sd != 1) Text(monthRange(month, sd), fontSize = 12.sp, color = MaterialTheme.ext.muted)
                }
                IconButton({ month = month.plusMonths(1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next month") }
            }
        }
        // Plans moved here from the bottom bar: bills and big purchases are part of the budget.
        item {
            KCard(onClick = { nav("plans") }, radius = 16.dp, padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Plans · bills & big purchases", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (snap.upcomingPlanList.isEmpty()) "Nothing due this month"
                            else "${snap.upcomingPlanList.size} due this month · ${ledger.fmt(snap.upcomingPlans)} held back",
                            fontSize = 12.sp, color = e.muted,
                        )
                    }
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = e.muted)
                }
            }
        }
        item {
            KCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Income this month", color = e.muted, fontSize = 13.sp)
                    Text("+ Add income", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, modifier = Modifier.clickable { addingIncome = true })
                }
                Amount(ledger.fmt(maxOf(snap.expectedIncome, snap.incomeReceived)), size = 28, weight = FontWeight.Bold)
                if (snap.income.isEmpty()) Text("Add your salary and other income so the app can plan your month.", color = e.muted, fontSize = 13.sp)
                snap.income.forEach { src ->
                    val got = snap.receivedBySource[src.id] ?: 0
                    Row(
                        Modifier.fillMaxWidth().clickable { editingIncome = src },
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Dot(if (got > 0) MaterialTheme.colorScheme.primary else e.track)
                        val acc = accounts.firstOrNull { it.id == src.accountId }
                        Text(src.name + (acc?.let { " · ${it.institution} XX${it.last4 ?: ""}" } ?: ""), fontSize = 14.sp, modifier = Modifier.weight(1f))
                        if (got > 0) Text("${ledger.fmt(got)} received", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        else Text("${ledger.fmt(src.expectedMinor)} · ~${src.expectedDay}th", color = e.muted, fontSize = 13.sp)
                    }
                }
                val unmatched = snap.incomeReceived - snap.receivedBySource.values.sum()
                if (unmatched > 0) LabeledRow("Other money in", ledger.fmt(unmatched))
                // Each payment received: tap Move to count it toward another month (e.g. salary that came early).
                val received = snap.txns.filter { t -> t.type == lk.myfinance.domain.TxnType.CREDIT && (t.categoryId?.let { snap.cats[it]?.isIncome } ?: true) }
                if (received.isNotEmpty()) {
                    SectionLabel("Received", Modifier.padding(top = 6.dp))
                    received.forEach { t ->
                        Row(
                            Modifier.fillMaxWidth().clickable { moving = t },
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(t.merchant?.let(lk.myfinance.data.Insights::pretty) ?: "Money in", fontSize = 14.sp, maxLines = 1)
                                Text(
                                    ledger.dateOf(t).format(shortDate) +
                                        if (ledger.isMoved(t)) " · moved from ${FinanceMonth.of(ledger.dateOf(t), sd).format(shortMonthFmt)}" else "",
                                    fontSize = 12.sp, color = e.muted,
                                )
                            }
                            Text(ledger.fmt(ledger.toLkr(t.amountMinor, t.currency)), fontSize = 13.sp)
                            Text("Move", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        item {
            val left = BudgetMath.leftToAssign(maxOf(snap.expectedIncome, snap.incomeReceived), snap.assigned)
            KCard(background = e.accentSoft, border = e.accentBorder, radius = 16.dp, padding = 14.dp) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                        Text(if (left >= 0) "Left to assign" else "Over-assigned", fontSize = 13.sp, color = e.muted)
                        Amount(ledger.fmt(left), size = 20, weight = FontWeight.Bold, color = if (left >= 0) MaterialTheme.colorScheme.primary else e.locked)
                    }
                    Text("Every rupee gets a job", fontSize = 12.sp, color = e.muted)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Spending plan", style = MaterialTheme.typography.titleMedium)
                Text("Spent / budgeted", fontSize = 12.sp, color = e.muted)
            }
        }
        val lineByCat = snap.lines.associateBy { it.categoryId }
        val budgetCats = snap.cats.values.filter { !it.isIncome && !it.isTransfer }.sortedBy { it.sort }
        val withBudget = budgetCats.filter { lineByCat.containsKey(it.id) || (snap.spendByCat[it.id] ?: 0) > 0 }
        if (withBudget.isEmpty()) item { Empty("No budget yet. Tap a category below to give it an amount.") }
        items(withBudget, key = { it.id }) { c ->
            val line = lineByCat[c.id]
            val spent = if (c.defaultKind == BudgetKind.SAVINGS) line?.assignedMinor ?: 0 else snap.spendByCat[c.id] ?: 0
            val budget = line?.assignedMinor ?: 0
            val pace = if (isCurrent) BudgetMath.pace(spent, budget, FinanceMonth.dayIndex(snap.today, month, sd), FinanceMonth.lengthInDays(month, sd)) else if (spent > budget) Pace.OVER else Pace.ON_TRACK
            val color = when (pace) {
                Pace.OVER -> e.locked
                Pace.AHEAD -> e.warnBar
                Pace.ON_TRACK -> if (line?.kind == BudgetKind.FIXED) e.info else MaterialTheme.colorScheme.primary
            }
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().clickable { if (c.defaultKind == BudgetKind.SAVINGS) nav("savings") else editingLine = c },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(c.name, fontSize = 14.sp)
                    when (line?.kind) {
                        BudgetKind.FIXED -> Badge("Fixed", e.muted, e.raised)
                        BudgetKind.SAVINGS -> Badge("Pay yourself first", e.muted, e.raised)
                        else -> {}
                    }
                    Text(
                        "${ledger.fmt(spent)} / ${if (budget > 0) ledger.fmt(budget) else "—"}",
                        fontSize = 13.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End,
                        color = if (pace == Pace.ON_TRACK) MaterialTheme.colorScheme.onSurface else color,
                    )
                }
                Bar(if (budget > 0) spent.toFloat() / budget else if (spent > 0) 1f else 0f, color)
            }
        }
        val others = budgetCats.filter { it !in withBudget }
        if (others.isNotEmpty()) {
            item { SectionLabel("Add a category to the plan", Modifier.fillMaxWidth()) }
            item {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    others.forEach { c -> TextButton({ editingLine = c }) { Text("+ ${c.name}") } }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Limits", { nav("limits") }, Modifier.weight(1f))
                SecondaryButton("Savings", { nav("savings") }, Modifier.weight(1f))
            }
        }
        if (isCurrent && snap.spendable != null) item {
            Text(
                "Spent ${ledger.fmt(snap.spentMonth)} of ${ledger.fmt(snap.spendable)} this month · ${java.time.temporal.ChronoUnit.DAYS.between(snap.today, FinanceMonth.last(month, sd))} days left",
                fontSize = 12.sp, color = e.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    moving?.let { MoveIncomeDialog(it) { moving = null } }
    if (addingIncome || editingIncome != null) IncomeDialog(editingIncome) { addingIncome = false; editingIncome = null }
    editingLine?.let { c -> BudgetLineDialog(month, c, snap.lines.firstOrNull { it.categoryId == c.id }?.assignedMinor) { editingLine = null } }
}

@Composable
private fun BudgetLineDialog(month: YearMonth, c: Category, current: Long?, onDismiss: () -> Unit) {
    val ledger = ledger()
    val scope = rememberCoroutineScope()
    var amount by remember { mutableStateOf(current?.let(::majorText).orEmpty()) }
    var kind by remember { mutableStateOf(c.defaultKind) }
    FormDialog(
        title = "${c.name} · ${month.format(monthFmt)}",
        onDismiss = onDismiss,
        onDelete = if (current != null) ({ scope.launch { ledger.setBudget(month, c.id, 0, kind) }; onDismiss() }) else null,
        saveEnabled = parseMoney(amount) != null,
        onSave = { scope.launch { ledger.setBudget(month, c.id, parseMoney(amount) ?: 0, kind) }; onDismiss() },
    ) {
        MoneyField(amount, { amount = it }, "Budget for the month")
        if (c.defaultKind != BudgetKind.SAVINGS) {
            ChoiceChips(listOf("Flexible", "Fixed"), if (kind == BudgetKind.FIXED) 1 else 0, { kind = if (it == 1) BudgetKind.FIXED else BudgetKind.FLEXIBLE })
            Text("Fixed: the same every month (rent, loan). Flexible: you control it (food, shopping).", fontSize = 12.sp, color = MaterialTheme.ext.muted)
        }
    }
}

@Composable
private fun IncomeDialog(src: IncomeSource?, onDismiss: () -> Unit) {
    val ledger = ledger()
    val accounts by ledger.accounts.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(src?.name ?: "Salary") }
    var amount by remember { mutableStateOf(src?.expectedMinor?.let(::majorText).orEmpty()) }
    var day by remember { mutableStateOf((src?.expectedDay ?: 25).toString()) }
    var account by remember { mutableStateOf(accounts.firstOrNull { it.id == src?.accountId }) }
    var match by remember { mutableStateOf(src?.matchText.orEmpty()) }
    val dayN = day.toIntOrNull()?.takeIf { it in 1..31 }
    FormDialog(
        title = if (src == null) "Add income" else "Edit income",
        onDismiss = onDismiss,
        onDelete = src?.let { { scope.launch { ledger.deleteIncome(it) }; onDismiss() } },
        saveEnabled = name.isNotBlank() && parseMoney(amount) != null && dayN != null,
        onSave = {
            scope.launch {
                ledger.saveIncome(
                    IncomeSource(
                        id = src?.id ?: 0, name = name.trim(), expectedMinor = parseMoney(amount)!!, expectedDay = dayN!!,
                        accountId = account?.id, matchText = match.trim().takeIf { it.isNotEmpty() },
                    ),
                )
            }
            onDismiss()
        },
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        MoneyField(amount, { amount = it }, "Expected each month")
        OutlinedTextField(day, { day = it.filter(Char::isDigit).take(2) }, label = { Text("Usually arrives on day") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Dropdown("Paid into", listOf<lk.myfinance.data.Account?>(null) + accounts, account, { it?.let { a -> "${a.institution} ${a.name}" } ?: "Any account" }, { account = it })
        OutlinedTextField(match, { match = it }, label = { Text("Text in the SMS (e.g. employer name)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Credits that match are marked as received for this income.", fontSize = 12.sp, color = MaterialTheme.ext.muted)
    }
}

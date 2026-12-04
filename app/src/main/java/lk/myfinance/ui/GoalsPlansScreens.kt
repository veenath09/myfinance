package lk.myfinance.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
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
import lk.myfinance.data.Plan
import lk.myfinance.data.PlanKind
import lk.myfinance.data.SavingsGoal
import lk.myfinance.domain.BudgetMath
import lk.myfinance.domain.GoalState
import lk.myfinance.domain.Recurrence
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
fun SavingsScreen(onBack: () -> Unit) {
    val ledger = ledger()
    val goals by ledger.goals.collectAsStateWithLifecycle()
    val snap = rememberSnapshot()
    val e = MaterialTheme.ext
    var editing by remember { mutableStateOf<SavingsGoal?>(null) }
    var adding by remember { mutableStateOf(false) }
    var topUp by remember { mutableStateOf<SavingsGoal?>(null) }
    val today = LocalDate.now()
    val saved = goals.sumOf { it.savedMinor }
    val savingsLine = snap.lines.filter { it.kind == BudgetKind.SAVINGS }.sumOf { it.assignedMinor }
    val income = maxOf(snap.expectedIncome, snap.incomeReceived)
    val needed = goals.sumOf { g -> BudgetMath.goalMonthlyNeeded(g.targetMinor, g.savedMinor, today, g.deadlineDay?.let(LocalDate::ofEpochDay)) ?: 0 }

    ScreenList("Savings", onBack = onBack, action = { TextButton({ adding = true }) { Text("+ New goal") } }) {
        item {
            KCard(padding = 18.dp) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text("Total saved", color = e.muted, fontSize = 13.sp)
                        Amount(ledger.fmt(saved), size = 22, weight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Savings rate", color = e.muted, fontSize = 13.sp)
                        Amount(if (income > 0) "${savingsLine * 100 / income}%" else "—", size = 22, weight = FontWeight.Bold)
                    }
                }
                Text(
                    if (savingsLine > 0) "${ledger.fmt(savingsLine)} a month is budgeted for savings" else "Add a Savings line in your budget to plan a monthly amount",
                    fontSize = 13.sp, color = e.muted,
                )
            }
        }
        if (goals.isEmpty()) item { Empty("No goals yet. Add an emergency fund first: 3–6 months of expenses.") }
        items(goals, key = { it.id }) { g ->
            val deadline = g.deadlineDay?.let(LocalDate::ofEpochDay)
            val state = BudgetMath.goalState(g.targetMinor, g.savedMinor, LocalDate.ofEpochDay(g.startDay), deadline, today)
            val perMonth = BudgetMath.goalMonthlyNeeded(g.targetMinor, g.savedMinor, today, deadline)
            KCard(onClick = { editing = g }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(g.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    when (state) {
                        GoalState.DONE -> Badge("Done", MaterialTheme.colorScheme.primary, e.accentSoft)
                        GoalState.ON_TRACK -> Badge("On track", MaterialTheme.colorScheme.primary, e.accentSoft)
                        GoalState.BEHIND -> Badge("Behind", e.warnText, e.warnSoft)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${ledger.fmt(g.savedMinor)} of ${ledger.fmt(g.targetMinor)}", fontSize = 13.sp)
                    deadline?.let { Text("by ${it.format(DateTimeFormatter.ofPattern("MMM yyyy"))}", fontSize = 13.sp, color = e.muted) }
                }
                Bar(g.savedMinor.toFloat() / g.targetMinor.coerceAtLeast(1), if (state == GoalState.BEHIND) e.warnBar else MaterialTheme.colorScheme.primary, height = 8.dp)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        perMonth?.let { "${ledger.fmt(it)} / month to make it" } ?: "No deadline",
                        fontSize = 12.sp, color = if (state == GoalState.BEHIND) e.warnText else e.muted, modifier = Modifier.weight(1f),
                    )
                    TextButton({ topUp = g }) { Text("+ Add money") }
                }
            }
        }
        if (savingsLine > 0 && needed > savingsLine) item {
            KCard(background = MaterialTheme.colorScheme.surfaceContainer, radius = 16.dp, padding = 14.dp) {
                Text(
                    "Your goals need ${ledger.fmt(needed)} a month but you budget ${ledger.fmt(savingsLine)}. Raise savings, push a deadline out, or lower a target.",
                    fontSize = 13.sp,
                )
            }
        }
    }
    if (adding || editing != null) GoalDialog(editing) { adding = false; editing = null }
    topUp?.let { g ->
        val scope = rememberCoroutineScope()
        var amount by remember { mutableStateOf("") }
        FormDialog("Add to ${g.name}", onDismiss = { topUp = null }, saveEnabled = parseMoney(amount) != null, onSave = {
            scope.launch { ledger.saveGoal(g.copy(savedMinor = g.savedMinor + (parseMoney(amount) ?: 0))) }
            topUp = null
        }) {
            MoneyField(amount, { amount = it }, "Amount moved to savings")
            Text("The app doesn't move money. Record what you transferred.", fontSize = 12.sp, color = MaterialTheme.ext.muted)
        }
    }
}

@Composable
private fun GoalDialog(g: SavingsGoal?, onDismiss: () -> Unit) {
    val ledger = ledger()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(g?.name ?: "Emergency fund") }
    var target by remember { mutableStateOf(g?.targetMinor?.let(::majorText).orEmpty()) }
    var saved by remember { mutableStateOf(g?.savedMinor?.let(::majorText) ?: "0") }
    var deadline by remember { mutableStateOf<LocalDate?>(g?.deadlineDay?.let(LocalDate::ofEpochDay) ?: LocalDate.now().plusMonths(12)) }
    FormDialog(
        title = if (g == null) "New goal" else "Edit goal",
        onDismiss = onDismiss,
        onDelete = g?.let { { scope.launch { ledger.deleteGoal(it) }; onDismiss() } },
        saveEnabled = name.isNotBlank() && (parseMoney(target) ?: 0) > 0 && parseMoney(saved) != null,
        onSave = {
            scope.launch {
                ledger.saveGoal(
                    SavingsGoal(
                        id = g?.id ?: 0, name = name.trim(), targetMinor = parseMoney(target)!!, savedMinor = parseMoney(saved)!!,
                        startDay = g?.startDay ?: LocalDate.now().toEpochDay(), deadlineDay = deadline?.toEpochDay(),
                    ),
                )
            }
            onDismiss()
        },
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Goal") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        MoneyField(target, { target = it }, "Target")
        MoneyField(saved, { saved = it }, "Already saved")
        DateField("Deadline", deadline, { deadline = it }, allowClear = true)
    }
}

@Composable
fun PlansScreen(onBack: (() -> Unit)? = null) {
    val ledger = ledger()
    val plans by ledger.plans.collectAsStateWithLifecycle()
    val e = MaterialTheme.ext
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<Plan?>(null) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ledger.rollOverduePlans() }
    val today = LocalDate.now()
    val endOfMonth = ledger.monthLast(ledger.currentMonth())
    val shown = when (tab) {
        1 -> plans.filter { it.kind == PlanKind.BILL }
        2 -> plans.filter { it.kind != PlanKind.BILL }
        else -> plans
    }
    val thisMonth = plans.filter { val d = LocalDate.ofEpochDay(it.dueDay); !d.isAfter(endOfMonth) }

    ScreenList("Plans", onBack = onBack, action = { TextButton({ adding = true }) { Text("+ New plan") } }) {
        item { ChoiceChips(listOf("Upcoming", "Bills", "Big purchases"), tab, { tab = it }) }
        item {
            KCard(radius = 18.dp, padding = 14.dp) {
                Text("Still to pay in ${today.format(DateTimeFormatter.ofPattern("MMMM"))}", color = e.muted, fontSize = 13.sp)
                Amount(ledger.fmt(thisMonth.sumOf { it.amountMinor }), size = 22, weight = FontWeight.Bold)
                Text("Held back from safe-to-spend", fontSize = 12.sp, color = e.muted)
            }
        }
        if (shown.isEmpty()) item { Empty("Add bills (electricity, internet, card due dates) and big purchases so they never surprise you.") }
        items(shown, key = { it.id }) { p ->
            val due = LocalDate.ofEpochDay(p.dueDay)
            val soon = !due.isAfter(today.plusDays(3))
            KCard(onClick = { editing = p }, radius = 16.dp, padding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.width(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(due.format(DateTimeFormatter.ofPattern("MMM")).uppercase(), fontSize = 11.sp, color = if (soon) e.warnText else e.muted)
                        Amount(if (due.year != today.year) "'${due.year % 100}" else "${due.dayOfMonth}", size = 20, weight = FontWeight.Bold, color = if (soon) e.warnText else androidx.compose.ui.graphics.Color.Unspecified)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        val kind = when (p.kind) { PlanKind.BILL -> "Bill"; PlanKind.PURCHASE -> "Planned purchase"; PlanKind.EVENT -> "Event" }
                        val rec = when (p.recurrence) { Recurrence.NONE -> null; Recurrence.MONTHLY -> "monthly"; Recurrence.YEARLY -> "yearly" }
                        Text(listOfNotNull(kind, rec).joinToString(" · "), fontSize = 12.sp, color = e.muted)
                    }
                    Amount(ledger.fmt(p.amountMinor), size = 15)
                }
                if (p.kind != PlanKind.BILL || due.isAfter(endOfMonth)) {
                    Bar(p.setAsideMinor.toFloat() / p.amountMinor.coerceAtLeast(1), e.info)
                    val per = BudgetMath.setAsidePerMonth(p.amountMinor, p.setAsideMinor, today, due)
                    Text("${ledger.fmt(p.setAsideMinor)} set aside · ${ledger.fmt(per)} / month to be ready", fontSize = 12.sp, color = e.muted)
                }
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton({ scope.launch { ledger.markPlanDone(p) } }) { Text(if (p.recurrence == Recurrence.NONE) "Done" else "Paid · move to next") }
                }
            }
        }
        item {
            Text(
                "You get a reminder 3 days before and on the day.",
                fontSize = 12.sp, color = e.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    if (adding || editing != null) PlanDialog(editing) { adding = false; editing = null }
}

@Composable
private fun PlanDialog(p: Plan?, onDismiss: () -> Unit) {
    val ledger = ledger()
    val cats by ledger.categories.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(p?.kind ?: PlanKind.BILL) }
    var name by remember { mutableStateOf(p?.name.orEmpty()) }
    var amount by remember { mutableStateOf(p?.amountMinor?.let(::majorText).orEmpty()) }
    var due by remember { mutableStateOf<LocalDate?>(p?.dueDay?.let(LocalDate::ofEpochDay) ?: LocalDate.now().plusDays(7)) }
    var recurrence by remember { mutableStateOf(p?.recurrence ?: Recurrence.MONTHLY) }
    var category by remember { mutableStateOf(cats.firstOrNull { it.id == p?.categoryId } ?: cats.firstOrNull { it.name == "Bills & Utilities" }) }
    var setAside by remember { mutableStateOf(p?.setAsideMinor?.let(::majorText) ?: "0") }
    var remind by remember { mutableStateOf(p?.remind ?: true) }
    FormDialog(
        title = if (p == null) "New plan" else "Edit plan",
        onDismiss = onDismiss,
        onDelete = p?.let { { scope.launch { ledger.deletePlan(it) }; onDismiss() } },
        saveEnabled = name.isNotBlank() && (parseMoney(amount) ?: 0) > 0 && due != null,
        onSave = {
            scope.launch {
                ledger.savePlan(
                    Plan(
                        id = p?.id ?: 0, kind = kind, name = name.trim(), amountMinor = parseMoney(amount)!!, dueDay = due!!.toEpochDay(),
                        recurrence = recurrence, categoryId = category?.id, setAsideMinor = parseMoney(setAside) ?: 0, remind = remind,
                    ),
                )
            }
            onDismiss()
        },
    ) {
        ChoiceChips(listOf("Bill", "Purchase", "Event"), kind.ordinal, {
            kind = PlanKind.entries[it]
            if (kind != PlanKind.BILL && p == null) recurrence = Recurrence.NONE
        })
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, placeholder = { Text(if (kind == PlanKind.BILL) "CEB electricity" else "Christmas gifts") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        MoneyField(amount, { amount = it }, if (kind == PlanKind.BILL) "Amount (estimate is fine)" else "Amount")
        DateField("Due", due, { due = it })
        Text("Repeats", fontSize = 13.sp, color = MaterialTheme.ext.muted)
        ChoiceChips(listOf("Once", "Monthly", "Yearly"), recurrence.ordinal, { recurrence = Recurrence.entries[it] })
        Dropdown("Category", cats.filter { !it.isIncome && !it.isTransfer }, category, { it.name }, { category = it })
        if (kind != PlanKind.BILL || recurrence == Recurrence.YEARLY) MoneyField(setAside, { setAside = it }, "Already set aside")
        SwitchRow("Remind me", "3 days before and on the day", remind) { remind = it }
    }
}

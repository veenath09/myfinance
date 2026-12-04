package lk.myfinance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lk.myfinance.data.Category
import lk.myfinance.data.Txn
import lk.myfinance.data.UnparsedSms
import lk.myfinance.domain.Currency
import lk.myfinance.domain.Money
import lk.myfinance.domain.TxnType
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@Composable
fun ReviewScreen(onBack: () -> Unit) {
    val ledger = ledger()
    val pending by ledger.pendingTxns.collectAsStateWithLifecycle()
    val cats by ledger.categories.collectAsStateWithLifecycle()
    val reasonNeeded by ledger.reasonNeeded.collectAsStateWithLifecycle()
    val unparsed by ledger.unparsed.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Txn?>(null) }
    var fromSms by remember { mutableStateOf<UnparsedSms?>(null) }

    ScreenList("Review", onBack = onBack) {
        if (pending.isEmpty()) item { Empty("All caught up. New bank SMS will show up here to confirm.") }
        val quick = pending.filter { it.id !in reasonNeeded }
        if (quick.size > 1) item {
            SecondaryButton("Confirm ${quick.size} with suggested categories", {
                scope.launch { ledger.confirmAll(quick.map { it.id }) }
            }, Modifier.fillMaxWidth())
        }
        items(pending, key = { it.id }) { t ->
            ReviewCard(t, cats, needsReason = t.id in reasonNeeded, onEdit = { editing = t })
        }
        if (unparsed.isNotEmpty()) {
            item { SectionLabel("Bank messages I couldn't read", Modifier.padding(top = 12.dp)) }
            items(unparsed, key = { "u${it.id}" }) { u ->
                KCard(radius = 16.dp, padding = 14.dp) {
                    Text("${u.sender} · ${u.receivedAt.toLocalDateTime().format(shortDate)}", fontSize = 12.sp, color = MaterialTheme.ext.muted)
                    Text(u.body, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton({ fromSms = u }) { Text("Add as transaction") }
                        TextButton({ scope.launch { ledger.dismissUnparsed(u) } }) { Text("Dismiss") }
                    }
                }
            }
        }
    }
    editing?.let { EditTxnDialog(it) { editing = null } }
    fromSms?.let { u ->
        AddTxnDialog(
            onDismiss = { fromSms = null },
            initialNote = u.body.take(120),
            initialAt = u.receivedAt,
            onSaved = { scope.launch { ledger.dismissUnparsed(u) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewCard(t: Txn, cats: List<Category>, needsReason: Boolean, onEdit: () -> Unit) {
    val ledger = ledger()
    val e = MaterialTheme.ext
    val scope = rememberCoroutineScope()
    var categoryId by remember(t.id) { mutableStateOf(t.categoryId) }
    var remember by remember(t.id) { mutableStateOf(t.merchantKey != null) }
    var reason by remember(t.id) { mutableStateOf("") }
    val credit = t.type == TxnType.CREDIT
    val choices = cats.filter { if (credit) it.isIncome || it.isTransfer else !it.isIncome }

    KCard(radius = 24.dp, padding = 20.dp, background = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (credit) Badge("Credit · pending", MaterialTheme.colorScheme.primary, e.accentSoft) else Badge("Debit · pending", e.warnText, e.warnSoft)
            Text(t.occurredAt.toLocalDateTime().format(java.time.format.DateTimeFormatter.ofPattern("d MMM, h:mm a")), fontSize = 12.sp, color = e.muted)
        }
        Amount(Money.format(t.amountMinor, t.currency), size = 36, weight = FontWeight.Bold)
        if (t.currency != Currency.LKR) Text("≈ ${Money.format(ledger.toLkr(t.amountMinor, t.currency), Currency.LKR)}", color = e.muted, fontSize = 13.sp)
        Text(t.merchant ?: "Unknown merchant", fontSize = 17.sp, fontWeight = FontWeight.Medium)
        t.accountLast4?.let { l4 ->
            val acc = ledger.accounts.value.firstOrNull { it.last4 == l4 }
            Text(acc?.let { "${it.institution} · ${it.name} · XX$l4" } ?: "Account XX$l4 (not added yet)", fontSize = 13.sp, color = e.muted)
        }
        t.smsBody?.let { body ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.background).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("FROM SMS · ${t.smsSender.orEmpty()}", fontSize = 11.sp, color = e.muted, fontWeight = FontWeight.SemiBold)
                Text(body, fontSize = 13.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        Text("Category", fontSize = 13.sp, color = e.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val suggested = choices.firstOrNull { it.id == t.categoryId }
            val shown = (listOfNotNull(suggested) + choices.filter { it.id != t.categoryId }).take(if (credit) 3 else 8)
            shown.forEach { c ->
                val on = c.id == categoryId
                val shape = RoundedCornerShape(18.dp)
                Text(
                    c.name,
                    Modifier.clip(shape).background(if (on) e.accentSoft else Color.Transparent)
                        .border(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
                        .clickable { categoryId = c.id }.heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 9.dp),
                    fontSize = 13.sp,
                )
            }
        }
        if (t.merchantKey != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { remember = !remember }) {
            Checkbox(remember, { remember = it }, colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary))
            Text("Always file ${t.merchant} this way", fontSize = 13.sp)
        }
        if (needsReason) {
            Text("This broke a firm or hard limit. Say why to confirm it.", color = e.warnText, fontSize = 13.sp)
            OutlinedTextField(reason, { reason = it }, label = { Text("Reason") }, modifier = Modifier.fillMaxWidth())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Not mine", { scope.launch { ledger.reject(t.id) } }, Modifier.weight(1f))
            SecondaryButton("Edit", onEdit, Modifier.weight(1f))
            PrimaryButton("Confirm", {
                scope.launch {
                    ledger.confirm(t.id, categoryId, remember, note = reason.trim().takeIf { it.isNotEmpty() }?.let { "Reason: $it" })
                    if (needsReason) ledger.logReasonForTxn(t.id, reason.trim())
                }
            }, Modifier.weight(1f), enabled = !needsReason || reason.trim().length >= 3)
        }
    }
}

@Composable
fun TransactionsScreen(onBack: () -> Unit) {
    val ledger = ledger()
    val all by remember { ledger.allTxns }.collectAsStateWithLifecycle(emptyList())
    val cats by ledger.categories.collectAsStateWithLifecycle()
    val byId = cats.associateBy { it.id }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Txn?>(null) }
    val filtered = if (query.isBlank()) all else all.filter { t ->
        val q = query.trim().uppercase()
        (t.merchant?.uppercase()?.contains(q) == true) || (t.categoryId?.let { byId[it]?.name?.uppercase()?.contains(q) } == true) ||
            (t.note?.uppercase()?.contains(q) == true)
    }
    val grouped = filtered.groupBy { ledger.dayOf(it.occurredAt) }

    ScreenList("Transactions", onBack = onBack) {
        item {
            OutlinedTextField(
                query, { query = it }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                placeholder = { Text("Search merchant, category, note") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
        }
        if (filtered.isEmpty()) item { Empty("Nothing here yet.") }
        grouped.forEach { (day, list) ->
            item(key = "d$day") {
                val spent = list.filter { ledger.isSpend(it, byId) }.sumOf { ledger.toLkr(it.amountMinor, it.currency) }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    SectionLabel(if (day == LocalDate.now()) "Today" else day.format(dayFmt))
                    if (spent > 0) Text(ledger.fmt(spent), fontSize = 12.sp, color = MaterialTheme.ext.muted)
                }
            }
            items(list, key = { it.id }) { t -> TxnRow(t, t.categoryId?.let { byId[it] }) { editing = t } }
        }
    }
    editing?.let { EditTxnDialog(it) { editing = null } }
}

@Composable
fun AddTxnDialog(
    onDismiss: () -> Unit,
    initialNote: String? = null,
    initialAt: Long? = null,
    onSaved: () -> Unit = {},
) {
    val ledger = ledger()
    val cats by ledger.categories.collectAsStateWithLifecycle()
    val accounts by ledger.accounts.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var isIncome by remember { mutableStateOf(false) }
    var amount by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(Currency.LKR) }
    var merchant by remember { mutableStateOf("") }
    var note by remember { mutableStateOf(initialNote.orEmpty()) }
    val zone = ZoneId.systemDefault()
    val initial = initialAt?.toLocalDateTime(zone)
    var date by remember { mutableStateOf(initial?.toLocalDate() ?: LocalDate.now()) }
    var time by remember { mutableStateOf(initial?.toLocalTime() ?: LocalTime.now().withSecond(0).withNano(0)) }
    val choices = cats.filter { if (isIncome) it.isIncome else !it.isIncome && !it.isTransfer }
    var category by remember(isIncome) { mutableStateOf(choices.firstOrNull { it.name == if (isIncome) "Income" else "Other" }) }
    var account by remember { mutableStateOf(accounts.firstOrNull { it.type == lk.myfinance.data.AccountType.CASH }) }
    val minor = parseMoney(amount)

    FormDialog(
        title = if (isIncome) "Add income" else "Add expense",
        onDismiss = onDismiss,
        saveEnabled = minor != null && minor > 0,
        onSave = {
            scope.launch {
                ledger.addManual(
                    if (isIncome) TxnType.CREDIT else TxnType.DEBIT, minor!!, currency, account?.id,
                    merchant, category?.id, note.trim().takeIf { it.isNotEmpty() },
                    date.atTime(time).atZone(zone).toInstant().toEpochMilli(),
                )
                onSaved()
            }
            onDismiss()
        },
    ) {
        ChoiceChips(listOf("Expense", "Income"), if (isIncome) 1 else 0, { isIncome = it == 1 })
        ChoiceChips(Currency.entries.map { it.name }, currency.ordinal, { currency = Currency.entries[it] })
        MoneyField(amount, { amount = it }, "Amount", prefix = currency.name)
        OutlinedTextField(merchant, { merchant = it }, label = { Text(if (isIncome) "From" else "Where / what") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Dropdown("Category", choices, category, { it.name }, { category = it })
        Dropdown("Account", listOf<lk.myfinance.data.Account?>(null) + accounts, account, { it?.let { a -> "${a.institution} ${a.name}" } ?: "None" }, { account = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateField("Date", date, { it?.let { d -> date = d } }, Modifier.weight(1f))
            TimeField("Time", time, { time = it }, Modifier.weight(1f))
        }
        OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun EditTxnDialog(t: Txn, onDismiss: () -> Unit) {
    val ledger = ledger()
    val cats by ledger.categories.collectAsStateWithLifecycle()
    val accounts by ledger.accounts.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var amount by remember { mutableStateOf(majorText(t.amountMinor)) }
    var merchant by remember { mutableStateOf(t.merchant.orEmpty()) }
    var note by remember { mutableStateOf(t.note.orEmpty()) }
    var category by remember { mutableStateOf(cats.firstOrNull { it.id == t.categoryId }) }
    var account by remember { mutableStateOf(accounts.firstOrNull { it.id == t.accountId }) }
    var rememberRule by remember { mutableStateOf(false) }
    var countsToward by remember { mutableStateOf(ledger.financeMonthOf(t)) }
    val minor = parseMoney(amount)
    val natural = lk.myfinance.domain.FinanceMonth.of(ledger.dateOf(t), ledger.monthStartDay)

    FormDialog(
        title = "Edit transaction",
        onDismiss = onDismiss,
        saveEnabled = minor != null && minor > 0,
        onDelete = { scope.launch { ledger.reject(t.id) }; onDismiss() },
        onSave = {
            scope.launch {
                ledger.updateTxn(
                    t.copy(
                        amountMinor = minor!!, merchant = merchant.trim().takeIf { it.isNotEmpty() },
                        note = note.trim().takeIf { it.isNotEmpty() }, categoryId = category?.id, accountId = account?.id,
                        accountLast4 = account?.last4 ?: t.accountLast4,
                        financeMonth = countsToward.takeIf { it != natural }?.let(lk.myfinance.domain.FinanceMonth::key),
                    ),
                )
                if (rememberRule) ledger.confirm(t.id, category?.id, rememberMerchant = true)
            }
            onDismiss()
        },
    ) {
        MoneyField(amount, { amount = it }, "Amount", prefix = t.currency.name)
        OutlinedTextField(merchant, { merchant = it }, label = { Text("Merchant") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Dropdown("Category", cats, category, { it.name }, { category = it })
        Dropdown("Account", listOf<lk.myfinance.data.Account?>(null) + accounts, account, { it?.let { a -> "${a.institution} ${a.name}" } ?: "None" }, { account = it })
        OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
        if (t.type == TxnType.CREDIT) CountsTowardPicker(natural, countsToward) { countsToward = it }
        if (t.merchantKey != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { rememberRule = !rememberRule }) {
            Checkbox(rememberRule, { rememberRule = it })
            Text("Always file this merchant here", fontSize = 13.sp)
        }
        t.smsBody?.let { Text(it, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.ext.muted) }
    }
}

/**
 * Which finance month money in counts toward: the month before, its own month, or the month after.
 * Used for a salary that lands a few days early or late.
 */
@Composable
fun CountsTowardPicker(natural: java.time.YearMonth, selected: java.time.YearMonth, onSelect: (java.time.YearMonth) -> Unit) {
    val ledger = ledger()
    val options = listOf(natural.minusMonths(1), natural, natural.plusMonths(1))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Counts toward", fontSize = 13.sp, color = MaterialTheme.ext.muted)
        ChoiceChips(options.map { it.format(shortMonthFmt) }, options.indexOf(selected).coerceAtLeast(0), { onSelect(options[it]) })
        val range = if (ledger.monthStartDay != 1) " (${monthRange(selected, ledger.monthStartDay)})" else ""
        Text(
            (if (selected == natural) "Its own month: " else "Moved to ") + selected.format(monthFmt) + range,
            fontSize = 12.sp, color = MaterialTheme.ext.muted,
        )
    }
}

/** Move one income to another finance month. Nothing else changes. */
@Composable
fun MoveIncomeDialog(t: Txn, onDismiss: () -> Unit) {
    val ledger = ledger()
    val scope = rememberCoroutineScope()
    val natural = lk.myfinance.domain.FinanceMonth.of(ledger.dateOf(t), ledger.monthStartDay)
    var selected by remember { mutableStateOf(ledger.financeMonthOf(t)) }
    FormDialog(
        title = "Move income",
        onDismiss = onDismiss,
        onSave = { scope.launch { ledger.setFinanceMonth(t.id, selected) }; onDismiss() },
    ) {
        Text(
            "${t.merchant?.let(lk.myfinance.data.Insights::pretty) ?: "Money in"} · ${ledger.fmt(ledger.toLkr(t.amountMinor, t.currency))} · ${ledger.dateOf(t).format(shortDate)}",
            fontWeight = FontWeight.SemiBold,
        )
        CountsTowardPicker(natural, selected) { selected = it }
    }
}

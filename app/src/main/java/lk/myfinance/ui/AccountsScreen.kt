package lk.myfinance.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lk.myfinance.data.Account
import lk.myfinance.data.AccountType
import lk.myfinance.domain.Currency
import lk.myfinance.domain.Money

@Composable
fun AccountsScreen() {
    val ledger = ledger()
    val accounts by ledger.accounts.collectAsStateWithLifecycle()
    val settings by ledger.settingsState.collectAsStateWithLifecycle()
    val e = MaterialTheme.ext
    var editing by remember { mutableStateOf<Account?>(null) }
    var adding by remember { mutableStateOf(false) }

    val inLkr = accounts.map { it to ledger.toLkr(it.balanceMinor, it.currency, settings) }
    val assets = inLkr.filter { it.second > 0 }.sumOf { it.second }
    val owed = -inLkr.filter { it.second < 0 }.sumOf { it.second }

    ScreenList("My accounts", action = { TextButton({ adding = true }) { Text("+ Add account") } }) {
        item {
            KCard(padding = 18.dp) {
                Text("Net worth", color = e.muted, fontSize = 13.sp)
                Amount(ledger.fmt(assets - owed), size = 30, weight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Assets ${ledger.fmt(assets)}", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                    Text("Owed ${ledger.fmt(owed)}", color = e.warnText, fontSize = 13.sp)
                }
            }
        }
        if (accounts.isEmpty()) item {
            Empty("Add your bank accounts and cards. The last 4 digits let the app match each SMS to the right account.")
        }
        val groups = accounts.groupBy {
            when (it.type) {
                AccountType.BANK, AccountType.DEPOSIT -> "Bank accounts"
                AccountType.CARD -> "Cards"
                AccountType.WALLET, AccountType.CASH -> "Cash & wallets"
            }
        }
        groups.forEach { (label, list) ->
            item(key = label) { SectionLabel(label) }
            items(list, key = { it.id }) { a -> AccountCard(a) { editing = a } }
        }
    }
    if (adding || editing != null) AccountDialog(editing) { adding = false; editing = null }
}

@Composable
private fun AccountCard(a: Account, onClick: () -> Unit) {
    val ledger = ledger()
    val e = MaterialTheme.ext
    KCard(onClick = onClick, radius = 16.dp, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val (icon, tint) = when (a.type) {
                AccountType.BANK -> Icons.Outlined.AccountBalance to e.info
                AccountType.DEPOSIT -> Icons.Outlined.Savings to MaterialTheme.colorScheme.primary
                AccountType.CARD -> Icons.Outlined.CreditCard to e.locked
                AccountType.WALLET -> Icons.Outlined.AccountBalanceWallet to e.warn
                AccountType.CASH -> Icons.Outlined.Payments to MaterialTheme.colorScheme.primary
            }
            IconTile(icon, tint)
            Column(Modifier.weight(1f)) {
                Text("${a.institution} · ${a.name}", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                val updated = a.balanceUpdatedAt?.let { " · updated ${it.toLocalDateTime().format(shortDate)}" }.orEmpty()
                Text(
                    listOfNotNull(a.last4?.let { "XX$it" }, if (a.trackSms) "from SMS" else "manual").joinToString(" · ") + updated,
                    fontSize = 12.sp, color = e.muted,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Amount(Money.format(a.balanceMinor, a.currency), size = 15, color = if (a.balanceMinor < 0) e.warnText else androidx.compose.ui.graphics.Color.Unspecified)
                if (a.currency != Currency.LKR) Text("≈ ${ledger.fmt(ledger.toLkr(a.balanceMinor, a.currency))}", fontSize = 11.sp, color = e.muted)
            }
        }
        if (a.type == AccountType.CARD && a.creditLimitMinor != null && a.creditLimitMinor > 0) {
            val used = (-a.balanceMinor).coerceAtLeast(0)
            Bar(used.toFloat() / a.creditLimitMinor, e.locked)
            Text(
                "${(used * 100 / a.creditLimitMinor)}% of ${Money.format(a.creditLimitMinor, a.currency)} limit used" +
                    (a.dueDay?.let { " · due on the ${it}th" } ?: ""),
                fontSize = 12.sp, color = e.muted,
            )
        }
    }
}

@Composable
fun AccountDialog(a: Account?, onDismiss: () -> Unit) {
    val ledger = ledger()
    val scope = rememberCoroutineScope()
    var type by remember { mutableStateOf(a?.type ?: AccountType.BANK) }
    var institution by remember { mutableStateOf(a?.institution ?: "Commercial Bank") }
    var name by remember { mutableStateOf(a?.name ?: "Savings") }
    var last4 by remember { mutableStateOf(a?.last4.orEmpty()) }
    var currency by remember { mutableStateOf(a?.currency ?: Currency.LKR) }
    var balance by remember { mutableStateOf(a?.let { majorText(kotlin.math.abs(it.balanceMinor)) }.orEmpty()) }
    var trackSms by remember { mutableStateOf(a?.trackSms ?: true) }
    var inBudget by remember { mutableStateOf(a?.includeInBudget ?: true) }
    var creditLimit by remember { mutableStateOf(a?.creditLimitMinor?.let(::majorText).orEmpty()) }
    var dueDay by remember { mutableStateOf(a?.dueDay?.toString().orEmpty()) }
    val banks = listOf("Bank of Ceylon", "Commercial Bank", "HNB", "Sampath Bank", "People's Bank", "NSB", "NDB", "Seylan", "DFCC", "Nations Trust", "Pan Asia", "Amana", "Cargills Bank", "HSBC", "Standard Chartered", "Other")
    val types = listOf(AccountType.BANK, AccountType.CARD, AccountType.WALLET, AccountType.CASH, AccountType.DEPOSIT)
    val typeNames = listOf("Bank", "Card", "Wallet", "Cash", "Deposit")
    val bal = if (balance.isBlank()) 0L else parseMoney(balance)

    FormDialog(
        title = if (a == null) "Add account" else "Edit account",
        onDismiss = onDismiss,
        onDelete = a?.let { { scope.launch { ledger.saveAccount(it.copy(archived = true)) }; onDismiss() } },
        saveEnabled = name.isNotBlank() && bal != null && (last4.isEmpty() || last4.length == 4),
        onSave = {
            val signed = if (type == AccountType.CARD) -(bal ?: 0) else (bal ?: 0)
            scope.launch {
                ledger.saveAccount(
                    (a ?: Account(name = "", institution = "", type = type, last4 = null)).copy(
                        name = name.trim(), institution = if (type == AccountType.CASH) "Cash" else institution, type = type,
                        last4 = last4.takeIf { it.length == 4 }, currency = currency, balanceMinor = signed,
                        balanceUpdatedAt = System.currentTimeMillis(), trackSms = trackSms && type != AccountType.CASH,
                        includeInBudget = inBudget, creditLimitMinor = parseMoney(creditLimit),
                        dueDay = dueDay.toIntOrNull()?.takeIf { it in 1..31 },
                    ),
                )
            }
            onDismiss()
        },
    ) {
        Dropdown("Type", types, type, { typeNames[types.indexOf(it)] }, { type = it; if (it == AccountType.CASH) name = "Cash wallet" })
        if (type != AccountType.CASH) Dropdown("Bank or provider", banks, institution.takeIf { it in banks } ?: "Other", { it }, { institution = it })
        if (type != AccountType.CASH && institution !in banks) {
            OutlinedTextField(institution, { institution = it }, label = { Text("Provider name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        OutlinedTextField(name, { name = it }, label = { Text("Nickname") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (type != AccountType.CASH) OutlinedTextField(
            last4, { last4 = it.filter(Char::isDigit).take(4) }, label = { Text("Last 4 digits") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            supportingText = { Text("Used to match SMS to this account") },
        )
        ChoiceChips(Currency.entries.map { it.name }, currency.ordinal, { currency = Currency.entries[it] })
        MoneyField(balance, { balance = it }, if (type == AccountType.CARD) "Amount owed now" else "Current balance", prefix = currency.name)
        if (type == AccountType.CARD) {
            MoneyField(creditLimit, { creditLimit = it }, "Credit limit", prefix = currency.name)
            OutlinedTextField(dueDay, { dueDay = it.filter(Char::isDigit).take(2) }, label = { Text("Payment due day") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        if (type != AccountType.CASH) SwitchRow("Track from SMS", if (last4.length == 4) "Match messages ending in $last4" else "Needs the last 4 digits", trackSms) { trackSms = it }
        SwitchRow("Include in budget", "Spending counts toward limits", inBudget) { inBudget = it }
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            subtitle?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.ext.muted) }
        }
        Switch(checked, onChange)
    }
}

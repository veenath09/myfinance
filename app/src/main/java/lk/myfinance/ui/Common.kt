package lk.myfinance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalGroceryStore
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import lk.myfinance.app
import lk.myfinance.data.Category
import lk.myfinance.data.Ledger
import lk.myfinance.data.Txn
import lk.myfinance.data.TxnStatus
import lk.myfinance.domain.Money
import lk.myfinance.domain.TxnType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun ledger(): Ledger = LocalContext.current.app.ledger

val dayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, d MMM")
val shortDate: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")
val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")
val monthFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")
val shortMonthFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM")

/** "25 Nov – 24 Dec" for a finance month. */
fun monthRange(m: java.time.YearMonth, startDay: Int): String =
    "${lk.myfinance.domain.FinanceMonth.start(m, startDay).format(shortDate)} – ${lk.myfinance.domain.FinanceMonth.last(m, startDay).format(shortDate)}"

fun Long.toLocalDateTime(zone: ZoneId = ZoneId.systemDefault()) = Instant.ofEpochMilli(this).atZone(zone).toLocalDateTime()

fun categoryIcon(name: String?): ImageVector = when (name) {
    "Rent" -> Icons.Outlined.Home
    "Savings" -> Icons.Outlined.Savings
    "Groceries" -> Icons.Outlined.LocalGroceryStore
    "Food & Dining" -> Icons.Outlined.Restaurant
    "Transport" -> Icons.Outlined.DirectionsCar
    "Bills & Utilities" -> Icons.Outlined.Bolt
    "Subscriptions" -> Icons.Outlined.Subscriptions
    "Shopping" -> Icons.Outlined.ShoppingBag
    "Health" -> Icons.Outlined.LocalHospital
    "Entertainment" -> Icons.Outlined.Movie
    "Travel" -> Icons.Outlined.Flight
    "Education" -> Icons.Outlined.School
    "EMI/Loans" -> Icons.Outlined.AccountBalance
    "Insurance" -> Icons.Outlined.HealthAndSafety
    "Income" -> Icons.AutoMirrored.Outlined.TrendingUp
    "Transfers" -> Icons.Outlined.SwapHoriz
    "Cash withdrawal" -> Icons.Outlined.Payments
    else -> Icons.Outlined.Category
}

@Composable
fun IconTile(icon: ImageVector, tint: Color, bg: Color = MaterialTheme.ext.raised) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun TxnRow(t: Txn, category: Category?, onClick: (() -> Unit)? = null) {
    val ledger = ledger()
    val e = MaterialTheme.ext
    val credit = t.type == TxnType.CREDIT
    val isTransfer = category?.isTransfer == true || t.type == TxnType.TRANSFER
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            credit && !isTransfer -> IconTile(Icons.Outlined.ArrowDownward, MaterialTheme.colorScheme.primary, e.accentSoft)
            else -> IconTile(categoryIcon(category?.name), if (t.status == TxnStatus.PENDING) e.warn else e.info)
        }
        Column(Modifier.weight(1f)) {
            Text(t.merchant?.let { lk.myfinance.data.Insights.pretty(it) } ?: category?.name ?: if (credit) "Credit" else "Debit", fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val bits = listOfNotNull(
                category?.name,
                t.accountLast4?.let { "XX$it" },
                t.occurredAt.toLocalDateTime().format(DateTimeFormatter.ofPattern("d MMM, h:mm a")),
                if (t.status == TxnStatus.PENDING) "Pending" else null,
            )
            Text(bits.joinToString(" · "), fontSize = 12.sp, color = e.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val lkr = ledger.toLkr(t.amountMinor, t.currency)
        Column(horizontalAlignment = Alignment.End) {
            Amount(ledger.fmt(if (credit) lkr else -lkr, showSign = credit), size = 14, color = if (credit && !isTransfer) MaterialTheme.colorScheme.primary else Color.Unspecified)
            if (t.currency != ledger.settingsState.value.displayCurrency) {
                Text(Money.format(t.amountMinor, t.currency), fontSize = 11.sp, color = e.muted)
            }
        }
    }
}

/** Standard screen: back arrow + title + optional action, then a scrolling list. */
@Composable
fun ScreenList(
    title: String,
    onBack: (() -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = if (onBack != null) 4.dp else 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            action?.invoke()
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun Empty(text: String) {
    Text(text, color = MaterialTheme.ext.muted, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp))
}

@Composable
fun LabeledRow(label: String, value: String, valueColor: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MaterialTheme.ext.muted, fontSize = 14.sp)
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = valueColor)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Dropdown(label: String, options: List<T>, selected: T?, display: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = selected?.let(display) ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(display(o)) }, onClick = { onSelect(o); open = false })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, date: LocalDate?, onChange: (LocalDate?) -> Unit, modifier: Modifier = Modifier, allowClear: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(
            value = date?.format(DateTimeFormatter.ofPattern("d MMM yyyy")) ?: "None",
            onValueChange = {}, readOnly = true, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        )
        Box(Modifier.matchParentSize().clickable { open = true })
    }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = (date ?: LocalDate.now()).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                }) { Text("OK") }
            },
            dismissButton = {
                Row {
                    if (allowClear) TextButton({ onChange(null); open = false }) { Text("Clear") }
                    TextButton({ open = false }) { Text("Cancel") }
                }
            },
        ) { DatePicker(state) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeField(label: String, time: LocalTime?, onChange: (LocalTime) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(time?.format(timeFmt) ?: "—", {}, readOnly = true, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
        Box(Modifier.matchParentSize().clickable { open = true })
    }
    if (open) {
        val state = rememberTimePickerState(time?.hour ?: 23, time?.minute ?: 0, false)
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton({ onChange(LocalTime.of(state.hour, state.minute)); open = false }) { Text("OK") } },
            dismissButton = { TextButton({ open = false }) { Text("Cancel") } },
            text = { TimePicker(state) },
        )
    }
}

/** Simple full-screen-ish form dialog with Save / Cancel. */
@Composable
fun FormDialog(
    title: String,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    saveEnabled: Boolean = true,
    onDelete: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        },
        confirmButton = { TextButton(onSave, enabled = saveEnabled) { Text("Save") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.width(4.dp))
                TextButton(onDismiss) { Text("Cancel") }
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}

fun parseMoney(text: String): Long? = Money.parseMajor(text)
fun majorText(minor: Long): String = if (minor % 100 == 0L) (minor / 100).toString() else "%d.%02d".format(minor / 100, minor % 100)

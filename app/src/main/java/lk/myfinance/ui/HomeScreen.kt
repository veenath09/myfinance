package lk.myfinance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lk.myfinance.domain.Currency
import lk.myfinance.domain.Money
import java.time.LocalTime

@Composable
fun HomeScreen(nav: (String) -> Unit) {
    val ledger = ledger()
    val snap = rememberSnapshot()
    val pending by ledger.pendingTxns.collectAsStateWithLifecycle()
    val recent by remember { ledger.db.txns().observeRecent(6) }.collectAsStateWithLifecycle(emptyList())
    val groups by ledger.groups.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val e = MaterialTheme.ext
    var adding by remember { mutableStateOf(false) }
    val s = snap.settings

    Box(Modifier.fillMaxSize()) {
        ScreenList(title = "") {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(snap.today.format(dayFmt), color = e.muted, fontSize = 13.sp)
                        val h = LocalTime.now().hour
                        Text(
                            when { h < 12 -> "Good morning"; h < 17 -> "Good afternoon"; else -> "Good evening" },
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                    CurrencyToggle(s.displayCurrency) { c -> scope.launch { ledger.settings.setCurrency(c) } }
                }
            }
            item { SafeToSpendCard(snap, nav) }
            if (pending.isNotEmpty()) item {
                val shape = RoundedCornerShape(16.dp)
                Row(
                    Modifier.fillMaxWidth().clip(shape).background(e.warnSoft).border(1.dp, e.warnBorder, shape)
                        .clickable { nav("review") }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(18.dp)).background(e.warn), contentAlignment = Alignment.Center) {
                        Text("${pending.size}", color = e.onWarn, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Transactions to confirm", fontWeight = FontWeight.SemiBold)
                        Text("Found in your SMS", fontSize = 12.sp, color = e.warnText)
                    }
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = e.warn)
                }
            }
            val shown = snap.limitStatuses.filter { it != snap.daily }.sortedByDescending { it.fraction }.take(4)
            if (shown.isNotEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Limits", style = MaterialTheme.typography.titleMedium)
                        Text("See all", color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { nav("limits") })
                    }
                }
                items(shown.chunked(2)) { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { st ->
                            KCard(Modifier.weight(1f), onClick = { nav("limits") }, radius = 16.dp, padding = 14.dp) {
                                Text(st.rule.name, fontSize = 13.sp, color = e.muted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                if (st.rule.capMinor == 0L && st.rule.countCap == null) {
                                    // A zero cap is a "no spending" rule, usually in a time window.
                                    Amount(if (st.spentMinor > 0) "Broken" else "Kept", size = 16, color = if (st.spentMinor > 0) e.locked else Color.Unspecified)
                                    Text(windowText(st.rule) ?: "No spending", fontSize = 12.sp, color = e.muted, maxLines = 1)
                                } else {
                                    Amount(
                                        if (st.rule.capMinor != null) ledger.fmt(st.spentMinor) else "${st.count} ${if (st.count == 1) "time" else "times"}",
                                        size = 16,
                                    )
                                    Text(
                                        st.effectiveCapMinor?.let { "of ${ledger.fmt(it)}" } ?: "of ${st.rule.countCap}",
                                        fontSize = 12.sp, color = e.muted,
                                    )
                                }
                                Bar(st.fraction.toFloat(), limitColor(st.fraction, st.breached))
                            }
                        }
                        if (pair.size == 1) Box(Modifier.weight(1f))
                    }
                }
            }
            // Where your money goes: top places this month, plus your biggest group.
            val spends = snap.txns.filter { ledger.isSpend(it, snap.cats) }
            val places = lk.myfinance.data.Insights.byPlace(spends) { ledger.toLkr(it.amountMinor, it.currency) }
            if (places.isNotEmpty()) item {
                val topGroup = lk.myfinance.data.Insights.byGroup(groups, places).firstOrNull { it.totalMinor > 0 }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Where it went", style = MaterialTheme.typography.titleMedium)
                    Text("See all", color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { nav("spending") })
                }
                KCard(Modifier.padding(top = 10.dp), onClick = { nav("spending") }, radius = 16.dp, padding = 14.dp) {
                    topGroup?.let { g ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(g.group.name, fontWeight = FontWeight.SemiBold)
                            Amount(ledger.fmt(g.totalMinor), size = 15)
                        }
                    }
                    places.take(3).forEach { p ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${p.name} · ${p.count}×", fontSize = 13.sp, color = e.muted, maxLines = 1, modifier = Modifier.weight(1f))
                            Text(ledger.fmt(p.totalMinor), fontSize = 13.sp)
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Recent", style = MaterialTheme.typography.titleMedium)
                    Text("All transactions", color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { nav("transactions") })
                }
            }
            if (recent.isEmpty()) item { Empty("No transactions yet. They appear here as bank SMS arrive, or add one with +.") }
            items(recent, key = { it.id }) { t -> TxnRow(t, t.categoryId?.let { snap.cats[it] }) { nav("transactions") } }
        }
        FloatingActionButton(
            onClick = { adding = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            shape = RoundedCornerShape(18.dp),
        ) { Icon(Icons.Outlined.Add, "Add expense manually") }
    }
    if (adding) AddTxnDialog(onDismiss = { adding = false })
}

@Composable
fun limitColor(fraction: Double, breached: Boolean): Color {
    val e = MaterialTheme.ext
    return when {
        breached -> e.locked
        fraction >= 0.7 -> e.warnBar
        else -> MaterialTheme.colorScheme.primary
    }
}

@Composable
fun CurrencyToggle(current: Currency, onPick: (Currency) -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.clip(shape).background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.outline, shape).padding(3.dp),
    ) {
        Currency.entries.forEach { c ->
            val on = c == current
            Box(
                Modifier.clip(RoundedCornerShape(19.dp))
                    .background(if (on) MaterialTheme.colorScheme.onBackground else Color.Transparent)
                    .clickable { onPick(c) }
                    .heightIn(min = 38.dp)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(c.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) MaterialTheme.colorScheme.background else MaterialTheme.ext.muted)
            }
        }
    }
}

@Composable
private fun SafeToSpendCard(snap: MonthSnapshot, nav: (String) -> Unit) {
    val ledger = ledger()
    val e = MaterialTheme.ext
    val s = snap.settings
    val daily = snap.daily
    KCard(radius = 24.dp, padding = 20.dp, onClick = { nav("budget") }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            val fraction = daily?.fraction?.toFloat() ?: snap.spendable?.let { if (it > 0) snap.spentMonth.toFloat() / it else 0f } ?: 0f
            val color = limitColor(fraction.toDouble(), daily?.breached == true)
            Ring(fraction, color, Modifier.size(116.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Amount("${(fraction * 100).toInt().coerceAtMost(999)}%", size = 22, weight = FontWeight.Bold)
                    Text(if (daily != null) "of today" else "of month", fontSize = 11.sp, color = e.muted)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Safe to spend today", fontSize = 13.sp, color = e.muted)
                val safe = snap.safeToday
                if (safe == null) {
                    Text("Set a budget or daily limit", fontWeight = FontWeight.SemiBold)
                } else {
                    // Never show a negative "safe" amount: show zero and say how far over you are.
                    val shown = Money.convert(maxOf(safe, 0), Currency.LKR, s.displayCurrency, s.lkrPerUsd).let { if (s.displayCurrency == Currency.LKR) it / 100 * 100 else it }
                    val color = if (safe <= 0) e.locked else MaterialTheme.colorScheme.primary
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Amount(Money.symbol(s.displayCurrency).trim(), size = 15, color = color, weight = FontWeight.Bold)
                        Amount(Money.number(shown, s.displayCurrency), size = 28, color = color, weight = FontWeight.Bold)
                    }
                    if (safe < 0) Text("Over by ${ledger.fmt((-safe + 99) / 100 * 100)}", fontSize = 13.sp, color = e.locked, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    if (daily != null) "${ledger.fmt(daily.spentMinor)} spent of ${ledger.fmt(daily.effectiveCapMinor ?: 0)}"
                    else "${ledger.fmt(snap.spentToday)} spent today",
                    fontSize = 13.sp, color = e.muted,
                )
                if (daily != null && daily.rolloverMinor > 0) Text("+${ledger.fmt(daily.rolloverMinor)} rolled over", fontSize = 12.sp, color = e.muted)
            }
        }
    }
}

/** "11 PM – 5 AM" for limits that only apply in a time window. */
internal fun windowText(r: lk.myfinance.domain.LimitRule): String? {
    val a = r.windowStartMin ?: return null
    val b = r.windowEndMin ?: return null
    fun t(m: Int): String {
        val h = m / 60; val mm = m % 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        return if (mm == 0) "$h12 ${if (h < 12) "AM" else "PM"}" else "$h12:${mm.toString().padStart(2, '0')} ${if (h < 12) "AM" else "PM"}"
    }
    return "${t(a)} – ${t(b)}"
}

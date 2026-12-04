package lk.myfinance.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lk.myfinance.data.GroupTotal
import lk.myfinance.data.Insights
import lk.myfinance.data.MerchantGroup
import lk.myfinance.data.PlaceTotal
import lk.myfinance.data.Txn
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class Span(val label: String) { THIS_MONTH("This month"), LAST_MONTH("Last month"), THREE_MONTHS("3 months"), THIS_YEAR("This year") }

/** Month spans follow the finance month ([startDay]); "This year" is the calendar year. */
private fun Span.range(startDay: Int, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> {
    val m = lk.myfinance.domain.FinanceMonth.of(today, startDay)
    fun start(ym: java.time.YearMonth) = lk.myfinance.domain.FinanceMonth.start(ym, startDay)
    val (from, to) = when (this) {
        Span.THIS_MONTH -> start(m) to start(m.plusMonths(1))
        Span.LAST_MONTH -> start(m.minusMonths(1)) to start(m)
        Span.THREE_MONTHS -> start(m.minusMonths(2)) to start(m.plusMonths(1))
        Span.THIS_YEAR -> today.withDayOfYear(1) to today.withDayOfYear(1).plusYears(1)
    }
    return from.atStartOfDay(zone).toInstant().toEpochMilli() to to.atStartOfDay(zone).toInstant().toEpochMilli()
}

private val shortDay = DateTimeFormatter.ofPattern("d MMM")

/** Where your money goes: totals per place, per group of places (e.g. Ride apps) and per category. */
@Composable
fun SpendingScreen(onBack: () -> Unit) {
    val ledger = ledger()
    val e = MaterialTheme.ext
    var span by rememberSaveable { mutableStateOf(Span.THIS_MONTH) }
    var tab by rememberSaveable { mutableStateOf(0) }
    val startDay = ledger.settingsState.collectAsStateWithLifecycle().value.monthStartDay
    val (from, to) = remember(span, startDay) { span.range(startDay) }
    val txns by remember(from, to) { ledger.db.txns().observeBetween(from, to) }.collectAsStateWithLifecycle(emptyList())
    val allTxns by remember { ledger.allTxns }.collectAsStateWithLifecycle(emptyList())
    val cats by ledger.categories.collectAsStateWithLifecycle()
    val groups by ledger.groups.collectAsStateWithLifecycle()
    val byId = cats.associateBy { it.id }

    val toLkr: (Txn) -> Long = { ledger.toLkr(it.amountMinor, it.currency) }
    val spends = txns.filter { ledger.isSpend(it, byId) }
    val total = spends.sumOf(toLkr)
    val places = Insights.byPlace(spends, toLkr)
    val groupTotals = Insights.byGroup(groups, places)
    // Every place you've ever spent at, so a group can include places with nothing this period.
    val knownPlaces = remember(allTxns, cats) {
        Insights.byPlace(allTxns.filter { ledger.isSpend(it, byId) }, toLkr).filter { it.key != Insights.UNKNOWN }
    }

    var openPlace by remember { mutableStateOf<PlaceTotal?>(null) }
    var editGroup by remember { mutableStateOf<GroupDraft?>(null) }

    ScreenList("Where your money goes", onBack = onBack) {
        item {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                ChoiceChips(Span.entries.map { it.label }, span.ordinal, { span = Span.entries[it] })
            }
        }
        item {
            KCard {
                Text("Spent · ${span.label.lowercase()}", fontSize = 13.sp, color = e.muted)
                Amount(ledger.fmt(total), size = 30, weight = FontWeight.Bold)
                Text("${spends.size} payments at ${places.size} places", fontSize = 13.sp, color = e.muted)
            }
        }
        item { ChoiceChips(listOf("Places", "Groups", "Categories"), tab, { tab = it }) }

        when (tab) {
            0 -> {
                if (places.isEmpty()) item { Empty("No spending in this period yet.") }
                items(places, key = { "p" + it.key }) { p ->
                    ShareRow(
                        title = p.name,
                        subtitle = "${p.count} ${if (p.count == 1) "payment" else "payments"} · last ${ledger.dayOf(p.lastAt).format(shortDay)}" +
                            groups.filter { p.key in it.memberSet }.joinToString("") { " · ${it.name}" },
                        amount = ledger.fmt(p.totalMinor),
                        fraction = if (total > 0) p.totalMinor.toFloat() / total else 0f,
                        onClick = { openPlace = p },
                    )
                }
            }
            1 -> {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("Your groups")
                        Text("+ New group", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { editGroup = GroupDraft(null, "", emptySet()) }.padding(6.dp))
                    }
                }
                if (groups.isEmpty()) item {
                    Text("Put places together to see them as one, like PickMe + Uber as \"Ride apps\". Start from one of these:", color = e.muted, fontSize = 13.sp)
                }
                item {
                    val keys = knownPlaces.map { it.key }
                    val unused = Insights.PRESETS.filter { pr -> groups.none { it.name.equals(pr.name, ignoreCase = true) } }
                    if (unused.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        unused.forEach { pr ->
                            SecondaryButton("+ ${pr.name}", { editGroup = GroupDraft(null, pr.name, Insights.suggest(pr, keys)) })
                        }
                    }
                }
                items(groupTotals, key = { "g" + it.group.id }) { g -> GroupCard(g, total) { editGroup = GroupDraft(g.group, g.group.name, g.group.memberSet) } }
            }
            else -> {
                val byCat = spends.groupBy { it.categoryId }.map { (id, list) -> (id?.let { byId[it]?.name } ?: "Uncategorised") to list }
                    .map { (name, list) -> Triple(name, list.sumOf(toLkr), list.size) }.sortedByDescending { it.second }
                if (byCat.isEmpty()) item { Empty("No spending in this period yet.") }
                items(byCat, key = { "c" + it.first }) { (name, sum, n) ->
                    ShareRow(name, "$n ${if (n == 1) "payment" else "payments"}", ledger.fmt(sum), if (total > 0) sum.toFloat() / total else 0f, icon = categoryIcon(name))
                }
            }
        }
    }

    openPlace?.let { p ->
        PlaceDialog(
            place = p,
            txns = spends.filter { Insights.keyOf(it) == p.key },
            groups = groups,
            onNewGroup = { openPlace = null; editGroup = GroupDraft(null, "", setOf(p.key)) },
            onDismiss = { openPlace = null },
        )
    }
    editGroup?.let { d -> GroupDialog(d, knownPlaces) { editGroup = null } }
}

@Composable
private fun ShareRow(
    title: String,
    subtitle: String,
    amount: String,
    fraction: Float,
    onClick: (() -> Unit)? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Outlined.Storefront,
) {
    val e = MaterialTheme.ext
    KCard(onClick = onClick, radius = 16.dp, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(icon, e.info)
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, fontSize = 12.sp, color = e.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                Amount(amount, size = 15)
                Text("${(fraction * 100).toInt()}%", fontSize = 11.sp, color = e.muted)
            }
        }
        Bar(fraction, MaterialTheme.colorScheme.primary, Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun GroupCard(g: GroupTotal, total: Long, onEdit: () -> Unit) {
    val ledger = ledger()
    val e = MaterialTheme.ext
    val fraction = if (total > 0) g.totalMinor.toFloat() / total else 0f
    KCard(onClick = onEdit) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(Icons.Outlined.Workspaces, MaterialTheme.colorScheme.primary, e.accentSoft)
            Column(Modifier.weight(1f)) {
                Text(g.group.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text("${g.count} ${if (g.count == 1) "payment" else "payments"} · ${(fraction * 100).toInt()}% of spending", fontSize = 12.sp, color = e.muted)
            }
            Amount(ledger.fmt(g.totalMinor), size = 18, weight = FontWeight.Bold)
        }
        Bar(fraction, MaterialTheme.colorScheme.primary, Modifier.padding(top = 10.dp, bottom = 4.dp))
        val idle = g.group.memberSet.size - g.places.size
        g.places.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${p.name} · ${p.count}×", fontSize = 13.sp, color = e.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(ledger.fmt(p.totalMinor), fontSize = 13.sp)
            }
        }
        if (g.places.isEmpty()) Text("Nothing spent here in this period.", fontSize = 13.sp, color = e.muted, modifier = Modifier.padding(top = 6.dp))
        else if (idle > 0) Text("+ $idle more with nothing this period", fontSize = 12.sp, color = e.muted, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun PlaceDialog(place: PlaceTotal, txns: List<Txn>, groups: List<MerchantGroup>, onNewGroup: () -> Unit, onDismiss: () -> Unit) {
    val ledger = ledger()
    val scope = rememberCoroutineScope()
    val cats by ledger.categories.collectAsStateWithLifecycle()
    val byId = cats.associateBy { it.id }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(place.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Amount(ledger.fmt(place.totalMinor), size = 24, weight = FontWeight.Bold)
                Text("${place.count} ${if (place.count == 1) "payment" else "payments"} in this period", fontSize = 13.sp, color = MaterialTheme.ext.muted)
                if (place.key != Insights.UNKNOWN) {
                    SectionLabel("Groups", Modifier.padding(top = 8.dp))
                    groups.forEach { g ->
                        val inGroup = place.key in g.memberSet
                        Row(Modifier.fillMaxWidth().clickable {
                            scope.launch {
                                val members = if (inGroup) g.memberSet - place.key else g.memberSet + place.key
                                ledger.saveGroup(g.copy(members = members.joinToString("|")))
                            }
                        }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(inGroup, null)
                            Text(g.name)
                        }
                    }
                    TextButton(onNewGroup) { Text("+ New group with ${place.name}") }
                }
                SectionLabel("Payments", Modifier.padding(top = 8.dp))
                txns.forEach { t -> TxnRow(t, t.categoryId?.let { byId[it] }) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Done") } },
    )
}

private data class GroupDraft(val existing: MerchantGroup?, val name: String, val members: Set<String>)

@Composable
private fun GroupDialog(draft: GroupDraft, places: List<PlaceTotal>, onDismiss: () -> Unit) {
    val ledger = ledger()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(draft.name) }
    var members by remember { mutableStateOf(draft.members) }
    var query by remember { mutableStateOf("") }
    // Chosen places first, then the rest by how much you spend there.
    val shown = places
        .filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
        .sortedWith(compareByDescending<PlaceTotal> { it.key in members }.thenByDescending { it.totalMinor })
    FormDialog(
        title = if (draft.existing == null) "New group" else "Edit group",
        onDismiss = onDismiss,
        onSave = {
            scope.launch {
                val g = (draft.existing ?: MerchantGroup(name = "", members = "")).copy(name = name.trim(), members = members.joinToString("|"))
                ledger.saveGroup(g)
                onDismiss()
            }
        },
        saveEnabled = name.isNotBlank() && members.isNotEmpty(),
        onDelete = draft.existing?.let { g -> { scope.launch { ledger.deleteGroup(g); onDismiss() } } },
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Group name, e.g. Ride apps") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("${members.size} ${if (members.size == 1) "place" else "places"} chosen", fontSize = 13.sp, color = MaterialTheme.ext.muted)
        OutlinedTextField(
            query, { query = it }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
            placeholder = { Text("Find a place") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        if (shown.isEmpty()) Text("No places yet. They appear once you have transactions.", fontSize = 13.sp, color = MaterialTheme.ext.muted)
        shown.take(60).forEach { p ->
            val on = p.key in members
            Row(Modifier.fillMaxWidth().clickable { members = if (on) members - p.key else members + p.key }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(on, null)
                Text(p.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ledger.fmt(p.totalMinor), fontSize = 12.sp, color = MaterialTheme.ext.muted)
            }
        }
    }
}

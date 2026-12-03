package lk.myfinance.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lk.myfinance.block.BlockerService
import lk.myfinance.data.Ledger
import lk.myfinance.data.LimitEventKind
import lk.myfinance.data.SpendLimit
import lk.myfinance.domain.LimitScope
import lk.myfinance.domain.LimitStatus
import lk.myfinance.domain.Period
import lk.myfinance.domain.Strength
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun LimitsScreen(onBack: () -> Unit) {
    val ledger = ledger()
    val context = LocalContext.current
    val snap = rememberSnapshot()
    val pending by ledger.pendingLimitChanges.collectAsStateWithLifecycle()
    val events by remember { ledger.db.limitEvents().observeRecent() }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val e = MaterialTheme.ext
    var editing by remember { mutableStateOf<SpendLimit?>(null) }
    var adding by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val statusById = snap.limitStatuses.associateBy { it.rule.id }
    val blockerOn = BlockerService.isEnabled(context)

    ScreenList("Limits", onBack = onBack, action = { TextButton({ adding = true }) { Text("+ New limit") } }) {
        message?.let { m -> item { KCard(background = e.lockedSoft, border = e.lockedBorder, radius = 16.dp, padding = 12.dp) { Text(m, fontSize = 13.sp) } } }
        if (snap.limits.any { it.strength == Strength.HARD && it.blockedPackages.isNotBlank() } && !blockerOn) item {
            KCard(background = e.warnSoft, border = e.warnBorder, radius = 16.dp, padding = 14.dp) {
                Text("App pausing is off", fontWeight = FontWeight.SemiBold)
                Text("Hard limits can only pause apps once you turn on \"MyFinance hard limits\" in Accessibility settings.", fontSize = 13.sp, color = e.warnText)
                TextButton({ context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Open Accessibility settings") }
            }
        }
        if (snap.limits.isEmpty()) item {
            Empty("No limits yet. Start with a daily spending limit, then add category or late-night limits.")
        }
        items(snap.limits, key = { it.id }) { l ->
            LimitCard(l, statusById[l.id], pending.firstOrNull { it.limitId == l.id }?.let { p ->
                (if (p.delete) "Removal" else "Loosening") + " applies at ${p.effectiveAt.toLocalDateTime().format(DateTimeFormatter.ofPattern("d MMM, h:mm a"))}"
            }, onCancelPending = { scope.launch { ledger.cancelPendingChange(l.id) } }) { editing = l }
        }
        val overrides = events.filter { it.kind == LimitEventKind.OVERRIDE || it.kind == LimitEventKind.REASON }.take(10)
        if (overrides.isNotEmpty()) {
            item { SectionLabel("Overrides and reasons") }
            items(overrides, key = { "ev${it.id}" }) { ev ->
                val name = snap.limits.firstOrNull { it.id == ev.limitId }?.name ?: "Deleted limit"
                Column {
                    Text("$name · ${ev.at.toLocalDateTime().format(DateTimeFormatter.ofPattern("d MMM, h:mm a"))}", fontSize = 12.sp, color = e.muted)
                    Text(ev.reason.orEmpty(), fontSize = 14.sp)
                }
            }
        }
    }
    if (adding || editing != null) LimitDialog(editing, onResult = { r ->
        if (r is Ledger.SaveLimitResult.Scheduled) message = "This loosens a hard limit, so it waits 24 hours. You can cancel it until then."
    }) { adding = false; editing = null }
}

@Composable
private fun LimitCard(l: SpendLimit, st: LimitStatus?, pendingText: String?, onCancelPending: () -> Unit, onClick: () -> Unit) {
    val ledger = ledger()
    val e = MaterialTheme.ext
    KCard(onClick = onClick) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(l.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            if (!l.active) Badge("Off", e.muted, e.raised) else StrengthBadge(l.strength)
        }
        if (l.windowStartMin != null && l.windowEndMin != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.Schedule, null, tint = e.muted, modifier = Modifier.heightIn(max = 16.dp))
            Text("${minToText(l.windowStartMin)} – ${minToText(l.windowEndMin)}" + (l.merchants?.let { " · $it" } ?: ""), fontSize = 13.sp, color = e.muted)
        }
        if (st != null) {
            val periodText = when (l.period) { Period.DAY -> "today"; Period.WEEK -> "this week"; Period.MONTH -> "this month" }
            val left = buildString {
                if (l.capMinor == 0L && l.countCap == null) append(if (st.spentMinor > 0) "Broken: ${ledger.fmt(st.spentMinor)} spent" else "Kept, nothing spent")
                else if (l.capMinor != null) append("${ledger.fmt(st.spentMinor)} of ${ledger.fmt(st.effectiveCapMinor ?: 0)}")
                if (l.countCap != null) { if (isNotEmpty()) append(" · "); append("${st.count} of ${l.countCap} times") }
                append(" $periodText")
                if (st.rolloverMinor > 0) append(" (incl. ${ledger.fmt(st.rolloverMinor)} rollover)")
            }
            Text(left, fontSize = 13.sp, color = e.muted)
            Bar(st.fraction.toFloat(), limitColor(st.fraction, st.breached), height = 8.dp)
            if (st.breached) Text("Over the limit", color = e.locked, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        if (l.strength == Strength.HARD && l.blockedPackages.isNotBlank()) {
            Text("Pauses ${l.blockedPackages.split(',').size} app(s) when broken", fontSize = 12.sp, color = e.muted)
        }
        pendingText?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(it, fontSize = 12.sp, color = e.locked, modifier = Modifier.weight(1f))
                TextButton(onCancelPending) { Text("Cancel change") }
            }
        }
    }
}

fun minToText(m: Int): String = LocalTime.of(m / 60, m % 60).format(timeFmt)

@Composable
private fun LimitDialog(l: SpendLimit?, onResult: (Ledger.SaveLimitResult) -> Unit, onDismiss: () -> Unit) {
    val ledger = ledger()
    val context = LocalContext.current
    val cats by ledger.categories.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(l?.name ?: "Daily spending") }
    var scopeKind by remember { mutableStateOf(l?.scope ?: LimitScope.TOTAL) }
    var category by remember { mutableStateOf(cats.firstOrNull { it.id == l?.categoryId }) }
    var merchants by remember { mutableStateOf(l?.merchants.orEmpty()) }
    var cap by remember { mutableStateOf(l?.capMinor?.let(::majorText).orEmpty()) }
    var countCap by remember { mutableStateOf(l?.countCap?.toString().orEmpty()) }
    var period by remember { mutableStateOf(l?.period ?: Period.DAY) }
    var useWindow by remember { mutableStateOf(l?.windowStartMin != null) }
    var start by remember { mutableStateOf(LocalTime.of((l?.windowStartMin ?: 1380) / 60, (l?.windowStartMin ?: 1380) % 60)) }
    var end by remember { mutableStateOf(LocalTime.of((l?.windowEndMin ?: 300) / 60, (l?.windowEndMin ?: 300) % 60)) }
    var strength by remember { mutableStateOf(l?.strength ?: Strength.SOFT) }
    var rollover by remember { mutableStateOf(l?.rollover ?: false) }
    var thresholds by remember { mutableStateOf(l?.thresholds ?: "50,80,100") }
    var blocked by remember { mutableStateOf(l?.blockedPackages?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet()) }
    var active by remember { mutableStateOf(l?.active ?: true) }
    var pickingApps by remember { mutableStateOf(false) }

    val capMinor = if (cap.isBlank()) null else parseMoney(cap)
    val count = countCap.toIntOrNull()
    val valid = name.isNotBlank() && (capMinor != null || count != null) &&
        (scopeKind != LimitScope.CATEGORY || category != null) && (scopeKind != LimitScope.MERCHANT || merchants.isNotBlank())

    FormDialog(
        title = if (l == null) "New limit" else "Edit limit",
        onDismiss = onDismiss,
        saveEnabled = valid,
        onDelete = l?.let { { scope.launch { onResult(ledger.deleteLimit(it)) }; onDismiss() } },
        onSave = {
            val limit = (l ?: SpendLimit(name = "", scope = scopeKind, period = period, strength = strength)).copy(
                name = name.trim(), scope = scopeKind,
                categoryId = if (scopeKind == LimitScope.CATEGORY) category?.id else null,
                merchants = if (scopeKind == LimitScope.MERCHANT) merchants.uppercase().split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",") else null,
                capMinor = capMinor, countCap = count, period = period,
                windowStartMin = if (useWindow) start.hour * 60 + start.minute else null,
                windowEndMin = if (useWindow) end.hour * 60 + end.minute else null,
                strength = strength, rollover = rollover && period == Period.DAY,
                thresholds = thresholds.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..100 }.joinToString(",").ifEmpty { "100" },
                blockedPackages = if (strength == Strength.HARD) blocked.joinToString(",") else "",
                active = active,
            )
            scope.launch { onResult(ledger.saveLimit(limit)) }
            onDismiss()
        },
    ) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Applies to", fontSize = 13.sp, color = MaterialTheme.ext.muted)
        ChoiceChips(listOf("All spending", "Category", "Merchants"), scopeKind.ordinal, { scopeKind = LimitScope.entries[it] })
        when (scopeKind) {
            LimitScope.CATEGORY -> Dropdown("Category", cats.filter { !it.isIncome && !it.isTransfer }, category, { it.name }, { category = it })
            LimitScope.MERCHANT -> OutlinedTextField(
                merchants, { merchants = it }, label = { Text("Merchants (comma separated)") },
                placeholder = { Text("PICKME FOOD, UBER EATS") }, modifier = Modifier.fillMaxWidth(),
            )
            LimitScope.TOTAL -> {}
        }
        Text("Period", fontSize = 13.sp, color = MaterialTheme.ext.muted)
        ChoiceChips(listOf("Day", "Week", "Month"), period.ordinal, { period = Period.entries[it] })
        MoneyField(cap, { cap = it }, "Amount cap (0 = none allowed)")
        OutlinedTextField(countCap, { countCap = it.filter(Char::isDigit).take(3) }, label = { Text("Or max number of times (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        SwitchRow("Only at certain times", "e.g. no delivery 11 PM – 5 AM", useWindow) { useWindow = it }
        if (useWindow) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TimeField("From", start, { start = it }, Modifier.weight(1f))
            TimeField("To", end, { end = it }, Modifier.weight(1f))
        }
        if (period == Period.DAY) SwitchRow("Roll over unspent", "Yesterday's leftover adds to today", rollover) { rollover = it }
        Text("Strength", fontSize = 13.sp, color = MaterialTheme.ext.muted)
        ChoiceChips(listOf("Soft", "Firm", "Hard"), strength.ordinal, { strength = Strength.entries[it] })
        Text(
            when (strength) {
                Strength.SOFT -> "Notifications at your alert levels."
                Strength.FIRM -> "Notifications, and you must type a reason to confirm a spend that breaks it."
                Strength.HARD -> "Can't be loosened or removed for 24 hours after you ask. Can pause chosen apps until the period resets."
            },
            fontSize = 12.sp, color = MaterialTheme.ext.muted,
        )
        if (strength == Strength.HARD) {
            SecondaryButton(if (blocked.isEmpty()) "Choose apps to pause" else "${blocked.size} app(s) will pause · change", { pickingApps = true }, Modifier.fillMaxWidth())
            if (blocked.isNotEmpty() && !BlockerService.isEnabled(context)) Text("Turn on \"MyFinance hard limits\" in Accessibility settings for this to work.", fontSize = 12.sp, color = MaterialTheme.ext.warnText)
        }
        OutlinedTextField(thresholds, { thresholds = it }, label = { Text("Alert at % (comma separated)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (l != null) SwitchRow("Active", null, active) { active = it }
    }
    if (pickingApps) AppPicker(blocked, { blocked = it }) { pickingApps = false }
}

@Composable
private fun AppPicker(selected: Set<String>, onChange: (Set<String>) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val apps = remember {
        val pm = context.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != context.packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }
    var picked by remember { mutableStateOf(selected) }
    FormDialog("Apps to pause", onDismiss = onDismiss, onSave = { onChange(picked); onDismiss() }) {
        apps.forEach { (pkg, label) ->
            Row(Modifier.fillMaxWidth().clickable { picked = if (pkg in picked) picked - pkg else picked + pkg }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(pkg in picked, { picked = if (it) picked + pkg else picked - pkg })
                Text(label)
            }
        }
    }
}

package lk.myfinance.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lk.myfinance.block.BlockerService
import lk.myfinance.data.ThemeMode
import lk.myfinance.domain.Currency
import lk.myfinance.domain.SmsParser
import lk.myfinance.sms.SmsImporter

@Composable
fun MoreScreen(nav: (String) -> Unit) {
    val ledger = ledger()
    val pending by ledger.pendingTxns.collectAsStateWithLifecycle()
    ScreenList("More") {
        item { MoreRow(Icons.Outlined.DoneAll, "Review", if (pending.isEmpty()) "Nothing to confirm" else "${pending.size} to confirm") { nav("review") } }
        item { MoreRow(Icons.Outlined.Storefront, "Where your money goes", "Spending by place, group and category") { nav("spending") } }
        item { MoreRow(Icons.AutoMirrored.Outlined.ReceiptLong, "Transactions", "Search and edit everything") { nav("transactions") } }
        item { MoreRow(Icons.Outlined.Timer, "Limits", "Daily, category, late-night and hard limits") { nav("limits") } }
        item { MoreRow(Icons.AutoMirrored.Outlined.EventNote, "Plans", "Bills and big purchases") { nav("plans") } }
        item { MoreRow(Icons.Outlined.Savings, "Savings goals", null) { nav("savings") } }
        item { MoreRow(Icons.Outlined.Settings, "Settings", "Currency, theme, SMS, hard-limit options") { nav("settings") } }
    }
}

@Composable
private fun MoreRow(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    KCard(onClick = onClick, radius = 16.dp, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(icon, MaterialTheme.colorScheme.primary, MaterialTheme.ext.accentSoft)
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                subtitle?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.ext.muted) }
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.ext.muted)
        }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ledger = ledger()
    val context = LocalContext.current
    val s by ledger.settingsState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var rate by remember(s.lkrPerUsd) { mutableStateOf(s.lkrPerUsd.toString()) }
    var senders by remember(s.senders) { mutableStateOf(s.senders.sorted().joinToString(", ")) }
    var partner by remember(s.partnerPhone) { mutableStateOf(s.partnerPhone) }
    var startDay by remember(s.monthStartDay) { mutableStateOf(s.monthStartDay.toString()) }
    var countdown by remember(s.overrideCountdownMin) { mutableStateOf(s.overrideCountdownMin.toString()) }
    var scanning by remember { mutableStateOf(false) }
    var scanResult by remember { mutableStateOf<String?>(null) }
    val e = MaterialTheme.ext

    ScreenList("Settings", onBack = onBack) {
        item { SectionLabel("Look") }
        item { ChoiceChips(listOf("System", "Dark", "Light"), s.theme.ordinal, { scope.launch { ledger.settings.setTheme(ThemeMode.entries[it]) } }) }
        item { SectionLabel("Currency", Modifier.padding(top = 8.dp)) }
        item {
            KCard {
                Text("Show amounts in", fontSize = 13.sp, color = e.muted)
                ChoiceChips(Currency.entries.map { it.name }, s.displayCurrency.ordinal, { scope.launch { ledger.settings.setCurrency(Currency.entries[it]) } })
                OutlinedTextField(
                    rate, { rate = it }, label = { Text("LKR per 1 USD") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Used to convert between LKR and USD. Update it when the rate moves.") },
                )
                TextButton({ rate.toDoubleOrNull()?.takeIf { it > 0 }?.let { scope.launch { ledger.settings.setRate(it) } } }) { Text("Save rate") }
            }
        }
        item { SectionLabel("Finance month", Modifier.padding(top = 8.dp)) }
        item {
            KCard {
                val day = startDay.toIntOrNull()?.takeIf { it in 1..lk.myfinance.domain.FinanceMonth.MAX_START_DAY }
                Text("Start your month on payday, so a salary on the 25th pays for the month ahead.", fontSize = 13.sp, color = e.muted)
                OutlinedTextField(
                    startDay, { startDay = it.filter(Char::isDigit).take(2) }, label = { Text("Month starts on day") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), isError = day == null,
                    supportingText = {
                        Text(
                            if (day == null) "Pick a day from 1 to 28"
                            else lk.myfinance.domain.FinanceMonth.of(java.time.LocalDate.now(), day).let { m ->
                                if (day == 1) "Calendar months. This month: ${m.format(monthFmt)}"
                                else "This month: ${m.format(monthFmt)}, ${monthRange(m, day)}"
                            },
                        )
                    },
                )
                Text("Budgets, analytics, safe-to-spend and monthly limits follow it. To count one income toward another month, open it and use Counts toward.", fontSize = 12.sp, color = e.muted)
                TextButton({ day?.let { scope.launch { ledger.settings.setMonthStartDay(it) } } }, enabled = day != null && day != s.monthStartDay) { Text("Save") }
            }
        }
        item { SectionLabel("SMS", Modifier.padding(top = 8.dp)) }
        item {
            KCard {
                SmsCheck(scanning) { scanning = it; if (!it) scanResult = null }
                OutlinedTextField(
                    senders, { senders = it }, label = { Text("Bank sender names") }, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Messages from these senders are read. Add your bank's sender ID if it's missing.") },
                )
                Row {
                    TextButton({
                        val set = senders.split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
                        scope.launch { ledger.settings.setSenders(set) }
                    }) { Text("Save senders") }
                    TextButton({ scope.launch { ledger.settings.setSenders(SmsParser.DEFAULT_SENDERS) } }) { Text("Reset") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({
                        scanning = true
                        scope.launch {
                            val n = SmsImporter.import(context, System.currentTimeMillis() - 90L * 24 * 3600 * 1000)
                            scanResult = "Added $n new transaction(s) from the last 90 days."
                            scanning = false
                        }
                    }, enabled = !scanning && SmsImporter.hasPermission(context)) { Text("Re-scan last 90 days") }
                    if (scanning) CircularProgressIndicator(Modifier.height(20.dp))
                }
                scanResult?.let { Text(it, fontSize = 13.sp, color = e.muted) }
            }
        }
        item { SectionLabel("Hard limits", Modifier.padding(top = 8.dp)) }
        item {
            KCard {
                val on = BlockerService.isEnabled(context)
                Text(if (on) "App pausing is on." else "App pausing is off.", fontSize = 14.sp)
                Text("Turn on \"MyFinance hard limits\" in Accessibility. It only sees which app opens, never what's on screen.", fontSize = 12.sp, color = e.muted)
                TextButton({ context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Open Accessibility settings") }
                OutlinedTextField(countdown, { countdown = it.filter(Char::isDigit).take(3) }, label = { Text("Override countdown (minutes)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(partner, { partner = it }, label = { Text("Accountability partner's phone (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton({
                    scope.launch {
                        countdown.toIntOrNull()?.let { ledger.settings.setCountdown(it.coerceIn(1, 240)) }
                        ledger.settings.setPartner(partner)
                    }
                }) { Text("Save") }
            }
        }
        item { SectionLabel("Notifications", Modifier.padding(top = 8.dp)) }
        item {
            TextButton({
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }) { Text("Notification settings") }
        }
        item {
            Text(
                "Your data stays on this phone. Nothing is sent anywhere. Fonts: Inter and Space Grotesk (SIL Open Font License).",
                fontSize = 12.sp, color = e.muted, modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val ledger = ledger()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    var days by remember { mutableIntStateOf(1) }
    var importing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val e = MaterialTheme.ext

    val permissions = buildList {
        add(Manifest.permission.READ_SMS)
        add(Manifest.permission.RECEIVE_SMS)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { step = 2 }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(32.dp))
        when (step) {
            0 -> {
                Text("MyFinance", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                Text("Know what you can spend today, and stick to it.", style = MaterialTheme.typography.headlineSmall)
                Text("MyFinance reads your bank SMS to log every debit and credit, so you just confirm them. You set budgets and limits. Hard limits can pause shopping and delivery apps when you go over.", color = e.muted)
                Text("Everything stays on this phone.", color = e.muted)
                Spacer(Modifier.weight(1f))
                PrimaryButton("Get started", { step = 1 }, Modifier.fillMaxWidth())
            }
            1 -> {
                Text("Allow SMS and notifications", style = MaterialTheme.typography.headlineSmall)
                KCard {
                    Text("Read SMS", fontWeight = FontWeight.SemiBold)
                    Text("Only messages from bank senders are used. Personal messages from phone numbers are ignored.", fontSize = 13.sp, color = e.muted)
                }
                KCard {
                    Text("Notifications", fontWeight = FontWeight.SemiBold)
                    Text("To confirm new transactions in one tap and warn you before you hit a limit.", fontSize = 13.sp, color = e.muted)
                }
                PrimaryButton("Allow", { launcher.launch(permissions) }, Modifier.fillMaxWidth())
                TextButton({ step = 2 }) { Text("Skip, I'll add transactions by hand") }
            }
            2 -> {
                Text("Import past transactions?", style = MaterialTheme.typography.headlineSmall)
                if (!SmsImporter.hasPermission(context)) {
                    Text("SMS access is off, so there's nothing to import. You can turn it on later in Settings.", color = e.muted)
                    PrimaryButton("Continue", { scope.launch { ledger.settings.setLastScan(System.currentTimeMillis()); ledger.settings.setOnboarded(); onDone() } }, Modifier.fillMaxWidth())
                } else {
                    Text("Past messages are added as confirmed with a suggested category. You can fix any of them later.", color = e.muted)
                    ChoiceChips(listOf("30 days", "90 days", "1 year"), days, { days = it })
                    if (importing) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.height(24.dp)); Text("Reading messages…")
                    }
                    result?.let { Text(it) }
                    PrimaryButton(if (result == null) "Import" else "Continue", {
                        if (result != null) { scope.launch { ledger.settings.setOnboarded(); onDone() } } else {
                            importing = true
                            scope.launch {
                                val d = listOf(30L, 90L, 365L)[days]
                                val n = SmsImporter.import(context, System.currentTimeMillis() - d * 24 * 3600 * 1000)
                                importing = false
                                result = "Found $n transaction(s). Next: add your accounts and set a daily limit."
                            }
                        }
                    }, Modifier.fillMaxWidth(), enabled = !importing)
                    TextButton({ scope.launch { ledger.settings.setLastScan(System.currentTimeMillis()); ledger.settings.setOnboarded(); onDone() } }) { Text("Skip import") }
                }
            }
        }
    }
}

@Suppress("unused")
private fun openAppSettings(context: android.content.Context) = context.startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)

/**
 * Why didn't a message show up? Shows each permission the SMS capture needs, when the app last saw a
 * live bank SMS and what it did with it, and a button to pick up anything missed.
 */
@Composable
private fun SmsCheck(busy: Boolean, setBusy: (Boolean) -> Unit) {
    val ledger = ledger()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by ledger.settingsState.collectAsStateWithLifecycle()
    val e = MaterialTheme.ext
    var result by remember { mutableStateOf<String?>(null) }
    // Re-read permissions whenever the screen comes back (e.g. from Android settings).
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val resumed by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val read = remember(resumed) { SmsImporter.hasPermission(context) }
    val receive = remember(resumed) { SmsImporter.canReceive(context) }
    val notify = remember(resumed) {
        Build.VERSION.SDK_INT < 33 || androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    @Composable fun Check(ok: Boolean, label: String, off: String) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(if (ok) MaterialTheme.colorScheme.primary else e.locked)
        Text(if (ok) label else off, fontSize = 13.sp, color = if (ok) MaterialTheme.colorScheme.onSurface else e.locked)
    }
    Text("SMS check", fontWeight = FontWeight.SemiBold)
    Check(read, "Can read your bank messages", "Can't read messages: SMS permission is off")
    Check(receive, "Gets new messages as they arrive", "Doesn't get new messages: SMS permission is off")
    Check(notify, "Can ask you to confirm new spending", "Notifications are off, so new spending won't pop up")
    Text(
        if (s.lastLiveSmsAt > 0) "Last bank SMS seen as it arrived: ${s.lastLiveSmsAt.toLocalDateTime().format(dayFmt)}, " +
            "${s.lastLiveSmsAt.toLocalDateTime().format(timeFmt)}\n${s.lastLiveSmsOutcome}"
        else "No bank SMS seen as it arrived yet.",
        fontSize = 12.sp, color = e.muted,
    )
    Text(
        "New messages wait in Review until you confirm them. If a bank SMS arrives and nothing shows here, your phone may be " +
            "stopping MyFinance in the background: allow it to auto-start and set battery to \"No restrictions\".",
        fontSize = 12.sp, color = e.muted,
    )
    Column {
        if (!read || !receive || !notify) TextButton({
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }) { Text("Fix in Android settings") }
        TextButton({
            setBusy(true)
            scope.launch {
                val n = SmsImporter.catchUp(context)
                result = if (n == 0) "No missed messages." else "Found $n missed ${if (n == 1) "transaction" else "transactions"}. Check Review."
                setBusy(false)
            }
        }, enabled = !busy && read) { Text("Check for missed messages") }
    }
    result?.let { Text(it, fontSize = 13.sp, color = e.muted) }
    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
}

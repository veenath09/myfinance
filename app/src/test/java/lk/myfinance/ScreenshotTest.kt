package lk.myfinance

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import lk.myfinance.data.Account
import lk.myfinance.data.AccountType
import lk.myfinance.data.BudgetKind
import lk.myfinance.data.IncomeSource
import lk.myfinance.data.Plan
import lk.myfinance.data.PlanKind
import lk.myfinance.data.SavingsGoal
import lk.myfinance.data.SpendLimit
import lk.myfinance.data.ThemeMode
import lk.myfinance.domain.Currency
import lk.myfinance.domain.LimitScope
import lk.myfinance.domain.Period
import lk.myfinance.domain.Recurrence
import lk.myfinance.domain.Strength
import lk.myfinance.domain.TxnType
import lk.myfinance.ui.AccountsScreen
import lk.myfinance.ui.AppTheme
import lk.myfinance.ui.BudgetScreen
import lk.myfinance.ui.HomeScreen
import lk.myfinance.ui.LimitsScreen
import lk.myfinance.ui.PlansScreen
import lk.myfinance.ui.ReviewScreen
import lk.myfinance.ui.SavingsScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/** Renders each main screen with sample data into app/build/screenshots for a visual check. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi", application = TestApp::class)
class ScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun seed(startDay: Int = 1): TestApp = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<TestApp>()
        val l = ctx.ledger
        // Settings can outlive a test, so set the month start before anything depends on it.
        l.settings.setMonthStartDay(startDay)
        l.settingsState.first { it.monthStartDay == startDay }
        l.seedIfNeeded()
        if (l.db.accounts().getAll().isNotEmpty()) return@runBlocking ctx
        l.settings.setOnboarded()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now()
        fun at(daysAgo: Long, h: Int, m: Int = 0) = today.minusDays(daysAgo).atTime(LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()
        val cb = l.saveAccount(Account(name = "Savings", institution = "Commercial Bank", type = AccountType.BANK, last4 = "1234", balanceMinor = 23_840_000))
        l.saveAccount(Account(name = "Salary", institution = "HNB", type = AccountType.BANK, last4 = "9012", balanceMinor = 17_195_000))
        l.saveAccount(Account(name = "Visa", institution = "Sampath Bank", type = AccountType.CARD, last4 = "5678", balanceMinor = -4_620_000, creditLimitMinor = 20_000_000, dueDay = 10))
        val cash = l.saveAccount(Account(name = "Cash wallet", institution = "Cash", type = AccountType.CASH, last4 = null, balanceMinor = 480_000))
        l.saveAccount(Account(name = "USD account", institution = "Commercial Bank", type = AccountType.BANK, last4 = "4321", currency = Currency.USD, balanceMinor = 24_333))
        l.saveIncome(IncomeSource(name = "Salary", expectedMinor = 18_500_000, expectedDay = 1, accountId = null, matchText = "ACME"))
        l.saveIncome(IncomeSource(name = "Freelance", expectedMinor = 2_500_000, expectedDay = 20, accountId = null))
        val m = YearMonth.now()
        fun c(n: String) = runBlocking { l.db.categories().byName(n)!!.id }
        l.setBudget(m, c("Rent"), 5_500_000, BudgetKind.FIXED)
        l.setBudget(m, c("Savings"), 4_000_000, BudgetKind.SAVINGS)
        l.setBudget(m, c("Groceries"), 3_000_000, BudgetKind.FLEXIBLE)
        l.setBudget(m, c("Food & Dining"), 3_000_000, BudgetKind.FLEXIBLE)
        l.setBudget(m, c("Transport"), 1_500_000, BudgetKind.FLEXIBLE)
        l.setBudget(m, c("Bills & Utilities"), 1_400_000, BudgetKind.FIXED)
        l.db.limits().insert(SpendLimit(name = "Daily spending", scope = LimitScope.TOTAL, capMinor = 600_000, period = Period.DAY, strength = Strength.HARD, rollover = true, blockedPackages = "com.pickme.passenger"))
        l.db.limits().insert(SpendLimit(name = "Food & Dining · weekly", scope = LimitScope.CATEGORY, categoryId = c("Food & Dining"), capMinor = 750_000, period = Period.WEEK, strength = Strength.FIRM))
        l.db.limits().insert(SpendLimit(name = "No delivery after 11 PM", scope = LimitScope.MERCHANT, merchants = "PICKME FOOD,UBER EATS", capMinor = 0, period = Period.DAY, windowStartMin = 1380, windowEndMin = 300, strength = Strength.HARD))
        l.db.limits().insert(SpendLimit(name = "Delivery orders", scope = LimitScope.MERCHANT, merchants = "PICKME FOOD,UBER EATS", countCap = 8, period = Period.MONTH, strength = Strength.SOFT))
        l.addManual(TxnType.DEBIT, 5_500_000, Currency.LKR, cb, "Rent", c("Rent"), null, at(today.dayOfMonth - 1L, 9))
        l.addManual(TxnType.DEBIT, 840_000, Currency.LKR, cb, "KEELLS SUPER", c("Groceries"), null, at(1, 18))
        l.addManual(TxnType.DEBIT, 93_000, Currency.LKR, cb, "PICKME", c("Transport"), null, at(0, 18, 10))
        l.addManual(TxnType.DEBIT, 120_000, Currency.LKR, cash, "Kottu", c("Food & Dining"), null, at(0, 13))
        l.ingestSms("ACMEBANK", "LKR 185,000.00 credited to your account XXXXXX9012 from ACME PVT LTD", at(today.dayOfMonth - 1L, 8), live = false)
        l.ingestSms("COMBANK", "Purchase at PICKME FOOD for LKR 1,350.00 from card ending 1234. Ref 334512AB", at(0, 20, 42), live = true)
        l.ingestSms("COMBANK", "Refund of LKR 2,690.00 from DARAZ credited to A/C XX1234", at(0, 11, 2), live = true)
        l.ingestSms("NTB", "Your Credit Card ending 4455 was used for a transaction of USD 12.99 at NETFLIX.COM", at(0, 7), live = true)
        l.savePlan(Plan(kind = PlanKind.BILL, name = "CEB electricity", amountMinor = 450_000, dueDay = today.plusDays(2).toEpochDay(), recurrence = Recurrence.MONTHLY, categoryId = c("Bills & Utilities")))
        l.savePlan(Plan(kind = PlanKind.BILL, name = "Sampath Visa payment", amountMinor = 4_620_000, dueDay = today.plusDays(7).toEpochDay(), recurrence = Recurrence.MONTHLY, categoryId = null))
        l.savePlan(Plan(kind = PlanKind.PURCHASE, name = "Christmas gifts", amountMinor = 2_500_000, dueDay = today.plusDays(17).toEpochDay(), recurrence = Recurrence.NONE, categoryId = c("Shopping"), setAsideMinor = 1_000_000))
        l.savePlan(Plan(kind = PlanKind.BILL, name = "Vehicle insurance", amountMinor = 3_800_000, dueDay = LocalDate.of(today.year + 1, 4, 10).toEpochDay(), recurrence = Recurrence.YEARLY, categoryId = c("Insurance")))
        // Six months of history so the analytics graphs have shape.
        val places = listOf("PICKME" to "Transport", "KEELLS SUPER" to "Groceries", "UBER" to "Transport", "PICKME FOOD" to "Food & Dining", "CARGILLS" to "Groceries", "KOTTU HUT" to "Food & Dining")
        for (back in 1L..5L) {
            val first = today.withDayOfMonth(1).minusMonths(back)
            val days = first.lengthOfMonth()
            fun atDay(d: Int, h: Int) = first.plusDays(d - 1L).atTime(h, 0).atZone(zone).toInstant().toEpochMilli()
            l.addManual(TxnType.CREDIT, 18_500_000 + back * 150_000, Currency.LKR, cb, "ACME PVT LTD", c("Income"), null, atDay(1, 9))
            l.addManual(TxnType.DEBIT, 5_500_000, Currency.LKR, cb, "Rent", c("Rent"), null, atDay(2, 10))
            for (d in 1..days) {
                val amt = (180_000 + ((d * 7919 + back * 3301) % 520_000)).toLong()
                val (place, cat) = places[((d + back) % places.size).toInt()]
                l.addManual(TxnType.DEBIT, amt, Currency.LKR, cb, place, c(cat), null, atDay(d, 12 + (d % 9)))
            }
        }
        for (d in 1 until today.dayOfMonth) {
            val (place, cat) = places[d % places.size]
            l.addManual(TxnType.DEBIT, (250_000 + (d * 5309) % 400_000).toLong(), Currency.LKR, cb, place, c(cat), null, today.withDayOfMonth(d).atTime(13, 0).atZone(zone).toInstant().toEpochMilli())
        }
        // A freelance payment that arrived at the end of last month, counted toward this month.
        val early = l.addManual(TxnType.CREDIT, 2_500_000, Currency.LKR, cb, "CLIENT CO", c("Income"), null,
            today.withDayOfMonth(1).minusDays(2).atTime(16, 0).atZone(zone).toInstant().toEpochMilli())
        l.setFinanceMonth(early, m)
        l.saveGroup(lk.myfinance.data.MerchantGroup(name = "Ride apps", members = "PICKME|UBER"))
        l.saveGroup(lk.myfinance.data.MerchantGroup(name = "Food delivery", members = "PICKME FOOD|UBER EATS"))
        l.addManual(TxnType.DEBIT, 120_000, Currency.LKR, cb, "UBER", c("Transport"), null, at(2, 9))
        l.addManual(TxnType.DEBIT, 71_240, Currency.LKR, cb, "PICKME", c("Transport"), null, at(3, 11))
        l.addManual(TxnType.DEBIT, 500_000, Currency.LKR, cb, "FASHIONHUB", c("Shopping"), null, at(1, 17))
        l.saveGoal(SavingsGoal(name = "Emergency fund", targetMinor = 30_000_000, savedMinor = 12_000_000, startDay = today.minusMonths(8).toEpochDay(), deadlineDay = today.plusMonths(12).toEpochDay()))
        l.saveGoal(SavingsGoal(name = "Japan trip", targetMinor = 25_000_000, savedMinor = 4_800_000, startDay = today.minusMonths(6).toEpochDay(), deadlineDay = today.plusMonths(4).toEpochDay()))
        ctx
    }

    private fun shoot(name: String, theme: ThemeMode = ThemeMode.DARK, startDay: Int = 1, content: @Composable () -> Unit) {
        WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
        val app = seed(startDay)
        compose.waitUntil(10_000) { app.ledger.accounts.value.size >= 5 && app.ledger.plans.value.isNotEmpty() && app.ledger.limits.value.size >= 4 }
        compose.setContent {
            AppTheme(theme) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() } }
        }
        Thread.sleep(1500)
        compose.waitForIdle()
        val bmp = compose.activity.window.decorView.rootView.drawToBitmap()
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun home() = shoot("1-home") { HomeScreen {} }
    @Test fun homeLight() = shoot("1b-home-light", ThemeMode.LIGHT) { HomeScreen {} }
    @Test fun review() = shoot("2-review") { ReviewScreen {} }
    @Test fun budget() = shoot("3-budget") { BudgetScreen {} }
    @Test fun accounts() = shoot("4-accounts") { AccountsScreen() }
    @Test fun plans() = shoot("5-plans") { PlansScreen() }
    @Test fun limits() = shoot("6-limits") { LimitsScreen {} }
    @Test fun savings() = shoot("7-savings") { SavingsScreen {} }
    // A very tall screen so the whole scrolling page is captured in one image.
    @Config(qualifiers = "w390dp-h3400dp-xhdpi")
    @Test fun analytics() = shoot("9-analytics") { lk.myfinance.ui.AnalyticsScreen {} }
    @Config(qualifiers = "w390dp-h3400dp-xhdpi")
    @Test fun analyticsLight() = shoot("9b-analytics-light", ThemeMode.LIGHT) { lk.myfinance.ui.AnalyticsScreen {} }
    @Config(qualifiers = "w390dp-h1900dp-xhdpi")
    @Test fun budgetFull() = shoot("3c-budget-full") { BudgetScreen {} }
    @Config(qualifiers = "w390dp-h1900dp-xhdpi")
    @Test fun budgetFullLight() = shoot("3d-budget-full-light", ThemeMode.LIGHT) { BudgetScreen {} }
    @Config(qualifiers = "w390dp-h1900dp-xhdpi")
    @Test fun budgetPayday() = shoot("3e-budget-payday-25", startDay = 25) { BudgetScreen {} }
    @Config(qualifiers = "w390dp-h1400dp-xhdpi")
    @Test fun settings() = shoot("10-settings", startDay = 25) { lk.myfinance.ui.SettingsScreen {} }
    @Config(qualifiers = "w390dp-h3400dp-xhdpi")
    @Test fun analyticsPayday() = shoot("9c-analytics-payday-25", startDay = 25) { lk.myfinance.ui.AnalyticsScreen {} }
    @Test fun spending() = shoot("8-spending") { lk.myfinance.ui.SpendingScreen {} }
}

class TestApp : MyFinanceApp() {
    override fun openDatabase(): lk.myfinance.data.AppDatabase =
        androidx.room.Room.inMemoryDatabaseBuilder(this, lk.myfinance.data.AppDatabase::class.java).build()
}

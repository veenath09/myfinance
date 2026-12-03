package lk.myfinance

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import lk.myfinance.data.Account
import lk.myfinance.data.AccountType
import lk.myfinance.data.AppDatabase
import lk.myfinance.data.BudgetKind
import lk.myfinance.data.Category
import lk.myfinance.data.IncomeSource
import lk.myfinance.data.Ledger
import lk.myfinance.data.LedgerEvents
import lk.myfinance.data.Plan
import lk.myfinance.data.PlanKind
import lk.myfinance.data.SettingsRepo
import lk.myfinance.data.SpendLimit
import lk.myfinance.data.Txn
import lk.myfinance.data.TxnStatus
import lk.myfinance.domain.LimitScope
import lk.myfinance.domain.Period
import lk.myfinance.domain.Recurrence
import lk.myfinance.domain.Strength
import lk.myfinance.domain.TxnType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LedgerTest {
    private lateinit var db: AppDatabase
    private lateinit var ledger: Ledger
    private lateinit var scope: CoroutineScope
    private val newTxns = mutableListOf<Pair<Txn, Boolean>>()
    private val crossings = mutableListOf<Triple<String, Int, Boolean>>()

    @Before fun setUp() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        ledger = Ledger(db, SettingsRepo(ctx), scope)
        ledger.settings.updateBlocks { emptyList() }
        ledger.events = object : LedgerEvents {
            override fun onNewTransaction(txn: Txn, category: Category?, needsReason: Boolean) { newTxns += txn to needsReason }
            override fun onLimitCrossed(limit: SpendLimit, threshold: Int, breached: Boolean, spentMinor: Long, capMinor: Long?, count: Int) {
                crossings += Triple(limit.name, threshold, breached)
            }
        }
        ledger.seedIfNeeded()
    }

    @After fun tearDown() { db.close(); scope.cancel() }

    private val now get() = System.currentTimeMillis()
    private suspend fun cat(name: String) = db.categories().byName(name)!!

    @Test fun liveDebitIsPendingCategorisedAndUpdatesBalance() = runBlocking {
        val acc = db.accounts().upsert(Account(name = "Savings", institution = "Commercial Bank", type = AccountType.BANK, last4 = "1234", balanceMinor = 0))
        val id = ledger.ingestSms("COMBANK", "LKR 1,350.00 debited from A/C XX1234 at PICKME FOOD. Avl Bal LKR 238,400.00", now, live = true)
        val t = db.txns().get(id!!)!!
        assertEquals(TxnStatus.PENDING, t.status)
        assertEquals(cat("Food & Dining").id, t.categoryId)
        assertEquals(acc, t.accountId)
        assertEquals(23_840_000L, db.accounts().get(acc)!!.balanceMinor)
        assertEquals(1, newTxns.size)
    }

    @Test fun sampathRescanImportsHistoryWithoutDoubleCountingBalance() = runBlocking {
        val footer = "\nTo Inq Call 0112303050\nGet protected -Do not Share OTP"
        // You set the Sampath balance today; the 90-day re-scan then finds older messages.
        val acc = db.accounts().upsert(Account(name = "Sampath", institution = "Sampath Bank", type = AccountType.BANK, last4 = "4321", balanceMinor = 10_000_000, balanceUpdatedAt = now))
        val day = 24 * 3600 * 1000L
        ledger.ingestSms("SAMPATHTXN", "LKR 712.40 debited from AC **4321 for eCom PickMe 20000002$footer", now - 3 * day, live = false)
        ledger.ingestSms("SAMPATHTXN", "LKR 150,000.00 credited to AC **4321 for Remittance ID:[IR00USD000000]:REALIZE$footer", now - 2 * day, live = false)
        ledger.ingestSms("SAMPATHTXN", "LKR 5,000.00 debited from AC **4321 for eCom FASHIONHUB 10000001$footer", now - day, live = false)
        val all = db.txns().since(0)
        assertEquals(3, all.size)
        assertTrue(all.all { it.status == TxnStatus.CONFIRMED && it.accountId == acc })
        assertEquals(10_000_000L, db.accounts().get(acc)!!.balanceMinor) // already included in what you typed

        // Re-scanning again adds nothing.
        ledger.ingestSms("SAMPATHTXN", "LKR 5,000.00 debited from AC **4321 for eCom FASHIONHUB 10000001$footer", now - day, live = false)
        assertEquals(3, db.txns().since(0).size)

        // A new purchase after the balance was set does change it.
        ledger.ingestSms("SAMPATHTXN", "LKR 1,000.00 debited from AC **4321 for eCom PickMe 20000002$footer", now + 1000, live = true)
        assertEquals(9_900_000L, db.accounts().get(acc)!!.balanceMinor)
    }

    @Test fun duplicateSmsIsIgnored() = runBlocking {
        val body = "LKR 500.00 debited from A/C XX1234 at KEELLS SUPER Ref: ABC12345"
        assertNotNull(ledger.ingestSms("COMBANK", body, now, live = true))
        assertNull(ledger.ingestSms("COMBANK", body, now + 30_000, live = true))
        assertNull(ledger.ingestSms("HNB", "Purchase of LKR 500.00 at KEELLS SUPER card XX1234 ref ABC12345", now + 3_600_000, live = true))
    }

    @Test fun historyImportIsConfirmedAndSilent() = runBlocking {
        val id = ledger.ingestSms("SAMPATH", "Your A/C **7788 debited with Rs.930.50 at PICKME", now - 86_400_000, live = false)
        assertEquals(TxnStatus.CONFIRMED, db.txns().get(id!!)!!.status)
        assertTrue(newTxns.isEmpty())
    }

    @Test fun transferBetweenOwnAccounts() = runBlocking {
        db.accounts().upsert(Account(name = "A", institution = "COMBANK", type = AccountType.BANK, last4 = "1111"))
        db.accounts().upsert(Account(name = "B", institution = "HNB", type = AccountType.BANK, last4 = "2222"))
        val d = ledger.ingestSms("COMBANK", "LKR 20,000.00 debited from A/C XX1111 transferred to 2222", now, live = true)!!
        val c = ledger.ingestSms("HNB", "LKR 20,000.00 credited to A/C XX2222", now + 60_000, live = true)!!
        val transfers = cat("Transfers").id
        assertEquals(transfers, db.txns().get(d)!!.categoryId)
        assertEquals(transfers, db.txns().get(c)!!.categoryId)
        assertEquals(TxnStatus.CONFIRMED, db.txns().get(d)!!.status)
    }

    @Test fun firmLimitNeedsReasonAndHardLimitPausesApps() = runBlocking {
        db.limits().insert(SpendLimit(name = "Food week", scope = LimitScope.CATEGORY, categoryId = cat("Food & Dining").id, capMinor = 100_000, period = Period.WEEK, strength = Strength.FIRM))
        db.limits().insert(SpendLimit(name = "Daily", scope = LimitScope.TOTAL, capMinor = 150_000, period = Period.DAY, strength = Strength.HARD, blockedPackages = "com.example.food"))
        ledger.ingestSms("COMBANK", "LKR 800.00 debited from A/C XX1234 at PICKME FOOD", now, live = true)
        assertTrue(crossings.any { it.first == "Food week" && it.second == 80 && !it.third })
        assertTrue(newTxns.last().second.not())

        ledger.ingestSms("COMBANK", "LKR 900.00 debited from A/C XX1234 at UBER EATS", now + 180_000, live = true)
        assertTrue(crossings.any { it.first == "Food week" && it.third })
        assertTrue(crossings.any { it.first == "Daily" && it.third })
        assertTrue("breach should require a reason", newTxns.last().second)
        val blocks = ledger.settings.get().blocks
        assertEquals("com.example.food", blocks.single().pkg)

        val txnId = newTxns.last().first.id
        ledger.logReasonForTxn(txnId, "Team dinner")
        ledger.confirm(txnId, null, false)
        assertEquals(TxnStatus.CONFIRMED, db.txns().get(txnId)!!.status)
    }

    @Test fun hardLimitLooseningWaitsButTighteningApplies() = runBlocking {
        val id = db.limits().insert(SpendLimit(name = "Daily", scope = LimitScope.TOTAL, capMinor = 600_000, period = Period.DAY, strength = Strength.HARD))
        val limit = db.limits().get(id)!!
        val r = ledger.saveLimit(limit.copy(capMinor = 900_000))
        assertTrue(r is Ledger.SaveLimitResult.Scheduled)
        assertEquals(600_000L, db.limits().get(id)!!.capMinor)
        ledger.applyDuePendingChanges()
        assertEquals("not due yet", 600_000L, db.limits().get(id)!!.capMinor)

        assertEquals(Ledger.SaveLimitResult.Saved, ledger.saveLimit(limit.copy(capMinor = 500_000)))
        assertEquals(500_000L, db.limits().get(id)!!.capMinor)

        assertTrue(ledger.deleteLimit(db.limits().get(id)!!) is Ledger.SaveLimitResult.Scheduled)
        assertNotNull(db.limits().get(id))
    }

    @Test fun salaryMatchesIncomeSource() = runBlocking {
        val src = db.income().upsert(IncomeSource(name = "Salary", expectedMinor = 18_500_000, expectedDay = 25, accountId = null, matchText = "ACME"))
        val id = ledger.ingestSms("HNB", "LKR 185,000.00 credited to your account XXXXXX9012 from ACME PVT LTD", now, live = true)
        assertEquals(src, db.txns().get(id!!)!!.incomeSourceId)
    }

    @Test fun cardRepaymentIsTransferNotIncome() = runBlocking {
        db.accounts().upsert(Account(name = "Visa", institution = "Sampath", type = AccountType.CARD, last4 = "5678", balanceMinor = -4_620_000))
        val id = ledger.ingestSms("SAMPATH", "Payment of LKR 46,200.00 received for card ending 5678. Thank you", now, live = true)!!
        assertEquals(cat("Transfers").id, db.txns().get(id)!!.categoryId)
        assertEquals(0L, db.accounts().byLast4("5678")!!.balanceMinor)
    }

    @Test fun budgetCopiesForwardAndPlansRoll() = runBlocking {
        val m = YearMonth.of(2026, 11)
        ledger.setBudget(m, cat("Groceries").id, 3_000_000, BudgetKind.FLEXIBLE)
        ledger.ensureBudget(m.plusMonths(1))
        assertEquals(3_000_000L, db.budget().getMonth(202612).single().assignedMinor)

        val due = LocalDate.of(2026, 12, 5)
        val pid = db.plans().upsert(Plan(kind = PlanKind.BILL, name = "CEB", amountMinor = 450_000, dueDay = due.toEpochDay(), recurrence = Recurrence.MONTHLY, categoryId = null))
        ledger.markPlanDone(db.plans().getAll().first { it.id == pid })
        assertEquals(LocalDate.of(2027, 1, 5), LocalDate.ofEpochDay(db.plans().getAll().single().dueDay))
    }

    @Test fun rejectRevertsBalance() = runBlocking {
        val acc = db.accounts().upsert(Account(name = "Cash", institution = "Cash", type = AccountType.CASH, last4 = null, balanceMinor = 1_000_000))
        val id = ledger.addManual(TxnType.DEBIT, 250_000, lk.myfinance.domain.Currency.LKR, acc, "Kottu", null, null, now)
        assertEquals(750_000L, db.accounts().get(acc)!!.balanceMinor)
        ledger.reject(id)
        assertEquals(1_000_000L, db.accounts().get(acc)!!.balanceMinor)
    }
}

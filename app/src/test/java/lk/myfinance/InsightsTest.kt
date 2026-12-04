package lk.myfinance

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import lk.myfinance.data.AppDatabase
import lk.myfinance.data.Insights
import lk.myfinance.data.MIGRATION_1_2
import lk.myfinance.data.MIGRATION_2_3
import lk.myfinance.data.MerchantGroup
import lk.myfinance.data.Txn
import lk.myfinance.data.TxnSource
import lk.myfinance.data.TxnStatus
import lk.myfinance.domain.Currency
import lk.myfinance.domain.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class InsightsTest {
    private fun txn(merchant: String?, lkr: Long, at: Long = 1) = Txn(
        type = TxnType.DEBIT, amountMinor = lkr * 100, currency = Currency.LKR, accountId = null, accountLast4 = "4321",
        merchant = merchant, merchantKey = lk.myfinance.domain.SmsParser.merchantKey(merchant), reference = null, categoryId = null,
        occurredAt = at, status = TxnStatus.CONFIRMED, source = TxnSource.SMS,
    )

    private val spends = listOf(
        txn("PICKME", 646, 1), txn("PICKME", 900, 5), txn("UBER", 1_200, 3),
        txn("PICKME FOOD", 2_400, 2), txn("FASHIONHUB", 5_000, 4), txn(null, 300, 6),
    )
    private val toLkr: (Txn) -> Long = { it.amountMinor }

    @Test fun totalsPerPlaceBiggestFirst() {
        val p = Insights.byPlace(spends, toLkr)
        assertEquals(listOf("FASHIONHUB", "PICKME FOOD", "PICKME", "UBER", Insights.UNKNOWN), p.map { it.key })
        val pickme = p.first { it.key == "PICKME" }
        assertEquals(154_600L, pickme.totalMinor)
        assertEquals(2, pickme.count)
        assertEquals(5L, pickme.lastAt)
        assertEquals("Pickme Food", Insights.displayName("PICKME FOOD"))
        assertEquals("Unknown place", p.last().name)
    }

    @Test fun groupAddsUpItsPlacesOnly() {
        val places = Insights.byPlace(spends, toLkr)
        val rides = MerchantGroup(id = 1, name = "Ride apps", members = "PICKME|UBER|KANGAROO")
        val g = Insights.byGroup(listOf(rides), places).single()
        assertEquals(274_600L, g.totalMinor) // 646 + 900 + 1,200; PickMe Food is not a ride
        assertEquals(3, g.count)
        assertEquals(listOf("PICKME", "UBER"), g.places.map { it.key })
    }

    @Test fun ridePresetSkipsFoodDelivery() {
        val keys = listOf("PICKME", "PICKME FOOD", "UBER", "UBER EATS", "KANGAROO CABS", "FASHIONHUB")
        assertEquals(setOf("PICKME", "UBER", "KANGAROO CABS"), Insights.suggest(Insights.PRESETS.first { it.name == "Ride apps" }, keys))
        assertEquals(setOf("PICKME FOOD", "UBER EATS"), Insights.suggest(Insights.PRESETS.first { it.name == "Food delivery" }, keys))
    }

    @Test fun prettyNames() {
        assertEquals("Sample Holdings Lanka", Insights.pretty("SAMPLE HOLDINGS LANKA"))
        assertEquals("KFC", Insights.pretty("KFC"))
        assertEquals("PickMe", Insights.pretty("PickMe"))
    }
}

/** The installed app has a version 1 database; the upgrade must keep every row and add the groups table. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35])
class MigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test fun v1ToV2KeepsTransactions() {
        helper.createDatabase("mig.db", 1).apply {
            execSQL("INSERT INTO Account (id, name, institution, type, last4, currency, balanceMinor, includeInBudget, trackSms, archived) VALUES (1, 'Sampath', 'Sampath Bank', 'BANK', '4321', 'LKR', 1000000, 1, 1, 0)")
            execSQL("INSERT INTO Txn (id, type, amountMinor, currency, accountId, accountLast4, merchant, merchantKey, occurredAt, status, source, createdAt) VALUES (1, 'DEBIT', 71240, 'LKR', 1, '4321', 'PICKME', 'PICKME', 1000, 'CONFIRMED', 'SMS', 1000)")
            close()
        }
        helper.runMigrationsAndValidate("mig.db", 2, true, MIGRATION_1_2).close()

        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3).allowMainThreadQueries().build()
        kotlinx.coroutines.runBlocking {
            assertEquals(71_240L, db.txns().get(1)!!.amountMinor)
            assertEquals("Sampath", db.accounts().get(1)!!.name)
            db.groups().upsert(MerchantGroup(name = "Ride apps", members = "PICKME"))
        }
        db.close()
    }

    @Test fun v2ToV3KeepsTransactionsInTheirOwnMonth() {
        helper.createDatabase("mig3.db", 2).apply {
            execSQL("INSERT INTO Txn (id, type, amountMinor, currency, accountId, accountLast4, merchant, merchantKey, occurredAt, status, source, createdAt) VALUES (1, 'CREDIT', 15000000, 'LKR', NULL, '4321', 'NAME', 'NAME', 1000, 'CONFIRMED', 'SMS', 1000)")
            close()
        }
        helper.runMigrationsAndValidate("mig3.db", 3, true, MIGRATION_2_3).close()

        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig3.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3).allowMainThreadQueries().build()
        kotlinx.coroutines.runBlocking {
            val t = db.txns().get(1)!!
            assertEquals(15_000_000L, t.amountMinor)
            assertNull(t.financeMonth)
        }
        db.close()
    }
}

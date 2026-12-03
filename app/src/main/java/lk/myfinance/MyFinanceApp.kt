package lk.myfinance

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import lk.myfinance.data.AppDatabase
import lk.myfinance.data.Ledger
import lk.myfinance.data.SettingsRepo
import lk.myfinance.notify.Notifier
import lk.myfinance.work.Jobs

open class MyFinanceApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var ledger: Ledger
        private set
    lateinit var notifier: Notifier
        private set

    override fun onCreate() {
        super.onCreate()
        val db = openDatabase()
        notifier = Notifier(this)
        ledger = Ledger(db, SettingsRepo(this), appScope)
        ledger.events = notifier.ledgerEvents(ledger)
        notifier.createChannels()
        appScope.launch {
            ledger.seedIfNeeded()
            ledger.housekeeping()
        }
        // WorkManager may be unavailable in tests; the app still works without the periodic job.
        runCatching { Jobs.schedule(this) }
    }

    /** Tests swap this for a plain in-memory database (SQLCipher's native code doesn't run on the JVM). */
    protected open fun openDatabase(): AppDatabase = AppDatabase.build(this)
}

val android.content.Context.app: MyFinanceApp get() = applicationContext as MyFinanceApp

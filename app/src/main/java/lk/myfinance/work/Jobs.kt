package lk.myfinance.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import lk.myfinance.app
import lk.myfinance.sms.SmsImporter
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

object Jobs {
    fun schedule(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "myfinance-periodic",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<PeriodicWorker>(3, TimeUnit.HOURS).build(),
        )
    }
}

/**
 * Every few hours: catch SMS the receiver missed, apply hard-limit changes whose cooling-off
 * ended, roll recurring plans, send bill reminders, and clear old raw SMS text.
 */
class PeriodicWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        val ledger = app.ledger
        ledger.seedIfNeeded()
        val s = ledger.settings.get()
        if (s.onboarded && s.lastSmsScanAt > 0) {
            SmsImporter.import(applicationContext, s.lastSmsScanAt, liveAfter = s.lastSmsScanAt)
        }
        ledger.housekeeping()
        remindPlans()
        return Result.success()
    }

    private suspend fun remindPlans() {
        val app = applicationContext.app
        val ledger = app.ledger
        val today = LocalDate.now(ledger.zone)
        val reminded = ledger.settings.get().reminded
        for (p in ledger.db.plans().getAll()) {
            if (!p.remind) continue
            val due = LocalDate.ofEpochDay(p.dueDay)
            val days = ChronoUnit.DAYS.between(today, due)
            val whenText = when (days) {
                3L -> "is due in 3 days"
                0L -> "is due today"
                else -> continue
            }
            val key = "${p.id}:${p.dueDay}:$days"
            if (key in reminded) continue
            app.notifier.planReminder(p, whenText, ledger.fmt(p.amountMinor))
            ledger.settings.addReminded(key)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Jobs.schedule(context)
    }
}

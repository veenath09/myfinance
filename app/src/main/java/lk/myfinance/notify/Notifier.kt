package lk.myfinance.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import lk.myfinance.MainActivity
import lk.myfinance.R
import lk.myfinance.app
import lk.myfinance.data.Category
import lk.myfinance.data.Ledger
import lk.myfinance.data.LedgerEvents
import lk.myfinance.data.Plan
import lk.myfinance.data.SpendLimit
import lk.myfinance.data.Txn
import lk.myfinance.data.TxnStatus
import lk.myfinance.domain.Money
import lk.myfinance.domain.Strength
import lk.myfinance.domain.TxnType

class Notifier(private val context: Context) {

    fun createChannels() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_TXN, "New transactions", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "A debit or credit was found in your SMS"
        })
        nm.createNotificationChannel(NotificationChannel(CH_LIMIT, "Limit alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "You are close to or over a spending limit"
        })
        nm.createNotificationChannel(NotificationChannel(CH_PLAN, "Bills and plans", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Reminders before a bill or planned spend is due"
        })
    }

    private fun canPost() = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(route: String, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        context, requestCode,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(txnId: Long, action: String): PendingIntent = PendingIntent.getBroadcast(
        context, (txnId * 10 + action.length).toInt(),
        Intent(context, NotificationActionReceiver::class.java).setAction(action).putExtra(EXTRA_TXN, txnId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun locked(title: String, intent: PendingIntent) =
        NotificationCompat.Action.Builder(0, title, intent).setAuthenticationRequired(true).build()

    /** On the lock screen, show only a generic line instead of amounts and merchants. */
    private fun NotificationCompat.Builder.hideOnLockScreen(channel: String, publicText: String) = apply {
        setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        setPublicVersion(
            NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(publicText)
                .build(),
        )
    }

    fun ledgerEvents(ledger: Ledger) = object : LedgerEvents {
        override fun onNewTransaction(txn: Txn, category: Category?, needsReason: Boolean) {
            if (!canPost()) return
            val amount = Money.format(txn.amountMinor, txn.currency)
            val verb = if (txn.type == TxnType.CREDIT) "credited" else "debited"
            val where = txn.merchant?.let { if (txn.type == TxnType.CREDIT) " from $it" else " at $it" }.orEmpty()
            val b = NotificationCompat.Builder(context, CH_TXN)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("$amount $verb$where")
                .setContentIntent(openApp("review", txn.id.toInt()))
                .setAutoCancel(true)
                .hideOnLockScreen(CH_TXN, "New transaction")
            if (txn.status == TxnStatus.PENDING) {
                b.setContentText("${category?.name ?: "Uncategorised"}? Tap to review")
                // A firm/hard breach needs a typed reason, so Confirm opens the app.
                // Both buttons need the phone unlocked first (Android 12+), so nobody can act on them from the lock screen.
                b.addAction(locked("Confirm", if (needsReason) openApp("review", 400_000 + txn.id.toInt()) else action(txn.id, ACTION_CONFIRM)))
                b.addAction(locked("Not mine", action(txn.id, ACTION_REJECT)))
            } else {
                b.setContentText("Filed under ${category?.name ?: "Other"}")
            }
            NotificationManagerCompat.from(context).notify(txnNotificationId(txn.id), b.build())
        }

        override fun onLimitCrossed(limit: SpendLimit, threshold: Int, breached: Boolean, spentMinor: Long, capMinor: Long?, count: Int) {
            if (!canPost()) return
            val spent = ledger.fmt(spentMinor)
            val title = when {
                breached && limit.strength == Strength.HARD -> "Hard limit broken: ${limit.name}"
                breached -> "Over limit: ${limit.name}"
                else -> "${limit.name}: $threshold% used"
            }
            val text = buildString {
                append(spent)
                capMinor?.let { append(" of ").append(ledger.fmt(it)) }
                limit.countCap?.let { append(" · $count of $it times") }
                if (breached && limit.strength == Strength.FIRM) append(". Add a reason when you review it.")
                if (breached && limit.strength == Strength.HARD && limit.blockedPackages.isNotBlank()) append(". Chosen apps are paused.")
            }
            val n = NotificationCompat.Builder(context, CH_LIMIT)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(if (breached) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(openApp(if (breached) "review" else "limits", 100_000 + limit.id.toInt()))
                .setAutoCancel(true)
                .hideOnLockScreen(CH_LIMIT, "Limit update")
                .build()
            NotificationManagerCompat.from(context).notify(200_000 + limit.id.toInt(), n)
        }
    }

    fun planReminder(plan: Plan, whenText: String, amount: String) {
        if (!canPost()) return
        val n = NotificationCompat.Builder(context, CH_PLAN)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${plan.name} $whenText")
            .setContentText(amount)
            .setContentIntent(openApp("plans", 300_000 + plan.id.toInt()))
            .setAutoCancel(true)
            .hideOnLockScreen(CH_PLAN, "Upcoming payment")
            .build()
        NotificationManagerCompat.from(context).notify(300_000 + plan.id.toInt(), n)
    }

    fun cancelTxn(txnId: Long) = NotificationManagerCompat.from(context).cancel(txnNotificationId(txnId))

    private fun txnNotificationId(id: Long) = 1_000_000 + (id % 1_000_000).toInt()

    companion object {
        const val CH_TXN = "txn"
        const val CH_LIMIT = "limit"
        const val CH_PLAN = "plan"
        const val ACTION_CONFIRM = "lk.myfinance.CONFIRM"
        const val ACTION_REJECT = "lk.myfinance.REJECT"
        const val EXTRA_TXN = "txn"
    }
}

/** Confirm / Not mine buttons on the transaction notification. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Notifier.EXTRA_TXN, -1)
        if (id < 0) return
        val app = context.app
        val pending = goAsync()
        app.appScope.launch {
            try {
                when (intent.action) {
                    Notifier.ACTION_CONFIRM -> if (id !in app.ledger.reasonNeeded.value) app.ledger.confirm(id, null, false)
                    Notifier.ACTION_REJECT -> app.ledger.reject(id)
                }
                app.notifier.cancelTxn(id)
            } finally {
                pending.finish()
            }
        }
    }
}

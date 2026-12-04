package lk.myfinance.sms

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import lk.myfinance.app

/** Live: every incoming SMS. Multi-part messages are joined per sender. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val messages = parts.groupBy { it.displayOriginatingAddress.orEmpty() }.map { (sender, list) ->
            Triple(sender, list.joinToString("") { it.displayMessageBody.orEmpty() }, list.first().timestampMillis)
        }
        val app = context.app
        val pending = goAsync()
        app.appScope.launch {
            try {
                for ((sender, body, at) in messages) app.ledger.ingestSms(sender, body, at, live = true)
            } finally {
                pending.finish()
            }
        }
    }
}

object SmsImporter {
    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    /** Live SMS permission: without it Android never tells the app a message arrived. */
    fun canReceive(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED

    /** Picks up anything that arrived since the last scan (as new, so it's confirmed and notified like live SMS). */
    suspend fun catchUp(context: Context): Int {
        val s = context.app.ledger.settings.get()
        if (!s.onboarded || !hasPermission(context)) return 0
        val since = if (s.lastSmsScanAt > 0) s.lastSmsScanAt else System.currentTimeMillis() - 24L * 3600 * 1000
        return import(context, since, liveAfter = since)
    }

    /**
     * Reads the inbox from [since]. History (older than [liveAfter]) is imported silently as
     * confirmed; newer messages the receiver may have missed are treated as live.
     * Returns the number of transactions added.
     */
    suspend fun import(context: Context, since: Long, liveAfter: Long = Long.MAX_VALUE): Int {
        if (!hasPermission(context)) return 0
        val ledger = context.app.ledger
        val rows = mutableListOf<Triple<String, String, Long>>()
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.DATE} > ?",
            arrayOf(since.toString()),
            "${Telephony.Sms.DATE} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                rows += Triple(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getLong(2))
            }
        }
        var added = 0
        for ((sender, body, at) in rows) {
            if (ledger.ingestSms(sender, body, at, live = at > liveAfter) != null) added++
        }
        ledger.settings.setLastScan(rows.maxOfOrNull { it.third } ?: System.currentTimeMillis())
        return added
    }
}

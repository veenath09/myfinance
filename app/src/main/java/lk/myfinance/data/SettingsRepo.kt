package lk.myfinance.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import lk.myfinance.domain.Currency
import lk.myfinance.domain.FinanceMonth
import lk.myfinance.domain.SmsParser

enum class ThemeMode { SYSTEM, DARK, LIGHT }

/** One app locked by a broken HARD limit. */
data class Block(
    val pkg: String,
    val limitId: Long,
    val limitName: String,
    val until: Long,
    /** When the pause screen was first shown; the override countdown runs from here. */
    val countdownStartedAt: Long? = null,
    /** After a justified override the app is usable until this time. */
    val overrideUntil: Long? = null,
)

data class Settings(
    val displayCurrency: Currency = Currency.LKR,
    val lkrPerUsd: Double = 300.0,
    val theme: ThemeMode = ThemeMode.DARK,
    val onboarded: Boolean = false,
    val lastSmsScanAt: Long = 0,
    val senders: Set<String> = SmsParser.DEFAULT_SENDERS,
    val partnerPhone: String = "",
    val overrideCountdownMin: Int = 10,
    val blocks: List<Block> = emptyList(),
    val reminded: Set<String> = emptySet(),
    /** Day of the month a finance month starts (1–28). 1 = calendar months. */
    val monthStartDay: Int = 1,
    /** When the live SMS receiver last ran, and what happened (no message text is stored). */
    val lastLiveSmsAt: Long = 0,
    val lastLiveSmsOutcome: String = "",
)

private val Context.store: DataStore<Preferences> by preferencesDataStore("settings")

class SettingsRepo(private val context: Context) {
    private object K {
        val currency = stringPreferencesKey("currency")
        val rate = doublePreferencesKey("rate")
        val theme = stringPreferencesKey("theme")
        val onboarded = booleanPreferencesKey("onboarded")
        val lastScan = longPreferencesKey("last_scan")
        val senders = stringSetPreferencesKey("senders")
        val partner = stringPreferencesKey("partner")
        val countdown = longPreferencesKey("countdown_min")
        val blocks = stringSetPreferencesKey("blocks")
        val reminded = stringSetPreferencesKey("reminded")
        val monthStart = longPreferencesKey("month_start_day")
        val lastLiveAt = longPreferencesKey("last_live_sms_at")
        val lastLiveOutcome = stringPreferencesKey("last_live_sms_outcome")
    }

    val flow: Flow<Settings> = context.store.data.map { p ->
        Settings(
            displayCurrency = p[K.currency]?.let { runCatching { Currency.valueOf(it) }.getOrNull() } ?: Currency.LKR,
            lkrPerUsd = p[K.rate] ?: 300.0,
            theme = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
            onboarded = p[K.onboarded] ?: false,
            lastSmsScanAt = p[K.lastScan] ?: 0,
            senders = p[K.senders] ?: SmsParser.DEFAULT_SENDERS,
            partnerPhone = p[K.partner] ?: "",
            overrideCountdownMin = (p[K.countdown] ?: 10L).toInt(),
            blocks = p[K.blocks].orEmpty().mapNotNull(::decodeBlock),
            reminded = p[K.reminded].orEmpty(),
            monthStartDay = FinanceMonth.clampDay((p[K.monthStart] ?: 1L).toInt()),
            lastLiveSmsAt = p[K.lastLiveAt] ?: 0,
            lastLiveSmsOutcome = p[K.lastLiveOutcome].orEmpty(),
        )
    }

    suspend fun get(): Settings = flow.first()

    suspend fun setCurrency(c: Currency) = context.store.edit { it[K.currency] = c.name }
    suspend fun setRate(r: Double) = context.store.edit { it[K.rate] = r }
    suspend fun setTheme(t: ThemeMode) = context.store.edit { it[K.theme] = t.name }
    suspend fun setOnboarded() = context.store.edit { it[K.onboarded] = true }
    suspend fun setLastScan(at: Long) = context.store.edit { it[K.lastScan] = at }
    suspend fun setSenders(s: Set<String>) = context.store.edit { it[K.senders] = s }
    suspend fun setPartner(phone: String) = context.store.edit { it[K.partner] = phone.trim() }
    suspend fun setLastLiveSms(at: Long, outcome: String) = context.store.edit { it[K.lastLiveAt] = at; it[K.lastLiveOutcome] = outcome }
    suspend fun setMonthStartDay(day: Int) = context.store.edit { it[K.monthStart] = FinanceMonth.clampDay(day).toLong() }
    suspend fun setCountdown(min: Int) = context.store.edit { it[K.countdown] = min.toLong() }

    suspend fun addReminded(key: String) = context.store.edit {
        // Keep the set small: drop keys for days long gone.
        it[K.reminded] = (it[K.reminded].orEmpty() + key).toList().takeLast(200).toSet()
    }

    suspend fun updateBlocks(transform: (List<Block>) -> List<Block>) = context.store.edit { p ->
        val now = System.currentTimeMillis()
        val current = p[K.blocks].orEmpty().mapNotNull(::decodeBlock)
        p[K.blocks] = transform(current).filter { it.until > now }.map(::encodeBlock).toSet()
    }

    private fun encodeBlock(b: Block) = listOf(
        b.pkg, b.limitId, b.limitName.replace("|", "/"), b.until, b.countdownStartedAt ?: "", b.overrideUntil ?: "",
    ).joinToString("|")

    private fun decodeBlock(s: String): Block? = runCatching {
        val f = s.split("|")
        Block(f[0], f[1].toLong(), f[2], f[3].toLong(), f[4].toLongOrNull(), f[5].toLongOrNull())
    }.getOrNull()
}

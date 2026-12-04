package lk.myfinance.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import lk.myfinance.domain.Categorizer
import lk.myfinance.domain.Currency
import lk.myfinance.domain.FinanceMonth
import lk.myfinance.domain.LimitsEngine
import lk.myfinance.domain.Matching
import lk.myfinance.domain.Money
import lk.myfinance.domain.ParseResult
import lk.myfinance.domain.ParsedSms
import lk.myfinance.domain.SmsParser
import lk.myfinance.domain.SpendItem
import lk.myfinance.domain.Strength
import lk.myfinance.domain.TxnFingerprint
import lk.myfinance.domain.TxnType
import lk.myfinance.domain.BudgetMath
import lk.myfinance.domain.Recurrence
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/** Events the UI layer turns into notifications or the lock screen. */
interface LedgerEvents {
    fun onNewTransaction(txn: Txn, category: Category?, needsReason: Boolean)
    fun onLimitCrossed(limit: SpendLimit, threshold: Int, breached: Boolean, spentMinor: Long, capMinor: Long?, count: Int)
}

@OptIn(ExperimentalCoroutinesApi::class)
class Ledger(
    val db: AppDatabase,
    val settings: SettingsRepo,
    private val scope: CoroutineScope,
    var events: LedgerEvents? = null,
) {
    private val ingestLock = Mutex()
    val zone: ZoneId get() = ZoneId.systemDefault()

    // ---------- Observed state ----------
    val settingsState: StateFlow<Settings> = settings.flow.stateIn(scope, SharingStarted.Eagerly, Settings())
    val categories: StateFlow<List<Category>> = db.categories().observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val accounts: StateFlow<List<Account>> = db.accounts().observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val limits: StateFlow<List<SpendLimit>> = db.limits().observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val pendingLimitChanges: StateFlow<List<PendingLimitChange>> = db.limits().observePending().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val pendingTxns: StateFlow<List<Txn>> = db.txns().observePending().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val goals: StateFlow<List<SavingsGoal>> = db.goals().observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val plans: StateFlow<List<Plan>> = db.plans().observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val income: StateFlow<List<IncomeSource>> = db.income().observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val unparsed: StateFlow<List<UnparsedSms>> = db.unparsed().observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val allTxns: Flow<List<Txn>> = db.txns().observeAll()
    val groups: StateFlow<List<MerchantGroup>> = db.groups().observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val reasonNeeded: StateFlow<List<Long>> = db.limitEvents().observeReasonNeeded().stateIn(scope, SharingStarted.Eagerly, emptyList())

    // ---------- Finance months ----------
    val monthStartDay: Int get() = settingsState.value.monthStartDay

    /** The finance month today is in. */
    fun currentMonth(): YearMonth = FinanceMonth.of(LocalDate.now(zone), monthStartDay)
    fun monthStart(m: YearMonth): LocalDate = FinanceMonth.start(m, monthStartDay)
    fun monthLast(m: YearMonth): LocalDate = FinanceMonth.last(m, monthStartDay)
    fun monthDays(m: YearMonth): Int = FinanceMonth.lengthInDays(m, monthStartDay)

    fun dateOf(t: Txn): LocalDate = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()

    /** The finance month [t] counts toward: the month it was moved to, else the one its date falls in. */
    fun financeMonthOf(t: Txn, startDay: Int = monthStartDay): YearMonth =
        t.financeMonth?.let(FinanceMonth::fromKey) ?: FinanceMonth.of(dateOf(t), startDay)

    /** True when [t] was moved away from the month its date falls in. */
    fun isMoved(t: Txn): Boolean = t.financeMonth != null && financeMonthOf(t) != FinanceMonth.of(dateOf(t), monthStartDay)

    /**
     * Transactions counting toward finance month [month]. Reads a wide window, because a moved
     * income can sit up to two months away, then keeps those that belong.
     */
    fun txnsInMonth(month: YearMonth): Flow<List<Txn>> = settingsState
        .map { it.monthStartDay }
        .distinctUntilChanged()
        .flatMapLatest { sd ->
            val from = FinanceMonth.start(month.minusMonths(2), sd).atStartOfDay(zone).toInstant().toEpochMilli()
            val to = FinanceMonth.endExclusive(month.plusMonths(2), sd).atStartOfDay(zone).toInstant().toEpochMilli()
            db.txns().observeBetween(from, to).map { list -> list.filter { financeMonthOf(it, sd) == month } }
        }

    /** From a week before this month began: enough for any day/week/month limit plus yesterday's rollover. */
    fun recentTxns(): Flow<List<Txn>> = db.txns().observeBetween(recentFrom(LocalDate.now(zone)), Long.MAX_VALUE)

    private fun recentFrom(today: LocalDate): Long {
        val monthStart = minOf(today.withDayOfMonth(1), FinanceMonth.start(FinanceMonth.of(today, monthStartDay), monthStartDay))
        return monthStart.minusDays(8).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** Count an income toward finance month [month] (null puts it back in its own month). Only that one transaction changes. */
    suspend fun setFinanceMonth(txnId: Long, month: YearMonth?) {
        val t = db.txns().get(txnId) ?: return
        // Read the saved start day, not the cached one, so a just-changed setting is respected.
        val natural = FinanceMonth.of(dateOf(t), settings.get().monthStartDay)
        val key = month?.takeIf { it != natural }?.let(FinanceMonth::key)
        db.txns().update(t.copy(financeMonth = key))
    }

    fun budgetFor(month: YearMonth): Flow<List<BudgetLine>> = db.budget().observeMonth(monthKey(month))

    // ---------- Helpers ----------
    fun monthKey(m: YearMonth) = m.year * 100 + m.monthValue

    fun toLkr(minor: Long, currency: Currency, s: Settings = settingsState.value) =
        Money.convert(minor, currency, Currency.LKR, s.lkrPerUsd)

    /** Format an LKR amount in the user's display currency. */
    fun fmt(lkrMinor: Long, showSign: Boolean = false, s: Settings = settingsState.value): String =
        Money.format(Money.convert(lkrMinor, Currency.LKR, s.displayCurrency, s.lkrPerUsd), s.displayCurrency, showSign)

    /** True when this transaction counts as spending. */
    /** Money in that counts as income (not refunds into a card, not transfers between your accounts). */
    fun isIncome(t: Txn, cats: Map<Long, Category>): Boolean =
        t.type == TxnType.CREDIT && t.status != TxnStatus.REJECTED && (t.categoryId?.let { cats[it]?.isIncome } ?: true)

    fun isSpend(t: Txn, cats: Map<Long, Category>): Boolean {
        if (t.type != TxnType.DEBIT || t.status == TxnStatus.REJECTED) return false
        if (t.accountId != null && accounts.value.any { it.id == t.accountId && !it.includeInBudget }) return false
        val c = t.categoryId?.let { cats[it] } ?: return true
        return !c.isTransfer && !c.isIncome
    }

    fun spendItems(txns: List<Txn>, cats: Map<Long, Category>, s: Settings = settingsState.value): List<SpendItem> =
        txns.filter { isSpend(it, cats) }.map {
            SpendItem(it.id, toLkr(it.amountMinor, it.currency, s), it.categoryId, it.merchantKey, it.occurredAt)
        }

    // ---------- Setup ----------
    suspend fun seedIfNeeded() {
        if (db.categories().getAll().isEmpty()) db.categories().insertAll(AppDatabase.DEFAULT_CATEGORIES)
    }

    // ---------- SMS intake ----------
    /**
     * @param live true for a message that just arrived (pending + notification + limit checks);
     *             false for history import (confirmed with the suggested category, silent).
     */
    suspend fun ingestSms(sender: String, body: String, receivedAt: Long, live: Boolean): Long? = ingestLock.withLock {
        val s = settings.get()
        val r = SmsParser.parse(sender, body, s.senders)
        val id = when (r) {
            is ParseResult.Parsed -> addParsed(r.sms, sender, body, receivedAt, live)
            ParseResult.Unparsed -> {
                if (db.unparsed().count(sender, body) == 0) db.unparsed().insert(UnparsedSms(sender = sender, body = body, receivedAt = receivedAt))
                null
            }
            else -> null
        }
        // For the SMS check in Settings: only messages from a bank, and only what happened, never the text.
        if (live && (r is ParseResult.Parsed || SmsParser.isAllowedSender(sender, s.senders))) {
            val outcome = when {
                r is ParseResult.Parsed && id != null -> "Added"
                r is ParseResult.Parsed -> "Skipped: already added, or its account has SMS tracking off"
                r == ParseResult.Unparsed -> "Couldn't read it. It's in Review"
                r is ParseResult.Ignored -> "Ignored (${r.reason})"
                else -> "Not a transaction"
            }
            settings.setLastLiveSms(receivedAt, "$sender · $outcome")
        }
        id
    }

    private suspend fun addParsed(p: ParsedSms, sender: String, body: String, at: Long, live: Boolean): Long? {
        val account = p.accountLast4?.let { db.accounts().byLast4(it) }
        if (account != null && !account.trackSms) return null

        val recent = db.txns().since(at - Matching.TRANSFER_WINDOW_MS)
        val fp = TxnFingerprint(0, p.type, p.amountMinor, p.currency, p.accountLast4, p.reference, at)
        val recentFps = recent.map { TxnFingerprint(it.id, it.type, it.amountMinor, it.currency, it.accountLast4, it.reference, it.occurredAt) }
        if (Matching.findDuplicate(fp, recentFps) != null) return null
        if (p.reference != null && db.txns().byReference(p.reference)?.amountMinor == p.amountMinor) return null

        val key = SmsParser.merchantKey(p.merchant)
        val myLast4 = db.accounts().getAll().mapNotNull { it.last4 }.toSet()
        val pair = Matching.findTransferPair(fp, recentFps, myLast4)

        var type = p.type
        var categoryName = Categorizer.suggest(key, p.type, p.isAtm)
        // A credit into a card account is a card repayment, not income.
        if (account?.type == AccountType.CARD && p.type == TxnType.CREDIT) categoryName = "Transfers"
        if (pair != null) categoryName = "Transfers"

        val rule = key?.let { db.merchantRules().get(it) }
        val category = rule?.categoryId?.let { id -> db.categories().getAll().firstOrNull { it.id == id } }
            ?: db.categories().byName(categoryName)
        val status = when {
            !live -> TxnStatus.CONFIRMED
            rule?.autoConfirm == true -> TxnStatus.CONFIRMED
            pair != null -> TxnStatus.CONFIRMED
            else -> TxnStatus.PENDING
        }

        val incomeId = if (type == TxnType.CREDIT && category?.isIncome == true) matchIncome(p, account, body) else null

        val txn = Txn(
            type = type, amountMinor = p.amountMinor, currency = p.currency, accountId = account?.id,
            accountLast4 = p.accountLast4, merchant = p.merchant, merchantKey = key, reference = p.reference,
            categoryId = category?.id, occurredAt = at, status = status, source = TxnSource.SMS,
            smsSender = sender, smsBody = body, balanceAfterMinor = p.balanceMinor, incomeSourceId = incomeId,
            transferPairId = pair?.id,
        )
        val id = db.txns().insert(txn)
        val saved = txn.copy(id = id)

        if (pair != null) {
            db.txns().get(pair.id)?.let { other ->
                val transfers = db.categories().byName("Transfers")
                db.txns().update(other.copy(transferPairId = id, categoryId = transfers?.id ?: other.categoryId, status = TxnStatus.CONFIRMED))
            }
        }
        if (p.isAtm) moveToCashWallet(saved)
        if (account != null) applyBalance(account, saved, p.balanceMinor)

        if (live) {
            val needsReason = checkLimits(saved)
            events?.onNewTransaction(saved, category, needsReason)
        }
        return id
    }

    private suspend fun matchIncome(p: ParsedSms, account: Account?, body: String): Long? {
        val sources = db.income().getAll()
        val text = (p.merchant.orEmpty() + " " + body).uppercase()
        sources.firstOrNull { s -> s.matchText?.isNotBlank() == true && text.contains(s.matchText.uppercase()) }?.let { return it.id }
        return sources.firstOrNull { s ->
            (s.accountId == null || s.accountId == account?.id) &&
                abs(p.amountMinor - s.expectedMinor) <= s.expectedMinor / 4
        }?.id
    }

    private suspend fun moveToCashWallet(t: Txn) {
        val cash = db.accounts().cashWallet() ?: return
        db.accounts().upsert(cash.copy(balanceMinor = cash.balanceMinor + toLkr(t.amountMinor, t.currency)))
    }

    private suspend fun applyBalance(account: Account, t: Txn, smsBalance: Long?) {
        // The balance is already correct as of balanceUpdatedAt (you typed it in, or a later SMS set it).
        // Older transactions, e.g. from a 90-day re-scan, are already inside that figure, so leave it alone.
        val asOf = account.balanceUpdatedAt
        if (asOf != null && t.occurredAt <= asOf) return
        // Card SMS "balance" is usually available credit, so cards always use arithmetic.
        if (smsBalance != null && account.type != AccountType.CARD) {
            db.accounts().upsert(account.copy(balanceMinor = smsBalance, balanceUpdatedAt = t.occurredAt))
        } else {
            val delta = signedAmountIn(t, account.currency)
            db.accounts().upsert(account.copy(balanceMinor = account.balanceMinor + delta, balanceUpdatedAt = t.occurredAt))
        }
    }

    private fun signedAmountIn(t: Txn, currency: Currency): Long {
        val s = settingsState.value
        val amt = Money.convert(t.amountMinor, t.currency, currency, s.lkrPerUsd)
        return if (t.type == TxnType.CREDIT) amt else -amt
    }

    // ---------- Manual + review actions ----------
    suspend fun addManual(
        type: TxnType, amountMinor: Long, currency: Currency, accountId: Long?, merchant: String?,
        categoryId: Long?, note: String?, at: Long,
    ): Long {
        val account = accountId?.let { db.accounts().get(it) }
        val txn = Txn(
            type = type, amountMinor = amountMinor, currency = currency, accountId = accountId,
            accountLast4 = account?.last4, merchant = merchant?.trim()?.takeIf { it.isNotEmpty() },
            merchantKey = SmsParser.merchantKey(merchant), reference = null, categoryId = categoryId, note = note,
            occurredAt = at, status = TxnStatus.CONFIRMED, source = TxnSource.MANUAL,
        )
        val id = db.txns().insert(txn)
        if (account != null) applyBalance(account, txn.copy(id = id), null)
        checkLimits(txn.copy(id = id))
        return id
    }

    suspend fun confirm(txnId: Long, categoryId: Long?, rememberMerchant: Boolean, note: String? = null) {
        val t = db.txns().get(txnId) ?: return
        val updated = t.copy(status = TxnStatus.CONFIRMED, categoryId = categoryId ?: t.categoryId, note = note ?: t.note)
        db.txns().update(updated)
        if (rememberMerchant && t.merchantKey != null && updated.categoryId != null) {
            db.merchantRules().upsert(MerchantRule(t.merchantKey, updated.categoryId, autoConfirm = true))
        }
        if (categoryId != null && categoryId != t.categoryId) recheckAfterEdit(updated)
    }

    suspend fun confirmAll(ids: List<Long>) = ids.forEach { confirm(it, null, false) }

    suspend fun reject(txnId: Long) {
        val t = db.txns().get(txnId) ?: return
        db.txns().update(t.copy(status = TxnStatus.REJECTED))
        val account = t.accountId?.let { db.accounts().get(it) }
        if (account != null && t.balanceAfterMinor == null) {
            db.accounts().upsert(account.copy(balanceMinor = account.balanceMinor - signedAmountIn(t, account.currency)))
        }
    }

    suspend fun updateTxn(t: Txn) {
        val old = db.txns().get(t.id) ?: return
        db.txns().update(t.copy(merchantKey = SmsParser.merchantKey(t.merchant)))
        val account = t.accountId?.let { db.accounts().get(it) }
        if (account != null && old.accountId == t.accountId && old.status != TxnStatus.REJECTED) {
            val diff = signedAmountIn(t, account.currency) - signedAmountIn(old, account.currency)
            if (diff != 0L) db.accounts().upsert(account.copy(balanceMinor = account.balanceMinor + diff))
        }
    }

    suspend fun dismissUnparsed(u: UnparsedSms) = db.unparsed().delete(u)

    // ---------- Limits ----------
    private suspend fun recheckAfterEdit(t: Txn) { checkLimits(t) }

    /**
     * Evaluate every active limit against a new or re-categorised transaction.
     * Returns true when it broke a FIRM or HARD limit (confirming it then needs a reason).
     */
    suspend fun checkLimits(t: Txn): Boolean {
        val cats = db.categories().getAll().associateBy { it.id }
        if (!isSpend(t, cats)) return false
        var needsReason = false
        val s = settings.get()
        val now = ZonedDateTime.now(zone)
        val from = recentFrom(now.toLocalDate())
        val all = spendItems(db.txns().getBetween(from, Long.MAX_VALUE), cats, s)
        val newItem = all.firstOrNull { it.id == t.id } ?: return false
        val existing = all.filter { it.id != t.id }

        for (limit in db.limits().getActive()) {
            val c = LimitsEngine.crossing(limit.toRule(), existing, newItem, now, s.monthStartDay) ?: continue
            val since = c.status.periodStart.toInstant().toEpochMilli()
            val kind = if (c.breached) LimitEventKind.BREACH else LimitEventKind.THRESHOLD
            // Alert once per threshold per period.
            if (db.limitEvents().countSince(limit.id, kind, c.threshold, since) > 0 && !c.breached) continue
            db.limitEvents().insert(LimitEvent(limitId = limit.id, txnId = t.id, kind = kind, threshold = c.threshold))
            events?.onLimitCrossed(limit, c.threshold, c.breached, c.status.spentMinor, c.status.effectiveCapMinor, c.status.count)
            if (c.breached && limit.strength != Strength.SOFT) needsReason = true
            if (c.breached && limit.strength == Strength.HARD && limit.blockedPackages.isNotBlank()) {
                val until = c.status.periodEnd.toInstant().toEpochMilli()
                val pkgs = limit.blockedPackages.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                settings.updateBlocks { blocks ->
                    blocks.filterNot { it.pkg in pkgs } + pkgs.map { Block(it, limit.id, limit.name, until) }
                }
            }
        }
        return needsReason
    }

    sealed interface SaveLimitResult {
        data object Saved : SaveLimitResult
        data class Scheduled(val effectiveAt: Long) : SaveLimitResult
    }

    /** HARD limits can be tightened at once; loosening waits [COOLING_OFF_MS]. */
    suspend fun saveLimit(limit: SpendLimit): SaveLimitResult {
        if (limit.id == 0L) {
            db.limits().insert(limit)
            return SaveLimitResult.Saved
        }
        val old = db.limits().get(limit.id) ?: return SaveLimitResult.Saved.also { db.limits().insert(limit) }
        if (old.strength == Strength.HARD && LimitsEngine.isLoosening(old.toRule(), limit.toRule())) {
            val at = System.currentTimeMillis() + COOLING_OFF_MS
            db.limits().upsertPending(PendingLimitChange.of(limit, at))
            return SaveLimitResult.Scheduled(at)
        }
        db.limits().update(limit)
        db.limits().deletePending(limit.id)
        return SaveLimitResult.Saved
    }

    suspend fun deleteLimit(limit: SpendLimit): SaveLimitResult {
        if (limit.strength == Strength.HARD && limit.active) {
            val at = System.currentTimeMillis() + COOLING_OFF_MS
            db.limits().upsertPending(PendingLimitChange.of(limit, at, delete = true))
            return SaveLimitResult.Scheduled(at)
        }
        db.limits().delete(limit)
        db.limits().deletePending(limit.id)
        return SaveLimitResult.Saved
    }

    suspend fun cancelPendingChange(limitId: Long) = db.limits().deletePending(limitId)

    suspend fun applyDuePendingChanges() {
        for (p in db.limits().duePending(System.currentTimeMillis())) {
            val old = db.limits().get(p.limitId)
            if (old != null) {
                if (p.delete) db.limits().delete(old) else db.limits().update(p.applyTo(old))
                if (p.delete || !p.active || p.strength != Strength.HARD) settings.updateBlocks { b -> b.filterNot { it.limitId == old.id } }
            }
            db.limits().deletePending(p.limitId)
        }
    }

    suspend fun logOverride(block: Block, reason: String) {
        db.limitEvents().insert(LimitEvent(limitId = block.limitId, txnId = null, kind = LimitEventKind.OVERRIDE, reason = reason))
    }

    /** Records the reason for every firm/hard limit this transaction broke, then clears the "reason needed" flag. */
    suspend fun logReasonForTxn(txnId: Long, reason: String) {
        for (limitId in db.limitEvents().breachedLimitsFor(txnId)) {
            db.limitEvents().insert(LimitEvent(limitId = limitId, txnId = txnId, kind = LimitEventKind.REASON, reason = reason))
        }
        // Keep the breach in history but detach it from this txn so it no longer asks.
        db.limitEvents().detachBreaches(txnId)
    }

    // ---------- Budget ----------
    /** First visit to a month copies the previous month's plan so you don't start from zero. */
    suspend fun ensureBudget(month: YearMonth) {
        val key = monthKey(month)
        if (db.budget().getMonth(key).isNotEmpty()) return
        val prev = db.budget().latestBefore(key) ?: return
        db.budget().upsert(db.budget().getMonth(prev).map { it.copy(month = key) })
    }

    suspend fun setBudget(month: YearMonth, categoryId: Long, amountMinor: Long, kind: BudgetKind) {
        if (amountMinor <= 0) db.budget().delete(monthKey(month), categoryId)
        else db.budget().upsert(listOf(BudgetLine(monthKey(month), categoryId, amountMinor, kind)))
    }

    // ---------- Accounts, income, goals, plans ----------
    suspend fun saveAccount(a: Account) = db.accounts().upsert(a)
    suspend fun saveGroup(g: MerchantGroup) = db.groups().upsert(g)
    suspend fun deleteGroup(g: MerchantGroup) = db.groups().delete(g)
    suspend fun saveIncome(i: IncomeSource) = db.income().upsert(i)
    suspend fun deleteIncome(i: IncomeSource) = db.income().delete(i)
    suspend fun saveGoal(g: SavingsGoal) = db.goals().upsert(g)
    suspend fun deleteGoal(g: SavingsGoal) = db.goals().delete(g)
    suspend fun savePlan(p: Plan) = db.plans().upsert(p)
    suspend fun deletePlan(p: Plan) = db.plans().delete(p)

    /** Paying a plan moves a recurring one to its next date and removes a one-off. */
    suspend fun markPlanDone(p: Plan) {
        val due = LocalDate.ofEpochDay(p.dueDay)
        when (p.recurrence) {
            Recurrence.NONE -> db.plans().delete(p)
            else -> {
                val next = BudgetMath.nextDue(due, p.recurrence, due.plusDays(1))
                db.plans().upsert(p.copy(dueDay = next.toEpochDay(), setAsideMinor = 0))
            }
        }
    }

    /** Roll recurring plans whose date has passed forward (missed "mark paid"). */
    suspend fun rollOverduePlans() {
        val today = LocalDate.now(zone)
        for (p in db.plans().getAll()) {
            if (p.recurrence == Recurrence.NONE) continue
            val due = LocalDate.ofEpochDay(p.dueDay)
            if (due.isBefore(today.minusDays(7))) {
                db.plans().upsert(p.copy(dueDay = BudgetMath.nextDue(due, p.recurrence, today).toEpochDay()))
            }
        }
    }

    suspend fun housekeeping() {
        applyDuePendingChanges()
        rollOverduePlans()
        db.txns().clearSmsBodiesBefore(System.currentTimeMillis() - 30L * 24 * 3600 * 1000)
        settings.updateBlocks { it }
    }

    fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    companion object {
        const val COOLING_OFF_MS = 24L * 60 * 60 * 1000
    }
}

package lk.myfinance.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import lk.myfinance.domain.Currency
import lk.myfinance.domain.LimitRule
import lk.myfinance.domain.LimitScope
import lk.myfinance.domain.Period
import lk.myfinance.domain.Recurrence
import lk.myfinance.domain.Strength
import lk.myfinance.domain.TxnType

enum class AccountType { BANK, CARD, WALLET, CASH, DEPOSIT }
enum class TxnStatus { PENDING, CONFIRMED, REJECTED }
enum class TxnSource { SMS, MANUAL }
enum class BudgetKind { FLEXIBLE, FIXED, SAVINGS }
enum class PlanKind { BILL, PURCHASE, EVENT }
enum class LimitEventKind { THRESHOLD, BREACH, OVERRIDE, REASON }

@Entity
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val institution: String,
    val type: AccountType,
    val last4: String?,
    val currency: Currency = Currency.LKR,
    val balanceMinor: Long = 0,
    val balanceUpdatedAt: Long? = null,
    val includeInBudget: Boolean = true,
    val trackSms: Boolean = true,
    val creditLimitMinor: Long? = null,
    val dueDay: Int? = null,
    val archived: Boolean = false,
)

@Entity
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val isIncome: Boolean = false,
    /** Excluded from spending totals (transfers, cash withdrawal moves money between my own places). */
    val isTransfer: Boolean = false,
    val isNeed: Boolean = false,
    val defaultKind: BudgetKind = BudgetKind.FLEXIBLE,
    val sort: Int = 0,
)

@Entity(
    indices = [Index("occurredAt"), Index("status"), Index("reference"), Index("categoryId")],
)
data class Txn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: TxnType,
    val amountMinor: Long,
    val currency: Currency,
    val accountId: Long?,
    val accountLast4: String?,
    val merchant: String?,
    val merchantKey: String?,
    val reference: String?,
    val categoryId: Long?,
    val note: String? = null,
    val occurredAt: Long,
    val status: TxnStatus,
    val source: TxnSource,
    val smsSender: String? = null,
    /** Raw SMS text, kept for 30 days to help review; then cleared. */
    val smsBody: String? = null,
    val balanceAfterMinor: Long? = null,
    val incomeSourceId: Long? = null,
    val transferPairId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Finance month (yyyyMM) this income was moved to; null = the month its date falls in. */
    val financeMonth: Int? = null,
)

/** Messages from bank senders that could not be parsed: the user can tag or dismiss them. */
@Entity
data class UnparsedSms(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sender: String,
    val body: String,
    val receivedAt: Long,
)

@Entity
data class MerchantRule(
    @PrimaryKey val merchantKey: String,
    val categoryId: Long,
    val autoConfirm: Boolean,
)

@Entity
data class SpendLimit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val scope: LimitScope,
    val categoryId: Long? = null,
    val merchants: String? = null,
    val capMinor: Long? = null,
    val countCap: Int? = null,
    val period: Period,
    val windowStartMin: Int? = null,
    val windowEndMin: Int? = null,
    val strength: Strength,
    val rollover: Boolean = false,
    val thresholds: String = "50,80,100",
    /** Package names locked when a HARD limit is broken. */
    val blockedPackages: String = "",
    val active: Boolean = true,
    /** JSON-free pending change for HARD limits: the full replacement row is stored in PendingLimitChange. */
    val createdAt: Long = System.currentTimeMillis(),
) {
    fun toRule() = LimitRule(
        id = id, name = name, scope = scope, categoryId = categoryId, merchants = merchants,
        capMinor = capMinor, countCap = countCap, period = period, windowStartMin = windowStartMin,
        windowEndMin = windowEndMin, strength = strength, rollover = rollover,
        thresholds = thresholds.split(',').mapNotNull { it.trim().toIntOrNull() }, active = active,
    )
}

/** A loosening change to a HARD limit waiting out its cooling-off period. delete = true removes the limit. */
@Entity
data class PendingLimitChange(
    @PrimaryKey val limitId: Long,
    val effectiveAt: Long,
    val delete: Boolean,
    val name: String,
    val scope: LimitScope,
    val categoryId: Long?,
    val merchants: String?,
    val capMinor: Long?,
    val countCap: Int?,
    val period: Period,
    val windowStartMin: Int?,
    val windowEndMin: Int?,
    val strength: Strength,
    val rollover: Boolean,
    val blockedPackages: String,
    val active: Boolean,
) {
    fun applyTo(old: SpendLimit) = old.copy(
        name = name, scope = scope, categoryId = categoryId, merchants = merchants, capMinor = capMinor,
        countCap = countCap, period = period, windowStartMin = windowStartMin, windowEndMin = windowEndMin,
        strength = strength, rollover = rollover, blockedPackages = blockedPackages, active = active,
    )

    companion object {
        fun of(new: SpendLimit, effectiveAt: Long, delete: Boolean = false) = PendingLimitChange(
            new.id, effectiveAt, delete, new.name, new.scope, new.categoryId, new.merchants, new.capMinor,
            new.countCap, new.period, new.windowStartMin, new.windowEndMin, new.strength, new.rollover,
            new.blockedPackages, new.active,
        )
    }
}

@Entity(indices = [Index("limitId"), Index("at")])
data class LimitEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val limitId: Long,
    val txnId: Long?,
    val kind: LimitEventKind,
    val threshold: Int? = null,
    val reason: String? = null,
    val at: Long = System.currentTimeMillis(),
)

@Entity
data class IncomeSource(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val expectedMinor: Long,
    val expectedDay: Int,
    val accountId: Long?,
    /** Text that appears in the credit SMS, e.g. the employer's name. */
    val matchText: String? = null,
    val active: Boolean = true,
)

@Entity(primaryKeys = ["month", "categoryId"])
data class BudgetLine(
    /** yyyyMM, e.g. 202612. */
    val month: Int,
    val categoryId: Long,
    val assignedMinor: Long,
    val kind: BudgetKind,
)

@Entity
data class SavingsGoal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val targetMinor: Long,
    val savedMinor: Long = 0,
    /** Epoch day. */
    val startDay: Long,
    val deadlineDay: Long?,
    val accountId: Long? = null,
)

@Entity
data class Plan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: PlanKind,
    val name: String,
    val amountMinor: Long,
    /** Epoch day of the next time it is due. */
    val dueDay: Long,
    val recurrence: Recurrence,
    val categoryId: Long?,
    val setAsideMinor: Long = 0,
    val remind: Boolean = true,
)

/** A set of places you want to see together, e.g. "Ride apps" = PickMe + Uber. Members are merchant keys. */
@Entity
data class MerchantGroup(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Merchant keys joined with "|" (keys never contain "|"). */
    val members: String,
) {
    val memberSet: Set<String> get() = members.split('|').filter { it.isNotBlank() }.toSet()
}

package com.tamir.drift.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.tamir.drift.domain.model.TxnKind
import com.tamir.drift.domain.work.PayType

/**
 * Room entities. All amounts are stored in agorot (Long) per the PRD.
 */

@Entity(tableName = "transactions", indices = [Index("timestamp"), Index("categoryId"), Index("merchant")])
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    /** Full charged amount, agorot. */
    val amountFull: Long,
    /** My share, agorot (= amountFull unless shared). All calculations use this. */
    val amountMine: Long,
    val isShared: Boolean = false,
    val merchant: String = "",
    val categoryId: String,
    /** GPAY / SMS / MANUAL. */
    val source: String,
    val note: String? = null,
    /** True when no amount could be extracted; the user completes it in the detail screen. */
    val isUnparsed: Boolean = false,
    val subscriptionId: String? = null,
    /** Raw captured texts (both texts when a duplicate from two sources was merged). */
    val rawText: String? = null,
    /** Last 4 card digits when the source message had them. */
    val cardLast4: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /**
     * [TxnKind] name: EXPENSE / REFUND / TRANSFER (stored as text). Amounts stay positive for every
     * kind; a refund is subtracted and a transfer is ignored by the calculators. Added in v5.
     */
    @ColumnInfo(defaultValue = "EXPENSE") val kind: String = TxnKind.EXPENSE.name,
    /** The amount as charged in a foreign currency, in its minor unit (cents); null for a shekel transaction. Added in v5. */
    val origAmountMinor: Long? = null,
    /** "USD" / "EUR" / "GBP"; null for a shekel transaction. Added in v5. */
    val origCurrency: String? = null,
    /** True while [amountFull] is only an estimate from the rates table (shown with "≈"). Added in v5. */
    @ColumnInfo(defaultValue = "0") val isEstimate: Boolean = false,
)

/** Typed view of [TransactionEntity.kind] (kept outside the entity so Room sees only columns). */
val TransactionEntity.txnKind: TxnKind get() = TxnKind.from(kind)

/** What the transaction adds to "spent", agorot: +mine for an expense, −mine for a refund, 0 for a transfer. */
val TransactionEntity.netMineAgorot: Long get() = when (txnKind) {
    TxnKind.EXPENSE -> amountMine
    TxnKind.REFUND -> -amountMine
    TxnKind.TRANSFER -> 0L
}

@Entity(tableName = "raw_captures", indices = [Index("capturedAt")])
data class RawCaptureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: String,
    val senderOrPackage: String,
    val text: String,
    val capturedAt: Long,
    val transactionId: Long? = null,
    /** Parser outcome for the debug log: PARSED / REFUND / UNPARSED / DUPLICATE / "FAILED: reason". */
    val result: String = "",
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** ARGB color. */
    val color: Long,
    val sortOrder: Int,
    /** Agorot; null = no budget for this category. */
    val monthlyBudget: Long? = null,
)

@Entity(tableName = "merchant_rules")
data class MerchantRuleEntity(
    @PrimaryKey val keyword: String,
    val categoryId: String,
    /** BUILTIN / LEARNED. */
    val origin: String,
)

@Entity(tableName = "parse_patterns")
data class ParsePatternEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** GPAY / SMS, or null for any source. */
    val source: String?,
    /** Combined regex with named groups amount / merchant (see PatternBuilder). */
    val amountRegex: String,
    /** Optional separate merchant regex (unused when amountRegex has a merchant group). */
    val merchantRegex: String? = null,
    val sample: String,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Monthly total budget. A row applies from its month onward until a later row exists. */
@Entity(tableName = "budgets")
data class BudgetEntity(
    /** "yyyy-MM". */
    @PrimaryKey val month: String,
    /** Agorot. */
    val total: Long,
)

@Entity(tableName = "savings_goals")
data class SavingsGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Agorot. */
    val targetAmount: Long,
    val targetDate: Long,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "savings_deposits", indices = [Index("goalId")])
data class SavingsDepositEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goalId: Long,
    /** Agorot. */
    val amount: Long,
    val timestamp: Long,
    val note: String? = null,
)

/** Remembers which budget alerts were already sent (once per month per scope per level). */
@Entity(tableName = "alerts_sent")
data class AlertSentEntity(
    /** "yyyy-MM|total|80" or "yyyy-MM|<categoryId>|100". */
    @PrimaryKey val key: String,
    val sentAt: Long,
)

/** PRD "עבודות ומשמרות": a job with its rate — per hour, or a fixed amount per worked day. */
@Entity(tableName = "jobs")
data class JobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Agorot per hour (0 for a daily job). */
    val hourlyRateAgorot: Long,
    /** Factor applied when a shift is marked "תעריף שבת" (default 1.5). */
    val shabbatMultiplier: Double = 1.5,
    /** ARGB color from the palette. */
    val color: Long,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    /** [PayType] name: HOURLY / DAILY (stored as text, like the other enum-ish columns). Added in v3. */
    @ColumnInfo(defaultValue = "HOURLY") val payType: String = PayType.HOURLY.name,
    /** Agorot per worked day (0 for an hourly job). Added in v3. */
    @ColumnInfo(defaultValue = "0") val dailyRateAgorot: Long = 0L,
    /** Travel reimbursement ("החזר נסיעות") per shift, agorot; 0 = none. Added in v4. */
    @ColumnInfo(defaultValue = "0") val travelPerShiftAgorot: Long = 0L,
    /** "עבודה ראשית": the job the user marked as the main one (at most one row). Added in v5. */
    @ColumnInfo(defaultValue = "0") val isMain: Boolean = false,
)

/** Typed view of [JobEntity.payType] (kept outside the entity so Room sees only columns). */
val JobEntity.pay: PayType get() = PayType.from(payType)
val JobEntity.isDaily: Boolean get() = pay == PayType.DAILY

/** One shift. The day is an epoch day (LocalDate.toEpochDay()); times are minutes from midnight. */
@Entity(tableName = "shifts", indices = [Index("jobId"), Index("date")])
data class ShiftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: Long,
    /** Epoch day. */
    val date: Long,
    /** Minutes from midnight, when the shift was entered as start/end. */
    val startTime: Int? = null,
    val endTime: Int? = null,
    val hours: Double,
    val isShabbatRate: Boolean = false,
    /** The wage, agorot; computed unless [manualAmount]. Travel is not part of it. */
    val amountAgorot: Long,
    val manualAmount: Boolean = false,
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Travel reimbursement actually applied to this shift, agorot (0 = none). Added in v4. */
    @ColumnInfo(defaultValue = "0") val travelAgorot: Long = 0L,
    /**
     * The rate this shift was paid at — agorot per hour, or per day for a daily job — so a later
     * change of the job's rate does not rewrite it. Null for a shift whose job no longer existed
     * when rates started being stored (it falls back to the job's current rate). Added in v5.
     */
    val rateAgorotAtShift: Long? = null,
    /** The Shabbat multiplier this shift was paid with; null like [rateAgorotAtShift]. Added in v5. */
    val multiplierAtShift: Double? = null,
    /** A bonus received for this shift, agorot (0 = none). Optional in the form; counts as income. Added in v6. */
    @ColumnInfo(defaultValue = "0") val bonusAgorot: Long = 0L,
)

/** The shift's income: wage + travel reimbursement + bonus (kept outside the entity so Room sees only columns). */
val ShiftEntity.totalAgorot: Long get() = amountAgorot + travelAgorot + bonusAgorot

/** A day the user marked in advance as a working day (thin ring in the calendar). */
@Entity(tableName = "planned_days")
data class PlannedDayEntity(
    /** Epoch day. */
    @PrimaryKey val date: Long,
    val jobId: Long? = null,
)

object Origin {
    const val BUILTIN = "BUILTIN"
    const val LEARNED = "LEARNED"
}

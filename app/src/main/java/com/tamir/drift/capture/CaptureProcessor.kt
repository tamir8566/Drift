package com.tamir.drift.capture

import android.util.Log
import com.tamir.drift.data.db.DriftDatabase
import com.tamir.drift.data.db.RawCaptureEntity
import com.tamir.drift.data.db.TransactionEntity
import com.tamir.drift.data.repo.CategoryRepository
import com.tamir.drift.data.repo.Money
import com.tamir.drift.data.repo.toSummaries
import com.tamir.drift.data.repo.toSummary
import com.tamir.drift.data.settings.SettingsStore
import com.tamir.drift.domain.dedupe.DuplicateDetector
import com.tamir.drift.domain.model.CategoryKeys
import com.tamir.drift.domain.model.ParseStatus
import com.tamir.drift.domain.model.TransactionSource
import com.tamir.drift.domain.model.TxnKind
import com.tamir.drift.domain.model.UserPattern
import com.tamir.drift.domain.money.Currencies
import com.tamir.drift.domain.parser.EmailReceiptParser
import com.tamir.drift.domain.parser.PaymentText
import com.tamir.drift.domain.parser.TransactionTextParser
import com.tamir.drift.domain.refund.RefundMatcher
import com.tamir.drift.notify.BudgetAlertChecker
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

/**
 * One entry point for every captured text (Google Pay notification or max SMS):
 * raw log → parse (user patterns first) → duplicate check (±10 min) → classify → insert → budget alerts.
 * A refund text becomes a refund (it inherits the category and share of the purchase it matches);
 * a foreign amount becomes a shekel estimate from the settings' rates table, with the original
 * amount kept beside it. Never throws; failures are logged to the raw-capture debug log.
 *
 * Captures are handled one at a time ([gate]): the notification and the SMS of one purchase
 * arrive within the same second, each on its own coroutine, and the second must see the row the
 * first one stored — otherwise both pass the duplicate check and the purchase is counted twice.
 */
class CaptureProcessor(
    private val db: DriftDatabase,
    private val categories: CategoryRepository,
    private val alerts: BudgetAlertChecker,
    private val settings: SettingsStore,
    private val fixedZone: ZoneId? = null,
    /** Called after a captured text was stored as a new row (parsed or not); never for a duplicate. */
    private val onCaptured: () -> Unit = {},
) {
    /** The device's zone at the moment of use (this object lives as long as the process). */
    private val zone: ZoneId get() = fixedZone ?: ZoneId.systemDefault()

    private val dedupe = DuplicateDetector()
    private val gate = Mutex()

    sealed class Outcome {
        data class Inserted(val id: Long, val unparsed: Boolean, val refund: Boolean = false) : Outcome()
        data class Duplicate(val existingId: Long) : Outcome()
        /** No amount was read and the text does not speak of money (an offer, "card added"): nothing was stored. */
        data object Ignored : Outcome()
        data class Failed(val reason: String) : Outcome()
    }

    suspend fun process(source: TransactionSource, senderOrPackage: String, text: String, capturedAt: Long): Outcome =
        gate.withLock { processLocked(source, senderOrPackage, text, capturedAt) }

    /**
     * A receipt email from the daily email check ([EmailReceiptParser]). It is a duplicate when an
     * expense of the same amount (to the agora, or the same original amount in the same foreign
     * currency) is already stored within [EMAIL_WINDOW_DAYS] days of the receipt's date, from any
     * source, typed by hand included: the card or wallet usually captured the purchase already.
     */
    suspend fun processEmailReceipt(senderOrPackage: String, text: String, capturedAt: Long): Outcome = gate.withLock {
        val rawId = db.rawCaptures().insert(
            RawCaptureEntity(source = TransactionSource.EMAIL.name, senderOrPackage = senderOrPackage, text = text, capturedAt = capturedAt),
        )
        db.rawCaptures().prune(RAW_LOG_SIZE)
        try {
            val receipt = EmailReceiptParser.parse(text)
            if (receipt == null) {
                markResult(rawId, RESULT_IGNORED, null)
                return@withLock Outcome.Ignored
            }
            val foreign = receipt.currency != Currencies.ILS
            val origMinor = if (foreign) Currencies.toMinor(receipt.amount) else null
            val amountAgorot = if (foreign) settings.current().fxRates.estimateAgorot(receipt.amount, receipt.currency) else Money.toAgorot(receipt.amount)
            val at = receipt.date.atTime(EMAIL_TIME).atZone(zone).toInstant().toEpochMilli()
            val dayMillis = 24L * 60 * 60 * 1000
            val near = db.transactions().getBetween(at - EMAIL_WINDOW_DAYS * dayMillis - dayMillis / 2, at + EMAIL_WINDOW_DAYS * dayMillis + dayMillis / 2)
            val dup = near.filter { it.kind == TxnKind.EXPENSE.name && !it.isUnparsed }.firstOrNull { row ->
                if (foreign) row.origCurrency == receipt.currency && row.origAmountMinor == origMinor
                else row.amountFull == amountAgorot
            }
            if (dup != null) {
                markResult(rawId, RESULT_DUPLICATE, dup.id)
                return@withLock Outcome.Duplicate(dup.id)
            }
            val id = db.transactions().insert(
                TransactionEntity(
                    timestamp = at,
                    amountFull = amountAgorot ?: 0L,
                    amountMine = amountAgorot ?: 0L,
                    merchant = receipt.merchant,
                    categoryId = categories.classifier().classify(receipt.merchant),
                    source = TransactionSource.EMAIL.name,
                    isUnparsed = amountAgorot == null,
                    rawText = text,
                    kind = TxnKind.EXPENSE.name,
                    origAmountMinor = origMinor,
                    origCurrency = if (foreign) receipt.currency else null,
                    isEstimate = foreign,
                ),
            )
            markResult(rawId, if (amountAgorot == null) RESULT_UNPARSED else RESULT_PARSED, id)
            if (amountAgorot != null) alerts.checkAndNotify()
            runCatching { onCaptured() }
            Outcome.Inserted(id, unparsed = amountAgorot == null)
        } catch (e: Exception) {
            Log.e(TAG, "email receipt failed", e)
            markResult(rawId, "$RESULT_FAILED: ${e.message}", null)
            Outcome.Failed(e.message ?: "error")
        }
    }

    private suspend fun processLocked(source: TransactionSource, senderOrPackage: String, text: String, capturedAt: Long): Outcome {
        val rawId = db.rawCaptures().insert(
            RawCaptureEntity(source = source.name, senderOrPackage = senderOrPackage, text = text, capturedAt = capturedAt),
        )
        db.rawCaptures().prune(RAW_LOG_SIZE)

        return try {
            val outcome = handle(source, text, capturedAt)
            val (txId, result) = when (outcome) {
                is Outcome.Inserted -> outcome.id to when {
                    outcome.unparsed -> RESULT_UNPARSED
                    outcome.refund -> RESULT_REFUND
                    else -> RESULT_PARSED
                }
                is Outcome.Duplicate -> outcome.existingId to RESULT_DUPLICATE
                is Outcome.Ignored -> null to RESULT_IGNORED
                is Outcome.Failed -> null to "$RESULT_FAILED: ${outcome.reason}"
            }
            markResult(rawId, result, txId)
            if (outcome is Outcome.Inserted) runCatching { onCaptured() }
            outcome
        } catch (e: Exception) {
            Log.e(TAG, "capture failed", e)
            markResult(rawId, "$RESULT_FAILED: ${e.message}", null)
            Outcome.Failed(e.message ?: "error")
        }
    }

    private suspend fun markResult(rawId: Long, result: String, txId: Long?) {
        db.rawCaptures().getById(rawId)?.let { db.rawCaptures().update(it.copy(result = result, transactionId = txId)) }
    }

    private suspend fun handle(source: TransactionSource, text: String, capturedAt: Long): Outcome {
        val patterns = db.parsePatterns().getAll().map {
            UserPattern(it.id, it.amountRegex, it.source?.let { s -> runCatching { TransactionSource.valueOf(s) }.getOrNull() })
        }
        val parsed = TransactionTextParser(patterns).parse(text, source)
        // A text that speaks of a credit / cancellation is a refund — never stored as an expense,
        // also when the rest of it could not be parsed.
        val kind = parsed.kind
        val foreign = parsed.isForeign
        val parsedAmount = parsed.amount?.takeIf { parsed.status != ParseStatus.UNPARSED && it > 0.0 }
        // A foreign amount is never read as shekels: it becomes an estimate from the rates table.
        val amountAgorot: Long? = parsedAmount?.let { a ->
            if (foreign) settings.current().fxRates.estimateAgorot(a, parsed.currency) else Money.toAgorot(a)
        }
        val origMinor = if (foreign) parsedAmount?.let { Currencies.toMinor(it) } else null
        val origCurrency = if (foreign && origMinor != null) parsed.currency else null

        val window = DuplicateDetector.DEFAULT_WINDOW_MINUTES * 60_000L

        if (amountAgorot == null || amountAgorot <= 0L) {
            // No amount at all, and nothing in the text speaks of money: not a payment (an offer,
            // "the card was added"). It stays in the raw log only — the user has nothing to complete.
            if (origMinor == null && !PaymentText.looksLikePayment(text)) return Outcome.Ignored
            // The same text again within the window (the wallet re-posted its notification): one row is enough.
            db.transactions().findUnparsedWithText(text, minOf(capturedAt, System.currentTimeMillis()) - window)?.let {
                return Outcome.Duplicate(it.id)
            }
            // No amount (or a foreign amount without a usable rate): the user completes it by hand.
            val id = db.transactions().insert(
                TransactionEntity(
                    timestamp = capturedAt,
                    amountFull = 0,
                    amountMine = 0,
                    merchant = if (origMinor != null) parsed.merchant.orEmpty() else "",
                    categoryId = CategoryKeys.OTHER,
                    source = source.name,
                    isUnparsed = true,
                    rawText = text,
                    kind = kind.name,
                    origAmountMinor = origMinor,
                    origCurrency = origCurrency,
                ),
            )
            return Outcome.Inserted(id, unparsed = true)
        }

        val amountShekels = Money.toShekels(amountAgorot)
        val timestamp = resolveTimestamp(parsed.date?.resolve(Instant.ofEpochMilli(capturedAt).atZone(zone).toLocalDate()), capturedAt)

        // Duplicate: same amount captured within ±10 min, from any non-manual source, of the same kind.
        // "Within 10 minutes" is about when the two texts were captured. A stored row's own time may
        // have been moved to another day by a date in its text, so each row is compared by whichever
        // of its two times (transaction time, creation time) is closer to this capture.
        val around = db.transactions().findSameAmountAround(amountAgorot, capturedAt - window, capturedAt + window)
        val candidate = DuplicateDetector.Candidate(amountShekels, capturedAt, source, parsed.merchant, kind)
        val aroundByCaptureTime = around.map { row ->
            val summary = row.toSummary()
            if (abs(row.createdAt - capturedAt) < abs(row.timestamp - capturedAt)) summary.copy(timestamp = row.createdAt) else summary
        }
        dedupe.findDuplicate(candidate, aroundByCaptureTime)?.let { dup ->
            val existing = db.transactions().getById(dup.id)
            if (existing != null) {
                val merged = existing.copy(
                    rawText = listOfNotNull(existing.rawText, text).joinToString("\n\n---\n\n"),
                    merchant = existing.merchant.ifBlank { parsed.merchant.orEmpty() },
                    cardLast4 = existing.cardLast4 ?: parsed.last4,
                )
                val reclassified = if (existing.merchant.isBlank() && merged.merchant.isNotBlank()) {
                    merged.copy(categoryId = categories.classifier().classify(merged.merchant))
                } else merged
                db.transactions().update(reclassified)
                return Outcome.Duplicate(existing.id)
            }
        }

        val merchant = parsed.merchant.orEmpty()
        var categoryId = categories.classifier().classify(merchant)
        var mineAgorot: Long = amountAgorot
        var shared = false
        if (kind == TxnKind.REFUND) {
            // A refund follows the purchase it belongs to: its category and its "with friends" share.
            val dayMillis = 24L * 60 * 60 * 1000
            val recent = db.transactions().getBetween(timestamp - (RefundMatcher.WINDOW_DAYS + 1) * dayMillis, timestamp + 2 * dayMillis)
            RefundMatcher.findOriginal(merchant, amountShekels, timestamp, recent.toSummaries())?.let { original ->
                categoryId = original.categoryKey
                mineAgorot = Money.toAgorot(RefundMatcher.myShareOf(amountShekels, original)).coerceIn(0L, amountAgorot)
                shared = original.isShared
            }
        }
        val id = db.transactions().insert(
            TransactionEntity(
                timestamp = timestamp,
                amountFull = amountAgorot,
                amountMine = mineAgorot,
                isShared = shared,
                merchant = merchant,
                categoryId = categoryId,
                source = source.name,
                rawText = text,
                cardLast4 = parsed.last4,
                kind = kind.name,
                origAmountMinor = origMinor,
                origCurrency = origCurrency,
                isEstimate = foreign,
            ),
        )
        alerts.checkAndNotify()
        return Outcome.Inserted(id, unparsed = false, refund = kind == TxnKind.REFUND)
    }

    /** Uses the date from the text when present (keeping the capture's clock time), else the capture time. */
    private fun resolveTimestamp(date: java.time.LocalDate?, capturedAt: Long): Long {
        if (date == null) return capturedAt
        val captured = Instant.ofEpochMilli(capturedAt).atZone(zone)
        if (captured.toLocalDate() == date) return capturedAt
        val time: LocalTime = captured.toLocalTime()
        return date.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    companion object {
        private const val TAG = "Drift.Capture"
        const val RAW_LOG_SIZE = 20

        /** Receipt emails: an expense of the same amount this many days either side is the same purchase. */
        const val EMAIL_WINDOW_DAYS = 3L
        /** A receipt has a date but no time: it is stored at noon. */
        private val EMAIL_TIME: LocalTime = LocalTime.NOON

        /** Outcome codes stored in the raw-capture log (the debug screen shows Hebrew labels for them). */
        const val RESULT_PARSED = "PARSED"
        const val RESULT_REFUND = "REFUND"
        const val RESULT_UNPARSED = "UNPARSED"
        const val RESULT_DUPLICATE = "DUPLICATE"
        const val RESULT_IGNORED = "IGNORED"
        const val RESULT_FAILED = "FAILED"
    }
}

package com.tamir.drift.domain.parser

import com.tamir.drift.domain.money.Currencies
import java.time.LocalDate

/**
 * Reads the fixed-format receipt email that the daily email check sends (as the Gmail
 * notification shows it). The subject is, with " · " between the fields:
 *
 *   דריפט · קבלה · 45.90 ₪ · ביסטרו BP · 22.12.2026
 *
 * The amount may carry "$", "€" or "£" instead of "₪" (then it is a foreign amount). Any other
 * text, such as the test email "דריפט · בדיקה · …", is not a receipt and gives null.
 */
object EmailReceiptParser {

    /** Marks a receipt email; also how the notification listener tells it apart from other mail. */
    const val MARKER = "דריפט · קבלה"

    data class Receipt(val amount: Double, val currency: String, val merchant: String, val date: LocalDate)

    private val PATTERN = Regex(
        """דריפט\s*·\s*קבלה\s*·\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*([₪$€£])\s*·\s*(.+?)\s*·\s*(\d{1,2})\.(\d{1,2})\.(\d{4})""",
    )

    fun isReceipt(text: String): Boolean = text.contains(MARKER)

    fun parse(text: String): Receipt? {
        val m = PATTERN.find(text) ?: return null
        val amount = m.groupValues[1].replace(",", "").toDoubleOrNull()?.takeIf { it > 0.0 } ?: return null
        val currency = when (m.groupValues[2]) {
            "$" -> Currencies.USD
            "€" -> Currencies.EUR
            "£" -> Currencies.GBP
            else -> Currencies.ILS
        }
        val merchant = m.groupValues[3].trim().takeIf { it.isNotEmpty() } ?: return null
        val date = runCatching {
            LocalDate.of(m.groupValues[6].toInt(), m.groupValues[5].toInt(), m.groupValues[4].toInt())
        }.getOrNull() ?: return null
        return Receipt(amount, currency, merchant, date)
    }
}

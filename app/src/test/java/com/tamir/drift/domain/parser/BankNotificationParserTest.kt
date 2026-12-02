package com.tamir.drift.domain.parser

import com.tamir.drift.domain.model.ParseStatus
import com.tamir.drift.domain.model.TransactionSource
import com.tamir.drift.domain.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Bank-app notifications (Pepper and the like). No real sample existed when this was written:
 * the texts are plausible wordings of Israeli bank / card notifications, not copies of real ones.
 */
class BankNotificationParserTest {

    private val parser = TransactionTextParser()

    private fun parse(text: String) = parser.parse(text, TransactionSource.BANK)

    @Test
    fun `card-style wording with a merchant after the amount`() {
        val r = parse("Pepper\nבוצעה עסקה בכרטיס המסתיים ב-0000 בסך 45.90 ש\"ח בשופרסל")
        assertEquals(45.90, r.amount!!, 0.001)
        assertEquals("שופרסל", r.merchant)
        assertEquals(ParseStatus.PARSED, r.status)
    }

    @Test
    fun `the title is never taken as the merchant`() {
        val r = parse("פפר\nחיוב של ₪32.00 ב-ארומה")
        assertEquals(32.0, r.amount!!, 0.001)
        assertEquals("ארומה", r.merchant)
        assertNotEquals("פפר", r.merchant)
    }

    @Test
    fun `amount without a merchant is kept as amount only`() {
        val r = parse("Pepper\nחויבת ב-120.00 ₪")
        assertEquals(120.0, r.amount!!, 0.001)
        assertEquals(ParseStatus.AMOUNT_ONLY, r.status)
    }

    @Test
    fun `a refund from the bank is a refund`() {
        val r = parse("Pepper\nזיכוי בסך 45.90 ש\"ח מאת שופרסל")
        assertEquals(TxnKind.REFUND, r.kind)
    }

    @Test
    fun `a notification without money is unparsed`() {
        assertEquals(ParseStatus.UNPARSED, parse("Pepper\nיש לך הודעה חדשה באפליקציה").status)
    }
}

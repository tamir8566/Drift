package com.tamir.drift.domain.parser

import com.tamir.drift.capture.BankApps
import com.tamir.drift.domain.money.Currencies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EmailReceiptParserTest {

    @Test fun readsShekelReceiptFromNotification() {
        // Gmail notification: title (sender) and then subject + snippet.
        val text = "אני\nדריפט · קבלה · 45.90 ₪ · ביסטרו BP · 22.12.2026\nנמצא במייל: הזמנה מס' 82"
        val r = EmailReceiptParser.parse(text)!!
        assertEquals(45.90, r.amount, 1e-9)
        assertEquals(Currencies.ILS, r.currency)
        assertEquals("ביסטרו BP", r.merchant)
        assertEquals(LocalDate.of(2026, 12, 22), r.date)
    }

    @Test fun readsForeignAmountAndThousands() {
        val r = EmailReceiptParser.parse("דריפט · קבלה · 1,204.50 $ · Steam · 5.1.2027")!!
        assertEquals(1204.50, r.amount, 1e-9)
        assertEquals(Currencies.USD, r.currency)
        assertEquals(LocalDate.of(2027, 1, 5), r.date)
    }

    @Test fun merchantMayContainDots() {
        val r = EmailReceiptParser.parse("דריפט · קבלה · 8 ₪ · Google Play · מינוי · 30.11.2026")!!
        assertEquals("Google Play · מינוי", r.merchant)
    }

    @Test fun testEmailIsNotAReceipt() {
        val text = "דריפט · בדיקה · 1 ₪"
        assertFalse(EmailReceiptParser.isReceipt(text))
        assertNull(EmailReceiptParser.parse(text))
    }

    @Test fun brokenReceiptGivesNull() {
        assertNull(EmailReceiptParser.parse("דריפט · קבלה · ₪ · משהו · 22.12.2026"))
        assertNull(EmailReceiptParser.parse("דריפט · קבלה · 10 ₪ · משהו · 31.2.2026"))
    }

    @Test fun incomingWalletTransfersAreSkipped() {
        assertTrue(BankApps.isIncomingTransfer("קיבלת 50 ₪ מדני"))
        assertTrue(BankApps.isIncomingTransfer("דני העביר לך 50 ₪"))
        assertTrue(BankApps.isIncomingTransfer("דנה ביקשה ממך 30 ₪"))
        assertFalse(BankApps.isIncomingTransfer("שלחת 50 ₪ לדני"))
        assertFalse(BankApps.isIncomingTransfer("התשלום בסך 30 ₪ בוצע"))
    }
}

package com.tamir.drift.domain.parser

import com.tamir.drift.domain.model.ParseStatus
import com.tamir.drift.domain.model.ParsedTransaction

/**
 * Payment notifications of bank / card apps (Pepper and the like).
 *
 * No real sample of these notifications was available when this was written, so the parser
 * leans on the two parsers that already know the common Hebrew and English wordings:
 *  1. the card-SMS parser on the whole text ("עסקה בסך 45.90 ש"ח בשופרסל", "חויב ... בבית העסק X");
 *  2. the wallet-notification parser on the body only — the title of a bank notification is
 *     usually the bank's name or "חיוב בכרטיס", never the merchant, so it is dropped.
 * A notification that still does not parse is fixed once with a saved pattern (calibration).
 */
class BankNotificationParser(
    private val cardSms: SourceParser = MaxSmsParser(),
    private val wallet: SourceParser = GooglePayNotificationParser(),
) : SourceParser {

    override val name: String = "bank"

    override fun parse(text: String): ParsedTransaction {
        val sms = cardSms.parse(text)
        if (sms.status == ParseStatus.PARSED) return sms.copy(parserName = name)

        val lines = TextNormalizer.normalize(text).split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        val body = (if (lines.size > 1) lines.drop(1) else lines).joinToString("\n")
        val parsedBody = wallet.parse(body)
        // "חויבת ב-120 ₪": the phrase after "ב-" is the amount, not a merchant.
        val viaWallet = if (parsedBody.merchant != null && !parsedBody.merchant.any { it.isLetter() }) {
            parsedBody.copy(merchant = null, status = if (parsedBody.amount != null) ParseStatus.AMOUNT_ONLY else ParseStatus.UNPARSED)
        } else {
            parsedBody
        }

        val best = when {
            viaWallet.status == ParseStatus.PARSED -> viaWallet
            sms.status == ParseStatus.AMOUNT_ONLY -> sms
            viaWallet.status == ParseStatus.AMOUNT_ONLY -> viaWallet
            else -> sms
        }
        return best.copy(parserName = name)
    }
}

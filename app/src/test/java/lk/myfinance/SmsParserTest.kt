package lk.myfinance

import lk.myfinance.domain.Currency
import lk.myfinance.domain.ParseResult
import lk.myfinance.domain.ParsedSms
import lk.myfinance.domain.SmsParser
import lk.myfinance.domain.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sample messages are written in the general style Sri Lankan banks use. They are not
 * copies of any bank's real template; add real (anonymised) samples here as you collect them.
 */
class SmsParserTest {

    private fun parsed(sender: String, body: String): ParsedSms {
        val r = SmsParser.parse(sender, body)
        assertTrue("Expected Parsed but was $r", r is ParseResult.Parsed)
        return (r as ParseResult.Parsed).sms
    }

    @Test fun cardPurchaseDebit() {
        val p = parsed("COMBANK", "Purchase at PICKME FOOD for LKR 1,350.00 on 03/12/26 from card ending 5678. Avl Bal LKR 238,400.00")
        assertEquals(TxnType.DEBIT, p.type)
        assertEquals(135_000L, p.amountMinor)
        assertEquals(Currency.LKR, p.currency)
        assertEquals("5678", p.accountLast4)
        assertEquals("PICKME FOOD", p.merchant)
        assertEquals(23_840_000L, p.balanceMinor)
        assertTrue(p.isCard)
    }

    @Test fun accountDebitWithMaskedNumberAndReference() {
        val p = parsed("SAMPATH", "Your A/C **1234 debited with Rs.930.50 at PICKME 03-12-2026 18:10. Ref: 334512AB. Bal Rs. 12,000.00")
        assertEquals(TxnType.DEBIT, p.type)
        assertEquals(93_050L, p.amountMinor)
        assertEquals("1234", p.accountLast4)
        assertEquals("PICKME", p.merchant)
        assertEquals("334512AB", p.reference)
        assertEquals(1_200_000L, p.balanceMinor)
    }

    @Test fun salaryCredit() {
        val p = parsed("HNB", "LKR 185,000.00 credited to your account XXXXXX9012 from ACME PVT LTD on 01/12/2026. Available Balance LKR 190,200.00")
        assertEquals(TxnType.CREDIT, p.type)
        assertEquals(18_500_000L, p.amountMinor)
        assertEquals("9012", p.accountLast4)
        assertEquals("ACME PVT LTD", p.merchant)
    }

    @Test fun creditCardWordDoesNotMakeItACredit() {
        val p = parsed("NTB", "Your Credit Card ending 4455 was used for a transaction of USD 12.99 at NETFLIX.COM on 02/12")
        assertEquals(TxnType.DEBIT, p.type)
        assertEquals(Currency.USD, p.currency)
        assertEquals(1_299L, p.amountMinor)
        assertEquals("NETFLIX.COM", p.merchant)
    }

    @Test fun atmWithdrawal() {
        val p = parsed("BOC", "ATM withdrawal of LKR 10,000.00 from A/C XX7788 at BOC ATM KANDY. Avl bal LKR 54,000.00")
        assertEquals(TxnType.DEBIT, p.type)
        assertTrue(p.isAtm)
        assertEquals("ATM", p.merchant)
    }

    @Test fun refundIsCredit() {
        val p = parsed("COMBANK", "Refund of LKR 2,690.00 from DARAZ credited to card ending 5678")
        assertEquals(TxnType.CREDIT, p.type)
        assertEquals("DARAZ", p.merchant)
    }

    @Test fun cardRepaymentIsCredit() {
        val p = parsed("SAMPATH", "Payment of LKR 46,200.00 received for card ending 5678. Thank you")
        assertEquals(TxnType.CREDIT, p.type)
        assertEquals("5678", p.accountLast4)
    }

    @Test fun otpIsIgnored() {
        val r = SmsParser.parse("COMBANK", "Your OTP for the transaction of LKR 5,000.00 at DARAZ is 482913. Do not share.")
        assertTrue(r is ParseResult.Ignored)
    }

    @Test fun dueReminderIsIgnored() {
        val r = SmsParser.parse("SAMPATH", "Your credit card payment of LKR 46,200.00 is due on 10/12/2026. Minimum payment LKR 2,310.00")
        assertTrue(r is ParseResult.Ignored)
    }

    @Test fun declinedIsIgnored() {
        val r = SmsParser.parse("HNB", "Transaction of LKR 12,000.00 at ODEL on card ending 1111 was declined.")
        assertTrue(r is ParseResult.Ignored)
    }

    @Test fun personalNumberIsNotFinancial() {
        val r = SmsParser.parse("+94771234567", "Hey I paid LKR 500 for lunch, send to acc 1234 debited")
        assertEquals(ParseResult.NotFinancial, r)
    }

    @Test fun unknownSenderNeedsAccountHint() {
        assertEquals(ParseResult.NotFinancial, SmsParser.parse("PROMO", "Get LKR 500 off, paid members only"))
        val r = SmsParser.parse("XYZBANK", "LKR 2,000.00 debited from A/C XX4321 at KEELLS SUPER")
        assertTrue(r is ParseResult.Parsed)
    }

    @Test fun senderAllowListIsCaseAndPunctuationInsensitive() {
        assertTrue(SmsParser.isAllowedSender("ComBank", SmsParser.DEFAULT_SENDERS))
        assertTrue(SmsParser.isAllowedSender("HNB-ALERT", SmsParser.DEFAULT_SENDERS))
        assertFalse(SmsParser.isAllowedSender("DIALOG", SmsParser.DEFAULT_SENDERS))
    }

    @Test fun merchantKeyNormalises() {
        assertEquals("KEELLS SUPER", SmsParser.merchantKey(" Keells-Super  123 "))
        assertNull(SmsParser.merchantKey("  "))
    }

    // ---- Real Sampath (SAMPATHTXN) formats, account digits as sent (already masked by the bank) ----
    private val sampathFooter = "\n01/01/2026 10:00:00\nTo Inq Call 0112303050\nGet protected -Do not Share OTP"

    @Test fun sampathEcomDebit() {
        val p = parsed("SAMPATHTXN", "LKR 5,000.00 debited from AC **4321 for eCom FASHIONHUB 10000001$sampathFooter")
        assertEquals(TxnType.DEBIT, p.type)
        assertEquals(500_000L, p.amountMinor)
        assertEquals(Currency.LKR, p.currency)
        assertEquals("4321", p.accountLast4)
        assertEquals("FASHIONHUB", p.merchant)
    }

    @Test fun sampathEcomDebitMultiWordMerchant() {
        val p = parsed("SAMPATHTXN", "LKR 10,000.00 debited from AC **4321 for eCom Sample Holdings Lanka SMPHLD07$sampathFooter")
        assertEquals(1_000_000L, p.amountMinor)
        assertEquals("SAMPLE HOLDINGS LANKA", p.merchant)
    }

    @Test fun sampathPickMe() {
        val p = parsed("SAMPATHTXN", "LKR 712.40 debited from AC **4321 for eCom PickMe 20000002$sampathFooter")
        assertEquals(71_240L, p.amountMinor)
        assertEquals("PICKME", p.merchant)
        assertEquals("4321", p.accountLast4)
    }

    @Test fun sampathRemittanceCredit() {
        val p = parsed("SAMPATHTXN", "LKR 150,000.00 credited to AC **4321 for Remittance ID:[IR00USD000000]:REALIZE$sampathFooter")
        assertEquals(TxnType.CREDIT, p.type)
        assertEquals(15_000_000L, p.amountMinor)
        assertEquals(Currency.LKR, p.currency)
        assertEquals("4321", p.accountLast4)
        assertEquals("REMITTANCE", p.merchant)
    }

    @Test fun realOtpStillIgnored() {
        assertTrue(SmsParser.parse("SAMPATHTXN", "Your OTP is 482913 for LKR 5,000.00 at DARAZ. Do not share OTP") is ParseResult.Ignored)
        assertTrue(SmsParser.parse("SAMPATHTXN", "482913 is your one time password for the transaction of LKR 2,000.00") is ParseResult.Ignored)
    }
}

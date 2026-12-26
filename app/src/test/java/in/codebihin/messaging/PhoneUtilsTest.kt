package `in`.codebihin.messaging

import `in`.codebihin.messaging.data.AccountStatus
import `in`.codebihin.messaging.data.PhoneUtils
import `in`.codebihin.messaging.data.TicketStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneUtilsTest {
    @Test
    fun normalizesIndianTenDigitNumberToE164() {
        assertEquals("+919412345678", PhoneUtils.normalizeToE164("9412345678"))
        assertEquals("+917612345678", PhoneUtils.normalizeToE164("76 1234 5678"))
        assertEquals("+918312345678", PhoneUtils.normalizeToE164("08312345678"))
    }

    @Test
    fun preservesInternationalE164() {
        assertEquals("+14155552671", PhoneUtils.normalizeToE164("+1 (415) 555-2671"))
        assertEquals("+447700900123", PhoneUtils.normalizeToE164("00447700900123"))
    }

    @Test
    fun rejectsInvalidPhoneNumbers() {
        assertNull(PhoneUtils.normalizeToE164("123"))
        assertNull(PhoneUtils.normalizeToE164(""))
        assertFalse(PhoneUtils.isValidE164("9412345678"))
        assertTrue(PhoneUtils.isValidE164("+919412345678"))
    }

    @Test
    fun computesExpectedPrefixPackets() {
        assertEquals("94", PhoneUtils.computePrefixPacket("+919412345678"))
        assertEquals("76", PhoneUtils.computePrefixPacket("+917612345678"))
        assertEquals("83", PhoneUtils.computePrefixPacket("+918312345678"))
    }

    @Test
    fun parsesAccountAndTicketStatusesSafely() {
        assertEquals(AccountStatus.APPROVED, AccountStatus.from("APPROVED"))
        assertEquals(AccountStatus.BLOCKED, AccountStatus.from("blocked"))
        assertEquals(AccountStatus.PENDING_APPROVAL, AccountStatus.from("UNKNOWN"))
        assertEquals(TicketStatus.IN_PROGRESS, TicketStatus.from("IN_PROGRESS"))
        assertEquals(TicketStatus.OPEN, TicketStatus.from(null))
    }
}

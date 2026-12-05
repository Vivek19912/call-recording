package com.baba.callvault.system.storage

import org.junit.Assert.*
import org.junit.Test

class DialPhoneValidationTest {

    @Test
    fun `normalizes separators but preserves international plus`() {
        assertEquals("+918885638563", DialPhoneValidation.normalize("+91 88856 38563"))
        assertEquals("4155552671", DialPhoneValidation.normalize("(415) 555-2671"))
        // No country code is invented for ambiguous numbers.
        assertEquals("8885638563", DialPhoneValidation.normalize("8885638563"))
    }

    @Test
    fun `builds tel URIs for same-device dialing`() {
        assertEquals("tel:+918885638563", DialPhoneValidation.toTelUri("+918885638563"))
        assertEquals("tel:+14155552671", DialPhoneValidation.toTelUri("  +1 (415) 555-2671 "))
    }

    @Test
    fun `rejects empty placeholder and malformed numbers`() {
        listOf("", "   ", "n/a", "NA", "-", "test", "unknown", "0000000", "1111111111", "123", "+")
            .forEach {
                assertFalse("should reject: '$it'", DialPhoneValidation.isDialable(it))
                assertNull(DialPhoneValidation.toTelUri(it))
            }
        assertNull(DialPhoneValidation.toTelUri(null))
    }

    @Test
    fun `accepts valid international numbers`() {
        assertTrue(DialPhoneValidation.isDialable("+918885638563"))
        assertTrue(DialPhoneValidation.isDialable("+14155552671"))
        assertTrue(DialPhoneValidation.isDialable("9876543210"))
    }

    @Test
    fun `never produces ACTION_CALL URIs`() {
        // The dialer is always opened via ACTION_DIAL with a tel: URI;
        // this helper only mints tel: (prefill) values, never a call trigger.
        val uri = DialPhoneValidation.toTelUri("+14155552671")
        assertNotNull(uri)
        assertTrue(uri!!.startsWith("tel:"))
    }

    // --- Indian country-code restoration (digits-only CRM storage) ---

    @Test
    fun `restores plus for Indian numbers with 91 but no plus`() {
        // The reported bug: CRM stores `919876543210`; the dialer needs `+919876543210`.
        assertEquals("+919876543210", DialPhoneValidation.formatForDial("919876543210"))
        assertEquals("+919876543210", DialPhoneValidation.normalize("919876543210"))
        assertEquals("tel:+919876543210", DialPhoneValidation.toTelUri("919876543210"))
        assertTrue(DialPhoneValidation.isDialable("919876543210"))
    }

    @Test
    fun `preserves Indian numbers that already have plus 91`() {
        assertEquals("+919876543210", DialPhoneValidation.formatForDial("+919876543210"))
        assertEquals("tel:+919876543210", DialPhoneValidation.toTelUri("+919876543210"))
        // Separators collapse; no second prefix is ever added (idempotent).
        assertEquals("+919876543210", DialPhoneValidation.formatForDial("+91 98765 43210"))
        assertEquals("+919876543210", DialPhoneValidation.formatForDial("+91-98765-43210"))
        assertEquals("+919876543210", DialPhoneValidation.formatForDial("++919876543210"))
        assertEquals("tel:+919876543210", DialPhoneValidation.toTelUri("+91 (98765) 43210"))
    }

    @Test
    fun `leaves 10-digit Indian mobiles untouched`() {
        // Domestic dialling needs no country code; never invent one.
        assertEquals("9876543210", DialPhoneValidation.formatForDial("9876543210"))
        assertEquals("tel:9876543210", DialPhoneValidation.toTelUri("9876543210"))
        assertTrue(DialPhoneValidation.isDialable("9876543210"))
    }

    @Test
    fun `normalizes Indian trunk-zero form to E164`() {
        // Domestic `09876543210` → `+919876543210` (India country context).
        assertEquals("+919876543210", DialPhoneValidation.formatForDial("09876543210"))
        assertEquals("tel:+919876543210", DialPhoneValidation.toTelUri("09876543210"))
        assertTrue(DialPhoneValidation.isDialable("09876543210"))
    }

    @Test
    fun `does not mistake non-mobile 91 numbers for Indian mobiles`() {
        // 91 followed by a non-mobile national part (starts 1-5, 0): not converted.
        assertEquals("911234567890", DialPhoneValidation.formatForDial("911234567890"))
        assertEquals("tel:911234567890", DialPhoneValidation.toTelUri("911234567890"))
        // Wrong lengths with a 91 prefix: never rewritten.
        assertEquals("91987654321", DialPhoneValidation.formatForDial("91987654321"))
        assertEquals("9198765432101", DialPhoneValidation.formatForDial("9198765432101"))
    }

    @Test
    fun `preserves valid international numbers`() {
        assertEquals("447911123456", DialPhoneValidation.formatForDial("447911123456"))
        assertEquals("tel:447911123456", DialPhoneValidation.toTelUri("447911123456"))
        assertEquals("+447911123456", DialPhoneValidation.formatForDial("+447911123456"))
        assertEquals("tel:+447911123456", DialPhoneValidation.toTelUri("+447911123456"))
        assertTrue(DialPhoneValidation.isDialable("447911123456"))
    }

    @Test
    fun `handles spaces hyphens and parens in dial numbers`() {
        assertEquals(
            "tel:+919876543210",
            DialPhoneValidation.toTelUri("91 98765-43210")
        )
        assertEquals(
            "tel:+919876543210",
            DialPhoneValidation.toTelUri("(91) 9876543210")
        )
        assertEquals("tel:9876543210", DialPhoneValidation.toTelUri("(987) 654-3210"))
    }

    @Test
    fun `rejects empty and invalid dial numbers without a tel uri`() {
        listOf("91", "91987", "+", "++", "00", "0123456", "abc").forEach {
            assertNull("should reject: '$it'", DialPhoneValidation.toTelUri(it))
        }
        assertEquals("", DialPhoneValidation.formatForDial(null))
        assertEquals("", DialPhoneValidation.formatForDial("   "))
    }
}

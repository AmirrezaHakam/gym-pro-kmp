package com.gympro.domain.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IranianInputValidatorTest {

    @Test
    fun `normalizes persian and arabic digits and validates iranian mobile format`() {
        assertEquals("09123456789", IranianInputValidator.normalizeMobileOrNull("09123456789"))
        assertEquals("09123456789", IranianInputValidator.normalizeMobileOrNull("  ۰۹۱۲۳۴۵۶۷۸۹  "))
        assertEquals("09123456789", IranianInputValidator.normalizeMobileOrNull("٠٩١٢٣٤٥٦٧٨٩"))

        assertTrue(IranianInputValidator.isValidMobile("۰۹۳۵۱۲۳۴۵۶۷"))
        assertFalse(IranianInputValidator.isValidMobile("0912345678"))
        assertFalse(IranianInputValidator.isValidMobile("091234567890"))
        assertFalse(IranianInputValidator.isValidMobile("08123456789"))
        assertFalse(IranianInputValidator.isValidMobile("9123456789"))
        assertNull(IranianInputValidator.normalizeMobileOrNull("0912abc6789"))
    }

    @Test
    fun `password strength requires at least 8 chars with letter and digit`() {
        assertTrue(IranianInputValidator.isStrongPassword("Abcd1234"))
        assertFalse(IranianInputValidator.isStrongPassword("Abc123"))
        assertFalse(IranianInputValidator.isStrongPassword("abcdefgh"))
        assertFalse(IranianInputValidator.isStrongPassword("12345678"))
    }
}

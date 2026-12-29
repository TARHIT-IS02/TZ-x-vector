package com.tzerone.tzphotoedit.expiry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpiryEvaluatorTest {

    @Test
    fun validEnabledAndVersionEqual_isNotExpired() {
        val decision = ExpiryEvaluator.parseAndEvaluate(
            documentExists = true,
            rawEnabled = true,
            rawMinVersionCode = 1L,
            appVersionCode = 1L
        )
        assertTrue(decision is ExpiryDecision.Valid)
        val valid = decision as ExpiryDecision.Valid
        assertEquals(true, valid.snapshot.enabled)
        assertEquals(1L, valid.snapshot.minVersionCode)
        assertFalse(valid.isExpired)
    }

    @Test
    fun validEnabledAndVersionHigher_isNotExpired() {
        val decision = ExpiryEvaluator.parseAndEvaluate(
            documentExists = true,
            rawEnabled = true,
            rawMinVersionCode = 1L,
            appVersionCode = 5L
        )
        assertTrue(decision is ExpiryDecision.Valid)
        assertFalse((decision as ExpiryDecision.Valid).isExpired)
    }

    @Test
    fun validDisabled_isExpiredRegardlessOfVersion() {
        val decision = ExpiryEvaluator.parseAndEvaluate(
            documentExists = true,
            rawEnabled = false,
            rawMinVersionCode = 1L,
            appVersionCode = 99L
        )
        assertTrue(decision is ExpiryDecision.Valid)
        assertTrue((decision as ExpiryDecision.Valid).isExpired)
    }

    @Test
    fun validEnabledButVersionLower_isExpired() {
        val decision = ExpiryEvaluator.parseAndEvaluate(
            documentExists = true,
            rawEnabled = true,
            rawMinVersionCode = 2L,
            appVersionCode = 1L
        )
        assertTrue(decision is ExpiryDecision.Valid)
        assertTrue((decision as ExpiryDecision.Valid).isExpired)
    }

    @Test
    fun missingDocument_isInvalid() {
        val decision = ExpiryEvaluator.parseAndEvaluate(
            documentExists = false,
            rawEnabled = true,
            rawMinVersionCode = 1L,
            appVersionCode = 1L
        )
        assertTrue(decision is ExpiryDecision.Invalid)
    }

    @Test
    fun wrongEnabledType_isInvalid() {
        assertTrue(
            ExpiryEvaluator.parseAndEvaluate(true, "true", 1L, 1L) is ExpiryDecision.Invalid
        )
        assertTrue(
            ExpiryEvaluator.parseAndEvaluate(true, 1L, 1L, 1L) is ExpiryDecision.Invalid
        )
        assertTrue(
            ExpiryEvaluator.parseAndEvaluate(true, null, 1L, 1L) is ExpiryDecision.Invalid
        )
    }

    @Test
    fun wrongMinVersionCodeType_isInvalid() {
        assertTrue(
            ExpiryEvaluator.parseAndEvaluate(true, true, "2", 1L) is ExpiryDecision.Invalid
        )
        assertTrue(
            ExpiryEvaluator.parseAndEvaluate(true, true, 2.0, 1L) is ExpiryDecision.Invalid
        )
        assertTrue(
            ExpiryEvaluator.parseAndEvaluate(true, true, 2, 1L) is ExpiryDecision.Invalid
        )
        assertTrue(
            ExpiryEvaluator.parseAndEvaluate(true, true, true, 1L) is ExpiryDecision.Invalid
        )
        assertTrue(
            ExpiryEvaluator.parseAndEvaluate(true, true, null, 1L) is ExpiryDecision.Invalid
        )
    }
}

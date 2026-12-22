package com.gympro.domain.dto

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BiometricsLockersContractTest {

    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun `biometric and locker enums serialize with exact wire names`() {
        assertEquals(listOf("MALE", "FEMALE", "ANY"), LockerGender.entries.map { it.name })
        assertEquals(listOf("AVAILABLE", "OCCUPIED", "MAINTENANCE"), LockerStatus.entries.map { it.name })
        assertEquals(
            listOf("CHECKOUT", "STAFF_OVERRIDE", "AUTO_EXPIRE"),
            LockerReleaseReason.entries.map { it.name },
        )
        assertEquals(listOf("FINGERPRINT", "FACE"), BiometricType.entries.map { it.name })
        assertEquals(
            listOf("LOCAL_USB", "ONNX_FACE", "EXTERNAL_TERMINAL", "ANDROID_BIOMETRIC"),
            BiometricProvider.entries.map { it.name },
        )
        assertEquals(listOf("FACE", "FINGERPRINT", "QR", "MANUAL"), AccessMethod.entries.map { it.name })
        assertEquals(listOf("CHECK_IN", "CHECK_OUT", "DENIED"), AccessAction.entries.map { it.name })

        assertEquals("\"MAINTENANCE\"", json.encodeToString(LockerStatus.MAINTENANCE))
        assertEquals("\"ANDROID_BIOMETRIC\"", json.encodeToString(BiometricProvider.ANDROID_BIOMETRIC))
        assertEquals("\"MANUAL\"", json.encodeToString(AccessMethod.MANUAL))
        assertEquals("\"DENIED\"", json.encodeToString(AccessAction.DENIED))
    }

    @Test
    fun `biometric credential summary never exposes encrypted template data`() {
        val summary = BiometricCredentialSummaryDto(
            id = "cred-1",
            memberId = "member-1",
            type = BiometricType.FACE,
            provider = BiometricProvider.ONNX_FACE,
            qualityScore = 0.93,
            createdAtMs = 1_700_000_000_000L,
            revokedAtMs = null,
        )

        val encoded = json.encodeToString(summary)
        assertFalse(encoded.contains("template", ignoreCase = true), "Summary leaked a template field: $encoded")
        assertFalse(encoded.contains("aes-gcm-secret"), "Summary leaked encrypted payload: $encoded")
        assertEquals(summary, json.decodeFromString<BiometricCredentialSummaryDto>(encoded))
    }

    @Test
    fun `access scan contract round-trips for face fingerprint qr and manual methods`() {
        val requests = listOf(
            AccessScanRequest(
                action = AccessAction.CHECK_IN,
                method = AccessMethod.FACE,
                templateEncrypted = "v1:aes-gcm:face-probe",
                deviceId = "gate-1",
                occurredAtMs = 1_700_000_000_000L,
            ),
            AccessScanRequest(
                action = AccessAction.CHECK_IN,
                method = AccessMethod.FINGERPRINT,
                credentialId = "cred-fp-1",
                templateEncrypted = "v1:aes-gcm:fingerprint-probe",
            ),
            AccessScanRequest(
                action = AccessAction.CHECK_OUT,
                method = AccessMethod.QR,
                qrPayload = "qr-opaque-token",
            ),
            AccessScanRequest(
                action = AccessAction.CHECK_OUT,
                method = AccessMethod.MANUAL,
                memberId = "member-1",
                deviceId = "reception-pc",
            ),
        )

        requests.forEach { request ->
            val encoded = json.encodeToString(request)
            assertTrue(encoded.contains("\"method\":\"${request.method.name}\""), encoded)
            assertEquals(request, json.decodeFromString<AccessScanRequest>(encoded))
        }

        val denied = AccessScanResultDto(
            allowed = false,
            action = AccessAction.DENIED,
            method = AccessMethod.FACE,
            reasonCode = "CONSENT_REQUIRED",
            messageFa = "رضایت بیومتریک ثبت نشده است.",
            occurredAtMs = 1_700_000_000_500L,
        )
        val encodedDenied = json.encodeToString(denied)
        val decodedDenied = json.decodeFromString<AccessScanResultDto>(encodedDenied)
        assertEquals(denied, decodedDenied)
        assertEquals(AccessAction.DENIED, decodedDenied.action)
        assertFalse(decodedDenied.allowed)
    }

    @Test
    fun `locker and biometric enrollment DTOs round-trip`() {
        val locker = LockerDto(
            id = "locker-1",
            number = "A-01",
            gender = LockerGender.FEMALE,
            zone = "MAIN",
            status = LockerStatus.AVAILABLE,
            currentMemberId = null,
            assignedAtMs = null,
        )
        assertEquals(locker, json.decodeFromString<LockerDto>(json.encodeToString(locker)))

        val create = LockerCreateRequest(number = "A-02")
        val decodedCreate = json.decodeFromString<LockerCreateRequest>(json.encodeToString(create))
        assertEquals(LockerGender.ANY, decodedCreate.gender)
        assertEquals("MAIN", decodedCreate.zone)

        val update = LockerUpdateRequest(gender = LockerGender.MALE, status = LockerStatus.MAINTENANCE)
        assertEquals(update, json.decodeFromString<LockerUpdateRequest>(json.encodeToString(update)))

        val enroll = BiometricEnrollRequest(
            memberId = "member-1",
            type = BiometricType.FINGERPRINT,
            provider = BiometricProvider.LOCAL_USB,
            templateEncrypted = "v1:aes-gcm:enroll-template",
            qualityScore = 0.88,
            consentGiven = true,
        )
        assertEquals(enroll, json.decodeFromString<BiometricEnrollRequest>(json.encodeToString(enroll)))
    }
}

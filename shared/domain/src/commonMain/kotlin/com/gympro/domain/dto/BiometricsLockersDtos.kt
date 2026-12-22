package com.gympro.domain.dto

import kotlinx.serialization.Serializable

@Serializable
enum class LockerGender {
    MALE,
    FEMALE,
    ANY,
}

/**
 * Target locker states. Legacy V1 persistence stores [MAINTENANCE] as `OUT_OF_SERVICE`
 * until a dedicated table rebuild is approved.
 */
@Serializable
enum class LockerStatus {
    AVAILABLE,
    OCCUPIED,
    MAINTENANCE,
}

@Serializable
enum class LockerReleaseReason {
    CHECKOUT,
    STAFF_OVERRIDE,
    AUTO_EXPIRE,
}

@Serializable
enum class BiometricType {
    FINGERPRINT,
    FACE,
}

@Serializable
enum class BiometricProvider {
    LOCAL_USB,
    ONNX_FACE,
    EXTERNAL_TERMINAL,
    ANDROID_BIOMETRIC,
}

@Serializable
enum class AccessMethod {
    FACE,
    FINGERPRINT,
    QR,
    MANUAL,
}

/**
 * Requests use [CHECK_IN] or [CHECK_OUT]; [DENIED] is emitted only in server results.
 */
@Serializable
enum class AccessAction {
    CHECK_IN,
    CHECK_OUT,
    DENIED,
}

@Serializable
data class LockerDto(
    val id: String,
    val number: String,
    val gender: LockerGender,
    val zone: String,
    val status: LockerStatus,
    val currentMemberId: String? = null,
    val assignedAtMs: Long? = null,
)

/**
 * Server projection for `GET /api/v1/lockers` (Phase 2 `LockerView`).
 *
 * Superset of [LockerDto] plus the legacy `Locker` fields so older clients can keep decoding.
 * [status] maps persistence `OUT_OF_SERVICE` to [LockerStatus.MAINTENANCE].
 */
@Serializable
data class LockerViewDto(
    val id: String,
    val number: String,
    val lockerNumber: String,
    val gender: LockerGender,
    val zone: String,
    val status: LockerStatus,
    val currentMemberId: String? = null,
    val currentMemberName: String? = null,
    val currentCheckInId: String? = null,
    val assignedAtMs: Long? = null,
    val updatedAtMs: Long,
)

@Serializable
data class LockerCreateRequest(
    val number: String,
    val gender: LockerGender = LockerGender.ANY,
    val zone: String = "MAIN",
)

@Serializable
data class LockerUpdateRequest(
    val number: String? = null,
    val gender: LockerGender? = null,
    val zone: String? = null,
    val status: LockerStatus? = null,
)

/**
 * Enrollment carries only an AES-GCM encrypted biometric template/embedding.
 * Raw fingerprint images, face images, and plaintext templates are never accepted.
 * [consentGiven] must be true; the server records the explicit consent in biometric_consents.
 */
@Serializable
data class BiometricEnrollRequest(
    val memberId: String,
    val type: BiometricType,
    val provider: BiometricProvider,
    val templateEncrypted: String,
    val qualityScore: Double? = null,
    val consentGiven: Boolean = false,
)

/**
 * Safe credential projection for API responses. Never includes `template_encrypted`.
 */
@Serializable
data class BiometricCredentialSummaryDto(
    val id: String,
    val memberId: String,
    val type: BiometricType,
    val provider: BiometricProvider,
    val qualityScore: Double? = null,
    val createdAtMs: Long,
    val revokedAtMs: Long? = null,
)

/**
 * Provider-agnostic check-in/out scan request.
 *
 * Method requirements:
 * - [AccessMethod.FACE] / [AccessMethod.FINGERPRINT]: non-blank [templateEncrypted] (AES-GCM encrypted probe),
 *   optionally paired with a resolved [credentialId].
 * - [AccessMethod.QR]: non-blank [qrPayload].
 * - [AccessMethod.MANUAL]: non-blank [memberId].
 */
@Serializable
data class AccessScanRequest(
    val action: AccessAction = AccessAction.CHECK_IN,
    val method: AccessMethod,
    val memberId: String? = null,
    val credentialId: String? = null,
    val qrPayload: String? = null,
    val templateEncrypted: String? = null,
    val deviceId: String? = null,
    val occurredAtMs: Long? = null,
)

@Serializable
data class AccessScanResultDto(
    val allowed: Boolean,
    val action: AccessAction,
    val method: AccessMethod,
    val memberId: String? = null,
    val memberName: String? = null,
    val credentialId: String? = null,
    val checkInId: String? = null,
    val lockerId: String? = null,
    val lockerNumber: String? = null,
    val reasonCode: String? = null,
    val messageFa: String = "",
    val occurredAtMs: Long,
)

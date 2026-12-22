package com.gympro.app

import com.gympro.app.feature.gate.GateKioskViewModel
import com.gympro.app.feature.lockers.LockerGridViewModel
import com.gympro.app.feature.members.MembersViewModel
import com.gympro.data.remote.ApiException
import com.gympro.domain.dto.AccessAction
import com.gympro.domain.dto.AccessMethod
import com.gympro.domain.dto.AccessScanRequest
import com.gympro.domain.dto.AccessScanResultDto
import com.gympro.domain.dto.BiometricCredentialSummaryDto
import com.gympro.domain.dto.BiometricEnrollRequest
import com.gympro.domain.dto.BiometricProvider
import com.gympro.domain.dto.BiometricType
import com.gympro.domain.dto.LockerCreateRequest
import com.gympro.domain.dto.LockerGender
import com.gympro.domain.dto.LockerStatus
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.DebtSettlementRequest
import com.gympro.domain.dto.DebtSettlementResponse
import com.gympro.domain.dto.LockerUpdateRequest
import com.gympro.domain.dto.LockerViewDto
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.MemberSummaryDto
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.UpdateMemberRequest
import com.gympro.domain.dto.WalletTopUpRequest
import com.gympro.domain.dto.WalletTopUpResponse
import com.gympro.domain.model.DebtLedgerEntry
import com.gympro.domain.model.Member
import com.gympro.domain.model.WalletLedgerEntry
import com.gympro.domain.repository.BiometricRepository
import com.gympro.domain.repository.GateAndLockerRepository
import com.gympro.domain.repository.MemberRepository
import com.gympro.domain.repository.SubscriptionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.io.IOException
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class Phase3ClientLogicTest {

    @Test
    fun kioskBlankInputHasFieldErrorAndSendsNoRequest() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeGateAndLockerRepository()
            val viewModel = GateKioskViewModel(repo)

            assertNotNull(viewModel.uiState.value.inputError)
            viewModel.submitScan()
            runCurrent()
            assertEquals(0, repo.scanRequests.size)

            viewModel.onMethodChange(AccessMethod.QR)
            viewModel.onInputChange("QR-PAYLOAD-1")
            assertNull(viewModel.uiState.value.inputError)
            repo.scanResult = { request ->
                Result.success(
                    checkInResult(
                        request = request,
                        memberName = "Sara",
                    ),
                )
            }
            viewModel.submitScan()
            runCurrent()

            assertEquals(1, repo.scanRequests.size)
            val sent = repo.scanRequests.single()
            assertEquals(AccessMethod.QR, sent.method)
            assertEquals("QR-PAYLOAD-1", sent.qrPayload)
            assertNull(sent.memberId)
            assertEquals("Sara", viewModel.uiState.value.result?.memberName)
            assertEquals("", viewModel.uiState.value.input)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun kioskHistoryKeepsLatestTenAndSurfacesNetworkError() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeGateAndLockerRepository()
            val viewModel = GateKioskViewModel(repo)
            repo.scanResult = { request ->
                Result.success(checkInResult(request = request, memberName = request.memberId.orEmpty()))
            }

            (1..12).forEach { i ->
                viewModel.onInputChange("M$i")
                viewModel.submitScan()
                runCurrent()
            }

            val history = viewModel.uiState.value.history
            assertEquals(10, history.size)
            assertEquals("M12", history.first().memberName)
            assertEquals("M3", history.last().memberName)

            repo.scanResult = { Result.failure(IOException("offline")) }
            viewModel.onInputChange("M13")
            viewModel.submitScan()
            runCurrent()

            val state = viewModel.uiState.value
            assertNull(state.result)
            assertFalse(state.isScanning)
            assertNotNull(state.errorMessage)
            assertTrue(state.errorMessage.isNotBlank())
            assertEquals(10, state.history.size)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun lockerGridFiltersForceReleaseMaintenanceAndDuplicateCreate() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeGateAndLockerRepository()
            val lockerA = lockerView("a", "1", LockerStatus.AVAILABLE, LockerGender.MALE, "MAIN")
            val lockerB = lockerView("b", "2", LockerStatus.OCCUPIED, LockerGender.FEMALE, "VIP")
            val lockerC = lockerView("c", "3", LockerStatus.MAINTENANCE, LockerGender.ANY, "MAIN")
            repo.listResult = { Result.success(listOf(lockerA, lockerB, lockerC)) }
            val viewModel = LockerGridViewModel(repo)

            viewModel.loadLockers()
            runCurrent()
            assertEquals(3, viewModel.uiState.value.lockers.size)

            viewModel.onStatusFilterChange(LockerStatus.OCCUPIED)
            viewModel.onGenderFilterChange(LockerGender.FEMALE)
            viewModel.onZoneFilterChange("VIP")
            assertEquals(listOf("b"), viewModel.uiState.value.filteredLockers.map { it.id })

            viewModel.onStatusFilterChange(null)
            viewModel.onGenderFilterChange(null)
            viewModel.onZoneFilterChange(null)
            viewModel.selectLocker(lockerB)
            repo.forceReleaseResult = { id ->
                Result.success(lockerView(id, "2", LockerStatus.AVAILABLE, LockerGender.FEMALE, "VIP"))
            }
            viewModel.forceReleaseSelected()
            runCurrent()
            assertEquals(
                LockerStatus.AVAILABLE,
                viewModel.uiState.value.lockers.first { it.id == "b" }.status,
            )
            assertEquals(LockerStatus.AVAILABLE, viewModel.uiState.value.selectedLocker?.status)
            assertNotNull(viewModel.uiState.value.successMessage)

            repo.updateResult = { id, request ->
                Result.success(
                    lockerView(
                        id = id,
                        number = "1",
                        status = request.status ?: LockerStatus.AVAILABLE,
                        gender = LockerGender.MALE,
                        zone = "MAIN",
                    ),
                )
            }
            viewModel.toggleMaintenance(lockerA)
            runCurrent()
            assertEquals(
                LockerStatus.MAINTENANCE,
                viewModel.uiState.value.lockers.first { it.id == "a" }.status,
            )

            viewModel.openAddDialog()
            viewModel.confirmAddLocker()
            runCurrent()
            assertEquals(0, repo.createRequests.size)
            assertNotNull(viewModel.uiState.value.addNumberError)

            viewModel.onAddNumberChange("1")
            repo.createResult = {
                Result.failure(
                    ApiException(
                        httpStatus = 409,
                        code = "LOCKER_EXISTS",
                        messageFa = "کمد تکراری است.",
                    ),
                )
            }
            viewModel.confirmAddLocker()
            runCurrent()
            assertTrue(viewModel.uiState.value.showAddDialog)
            assertNotNull(viewModel.uiState.value.addNumberError)
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals(1, repo.createRequests.size)

            repo.createResult = { request ->
                Result.success(
                    lockerView("d", request.number, LockerStatus.AVAILABLE, request.gender, request.zone),
                )
            }
            viewModel.onAddNumberChange("4")
            viewModel.confirmAddLocker()
            runCurrent()
            assertFalse(viewModel.uiState.value.showAddDialog)
            assertTrue(viewModel.uiState.value.lockers.any { it.id == "d" && it.number == "4" })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun biometricEnrollmentRequiresConsentAndRevokeRemovesCredential() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val member = Member(
                id = "m1",
                memberCode = "M-001",
                fullName = "Ali",
                mobile = "09120000000",
                createdAtMs = 1L,
                updatedAtMs = 1L,
            )
            val memberRepo = FakeMemberRepository(member)
            val biometricRepo = FakeBiometricRepository()
            val viewModel = MembersViewModel(
                memberRepository = memberRepo,
                subscriptionRepository = proxyRepository<SubscriptionRepository> { method ->
                    error("Unexpected subscription repository call $method")
                },
                biometricRepository = biometricRepo,
            )

            viewModel.selectMember("m1")
            runCurrent()
            assertEquals(
                "m1",
                viewModel.uiState.value.selectedMemberDetail?.member?.id,
                "detail error=${viewModel.uiState.value.errorMessage}, loading=${viewModel.uiState.value.isLoadingDetail}",
            )

            viewModel.openEnrollBiometricDialog()
            viewModel.onBiometricTemplateChange("encrypted-template")
            viewModel.confirmEnrollBiometric()
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals(0, biometricRepo.enrollRequests.size)
            assertNotNull(viewModel.uiState.value.biometricTemplateError)

            viewModel.onBiometricConsentChange(true)
            viewModel.onBiometricQualityChange("1.5")
            viewModel.confirmEnrollBiometric()
            runCurrent()
            assertEquals(0, biometricRepo.enrollRequests.size)
            assertNotNull(viewModel.uiState.value.biometricTemplateError)

            viewModel.onBiometricQualityChange("0.8")
            viewModel.confirmEnrollBiometric()
            runCurrent()
            val request = biometricRepo.enrollRequests.single()
            assertEquals("m1", request.memberId)
            assertEquals("encrypted-template", request.templateEncrypted)
            assertEquals(0.8, request.qualityScore)
            assertTrue(request.consentGiven)
            assertFalse(viewModel.uiState.value.showEnrollBiometricDialog)
            assertEquals(listOf("c1"), viewModel.uiState.value.biometrics.map { it.id })

            biometricRepo.revokeResult = { _, credentialId ->
                Result.success(
                    BiometricCredentialSummaryDto(
                        id = credentialId,
                        memberId = "m1",
                        type = BiometricType.FINGERPRINT,
                        provider = BiometricProvider.LOCAL_USB,
                        createdAtMs = 1L,
                    ),
                )
            }
            viewModel.revokeBiometric("c1")
            runCurrent()
            assertTrue(viewModel.uiState.value.biometrics.isEmpty())
            assertEquals(listOf("m1" to "c1"), biometricRepo.revokeRequests)

            biometricRepo.enrollResult = {
                Result.failure(
                    ApiException(
                        httpStatus = 500,
                        code = "BIOMETRIC_KEY_REQUIRED",
                        messageFa = "کلید رمزنگاری بیومتریک پیکربندی نشده است.",
                    ),
                )
            }
            viewModel.openEnrollBiometricDialog()
            viewModel.onBiometricConsentChange(true)
            viewModel.onBiometricTemplateChange("encrypted-template-2")
            viewModel.confirmEnrollBiometric()
            runCurrent()
            assertTrue(viewModel.uiState.value.showEnrollBiometricDialog)
            assertNotNull(viewModel.uiState.value.errorMessage)
            assertTrue(viewModel.uiState.value.biometrics.isEmpty())
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun checkInResult(
        request: AccessScanRequest,
        memberName: String,
    ): AccessScanResultDto = AccessScanResultDto(
        allowed = true,
        action = AccessAction.CHECK_IN,
        method = request.method,
        memberId = request.memberId ?: "m1",
        memberName = memberName,
        lockerNumber = "42",
        occurredAtMs = 1_000L,
    )

    private fun lockerView(
        id: String,
        number: String,
        status: LockerStatus,
        gender: LockerGender,
        zone: String,
    ): LockerViewDto = LockerViewDto(
        id = id,
        number = number,
        lockerNumber = number,
        gender = gender,
        zone = zone,
        status = status,
        updatedAtMs = 1L,
    )

    private inline fun <reified T : Any> proxyRepository(
        crossinline resultFor: (methodName: String) -> Any?,
    ): T = T::class.java.cast(
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            resultFor(method.name)
        },
    )

    private class FakeMemberRepository(private val member: Member) : MemberRepository {
        override suspend fun searchMembers(
            query: String,
            page: Int,
            pageSize: Int,
        ): Result<PagedResponse<MemberSummaryDto>> = error("Unexpected searchMembers call")

        override suspend fun getMemberDetail(memberId: String): Result<MemberDetailDto> =
            if (memberId == member.id) {
                Result.success(MemberDetailDto(member, emptyList(), emptyList()))
            } else {
                Result.failure(IOException("unknown member"))
            }

        override suspend fun createMember(
            request: CreateMemberRequest,
            idempotencyKey: String,
        ): Result<MemberDetailDto> = error("Unexpected createMember call")

        override suspend fun updateMember(
            memberId: String,
            request: UpdateMemberRequest,
            idempotencyKey: String,
        ): Result<MemberDetailDto> = error("Unexpected updateMember call")

        override suspend fun topUpWallet(
            memberId: String,
            request: WalletTopUpRequest,
            idempotencyKey: String,
        ): Result<WalletTopUpResponse> = error("Unexpected topUpWallet call")

        override suspend fun getWalletLedger(
            memberId: String,
            page: Int,
            pageSize: Int,
        ): Result<PagedResponse<WalletLedgerEntry>> = Result.failure(IOException("unused"))

        override suspend fun settleDebt(
            memberId: String,
            request: DebtSettlementRequest,
            idempotencyKey: String,
        ): Result<DebtSettlementResponse> = error("Unexpected settleDebt call")

        override suspend fun getDebtLedger(
            memberId: String,
            page: Int,
            pageSize: Int,
        ): Result<PagedResponse<DebtLedgerEntry>> = Result.failure(IOException("unused"))

        override suspend fun uploadMemberPhoto(
            memberId: String,
            imageBytes: ByteArray,
            contentType: String,
        ): Result<Member> = error("Unexpected uploadMemberPhoto call")

        override suspend fun getMemberPhotoBytes(memberId: String): Result<ByteArray?> = error("Unexpected photo call")
    }

    private class FakeGateAndLockerRepository : GateAndLockerRepository {
        val scanRequests = mutableListOf<AccessScanRequest>()
        val createRequests = mutableListOf<LockerCreateRequest>()
        var scanResult: (AccessScanRequest) -> Result<AccessScanResultDto> = { error("scan not configured") }
        var listResult: () -> Result<List<LockerViewDto>> = { Result.success(emptyList()) }
        var createResult: (LockerCreateRequest) -> Result<LockerViewDto> = { error("create not configured") }
        var updateResult: (String, LockerUpdateRequest) -> Result<LockerViewDto> = { _, _ ->
            error("update not configured")
        }
        var forceReleaseResult: (String) -> Result<LockerViewDto> = { error("force-release not configured") }

        override suspend fun scanAccess(request: AccessScanRequest): Result<AccessScanResultDto> {
            scanRequests += request
            return scanResult(request)
        }

        override suspend fun listLockers(
            status: LockerStatus?,
            gender: LockerGender?,
            zone: String?,
        ): Result<List<LockerViewDto>> = listResult()

        override suspend fun createLocker(request: LockerCreateRequest): Result<LockerViewDto> {
            createRequests += request
            return createResult(request)
        }

        override suspend fun updateLocker(
            lockerId: String,
            request: LockerUpdateRequest,
        ): Result<LockerViewDto> = updateResult(lockerId, request)

        override suspend fun forceReleaseLocker(lockerId: String): Result<LockerViewDto> =
            forceReleaseResult(lockerId)
    }

    private class FakeBiometricRepository : BiometricRepository {
        val enrollRequests = mutableListOf<BiometricEnrollRequest>()
        val revokeRequests = mutableListOf<Pair<String, String>>()
        var enrollResult: (BiometricEnrollRequest) -> Result<BiometricCredentialSummaryDto> = { request ->
            Result.success(
                BiometricCredentialSummaryDto(
                    id = "c${enrollRequests.size}",
                    memberId = request.memberId,
                    type = request.type,
                    provider = request.provider,
                    qualityScore = request.qualityScore,
                    createdAtMs = 1L,
                ),
            )
        }
        var revokeResult: (String, String) -> Result<BiometricCredentialSummaryDto> = { _, _ ->
            error("revoke not configured")
        }

        override suspend fun enrollBiometric(
            memberId: String,
            request: BiometricEnrollRequest,
        ): Result<BiometricCredentialSummaryDto> {
            enrollRequests += request
            return enrollResult(request)
        }

        override suspend fun listBiometrics(memberId: String): Result<List<BiometricCredentialSummaryDto>> =
            Result.success(emptyList())

        override suspend fun revokeBiometric(
            memberId: String,
            credentialId: String,
        ): Result<BiometricCredentialSummaryDto> {
            revokeRequests += memberId to credentialId
            return revokeResult(memberId, credentialId)
        }
    }
}

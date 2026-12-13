package co.nilin.opex.profile.app.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.profile.core.data.otp.*
import co.nilin.opex.profile.core.data.otp.OtpMethod.*
import co.nilin.opex.profile.core.data.otp.WithdrawOtpAction.*
import co.nilin.opex.profile.core.data.profile.Profile
import co.nilin.opex.profile.core.spi.OtpProxy
import co.nilin.opex.profile.core.spi.OtpSettingsPersister
import co.nilin.opex.profile.core.spi.ProfilePersister
import co.nilin.opex.utility.error.data.OpexException
import io.mockk.*
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.UUID

class OtpSettingsServiceTest {
    private val store = mockk<OtpSettingsPersister>()
    private val profiles = mockk<ProfilePersister>()
    private val otp = mockk<OtpProxy>()
    private val service = OtpSettingsService(store, profiles, otp, listOf(SMS, EMAIL), 1, 2)
    private val user = "user"
    private val initial = OtpSettings(LoginOtp.SMS, setOf(SMS, EMAIL), 0)

    init {
        coEvery { profiles.getProfile(user) } returns Profile("a@example.org", user, mobile = "123")
        coEvery { store.find(user) } returns initial
        coEvery { otp.totpStatus(user) } returns TotpStatus(true, true)
        coEvery { otp.requestOtp(any()) } returns TempOtpResponse(null, null)
        coEvery { store.savePendingWithdrawChange(user, any(), any(), any()) } returns true
    }

    @Test
    fun withdrawalSettingsExcludeLoginWhileAdminSettingsRetainIt() = runBlocking {
        val response = service.getWithdrawOtpSettings(user)
        assertEquals(OtpSettingsService.WithdrawOtpSettingsResponse(setOf(SMS, EMAIL), 1, 2), response)
        assertEquals(LoginOtp.SMS, service.getOtpSettings(user).login)
    }

    @Test
    fun defaultsToSmsAndEmailUntilUserChoosesMethods() = runBlocking {
        assertEquals(setOf(SMS, EMAIL), service.getOtpSettings(user).withdraw)
        coEvery { store.find(user) } returns initial.copy(withdraw = setOf(TOTP), version = 1)
        assertEquals(setOf(TOTP), service.getOtpSettings(user).withdraw)
    }

    @Test
    fun invalidChangesAreRejectedBeforeSendingCodes() {
        val cases = listOf(
            Triple(TOTP, ENABLE, OpexError.WithdrawOTPMaximumExceeded),
            Triple(EMAIL, ENABLE, OpexError.OTPAlreadyEnabled),
            Triple(TOTP, DISABLE, OpexError.OTPMethodNotEnabled)
        )
        for ((method, action, expected) in cases) {
            val error = assertThrows(OpexException::class.java) {
                runBlocking { service.requestWithdrawMethodChange(user, method, action) }
            }
            assertEquals(expected, error.error)
        }
        coVerify(exactly = 0) { otp.requestOtp(any()) }
        coVerify(exactly = 0) { store.savePendingWithdrawChange(any(), any(), any(), any()) }
    }

    @Test
    fun levelTwoUsesConfiguredDefaults() = runBlocking {
        coEvery { store.initializeWithdrawMethods(user, any()) } just Runs
        val configured = OtpSettingsService(store, profiles, otp, listOf(EMAIL), 1, 1)
        configured.initializeDefaultWithdrawMethods(user)
        coVerify { store.initializeWithdrawMethods(user, setOf(EMAIL)) }
        val response = configured.getOtpSettings(user)
        assertEquals(1, response.minMethods)
        assertEquals(1, response.maxMethods)
    }

    @Test
    fun emptySettingsCannotBeActivatedByUserBeforeLevelTwo() {
        coEvery { store.find(user) } returns initial.copy(withdraw = emptySet())
        val error = assertThrows(OpexException::class.java) {
            runBlocking { service.requestWithdrawMethodChange(user, SMS, ENABLE) }
        }
        assertEquals(OpexError.WithdrawOTPNotConfigured, error.error)
        coVerify(exactly = 0) { otp.requestOtp(any()) }
    }

    @Test
    fun adminUsesSameLimitsAndDoesNotSendCodes() = runBlocking {
        val configured = OtpSettingsService(store, profiles, otp, listOf(SMS, EMAIL), 2, 3)
        val invalid = AdminWithdrawOtpRequest(listOf(SMS))
        assertThrows(OpexException::class.java) { runBlocking { configured.requestWithdrawMethodChange(user, EMAIL, DISABLE) } }
        assertThrows(OpexException::class.java) { runBlocking { configured.replaceWithdrawMethodsAsAdmin("admin", user, invalid) } }
        val updated = initial.copy(withdraw = setOf(SMS, EMAIL, TOTP), version = 1)
        coEvery { store.find(user) } returnsMany listOf(initial, updated)
        coEvery { store.updateWithdraw(user, updated.withdraw, 0) } returns true
        assertEquals(updated.withdraw, configured.replaceWithdrawMethodsAsAdmin("admin", user, AdminWithdrawOtpRequest(updated.withdraw.toList())).withdraw)
        coVerify(exactly = 0) { otp.requestOtp(any()) }
    }

    @Test
    fun invalidDefaultsFailAtStartup() {
        assertThrows(IllegalArgumentException::class.java) { OtpSettingsService(store, profiles, otp, listOf(SMS), 2, 2) }
        assertThrows(IllegalArgumentException::class.java) { OtpSettingsService(store, profiles, otp, listOf(TOTP), 1, 2) }
    }

    @Test
    fun disablingEmailOnlySendsAndChecksEmail() = runBlocking {
        coEvery { otp.requestOtp(any()) } returns TempOtpResponse("012345", null)
        val pending = slot<UUID>()
        coEvery { store.savePendingWithdrawChange(user, capture(pending), setOf(SMS), 0) } returns true
        val response = service.requestWithdrawMethodChange(user, EMAIL, DISABLE)
        assertEquals(TempOtpResponse("012345", OTPReceiver("a@example.org", OTPType.EMAIL)), response)
        val id = pending.captured
        coVerify(exactly = 1) { otp.requestOtp(any()) }
        coVerify { otp.requestOtp(match { it.receivers.single().type == OTPType.EMAIL && it.action == "WITHDRAW_SETTINGS:$id" }) }
        coEvery { store.findPendingWithdrawChangeId(user, setOf(SMS), 0) } returns id
        coEvery { otp.verifyOtp(match {
            it.action == "WITHDRAW_SETTINGS:$id" && it.receiver == "a@example.org" && it.otpCodes == listOf(OTPCode(OTPType.EMAIL, "012345"))
        }) } returns OTPVerifyResponse(true, OTPResultType.VALID)
        coEvery { store.applyPendingWithdrawChange(user, id, 0) } returns true
        assertEquals(OTPVerifyResponse(true, OTPResultType.VALID), service.confirmWithdrawMethodChange(user, ConfirmWithdrawOtp(EMAIL, "012345"), DISABLE))
        coVerify(exactly = 1) { otp.verifyOtp(any()) }
    }

    @Test
    fun enablingTotpOnlyRequiresAuthenticator() = runBlocking {
        val current = initial.copy(withdraw = setOf(EMAIL), version = 1)
        val updated = current.copy(withdraw = setOf(EMAIL, TOTP), version = 2)
        coEvery { store.find(user) } returns current
        coEvery { otp.totpStatus(user) } returns TotpStatus(true, true, "Opex : user")
        val response = service.requestWithdrawMethodChange(user, TOTP, ENABLE)
        assertEquals(TempOtpResponse(null, OTPReceiver("Opex : user", OTPType.TOTP)), response)
        val id = UUID.randomUUID()
        coEvery { store.findPendingWithdrawChangeId(user, updated.withdraw, 1) } returns id
        coEvery { otp.verifyTotp(user, "123456") } returns true
        coEvery { store.applyPendingWithdrawChange(user, id, 1) } returns true
        assertEquals(OTPVerifyResponse(true, OTPResultType.VALID), service.confirmWithdrawMethodChange(user, ConfirmWithdrawOtp(TOTP, "123456"), ENABLE))
        coVerify(exactly = 0) { otp.requestOtp(any()) }
        coVerify(exactly = 0) { otp.verifyOtp(any()) }
    }

    @Test
    fun expiredEmailCodeDoesNotChangeSettings() {
        coEvery { store.findPendingWithdrawChangeId(user, setOf(SMS), 0) } returns UUID.randomUUID()
        coEvery { otp.verifyOtp(any()) } returns OTPVerifyResponse(false, OTPResultType.EXPIRED)
        val error = assertThrows(OpexException::class.java) {
            runBlocking { service.confirmWithdrawMethodChange(user, ConfirmWithdrawOtp(EMAIL, "123456"), DISABLE) }
        }
        assertEquals(OpexError.ExpiredOTP, error.error)
        coVerify(exactly = 0) { store.applyPendingWithdrawChange(any(), any(), any()) }
    }

    @Test
    fun cannotRemoveLastMethod() {
        coEvery { store.find(user) } returns initial.copy(withdraw = setOf(SMS))
        val error = assertThrows(OpexException::class.java) {
            runBlocking { service.requestWithdrawMethodChange(user, SMS, DISABLE) }
        }
        assertEquals(OpexError.WithdrawOTPMinimumRequired, error.error)
        coVerify(exactly = 0) { otp.requestOtp(any()) }
    }

    @Test
    fun differentPendingChangeCannotBeConfirmed() {
        coEvery { store.findPendingWithdrawChangeId(user, setOf(EMAIL), 0) } returns null
        val error = assertThrows(OpexException::class.java) {
            runBlocking { service.confirmWithdrawMethodChange(user, ConfirmWithdrawOtp(SMS, "123456"), DISABLE) }
        }
        assertEquals(OpexError.WithdrawOTPChangeNotFound, error.error)
        coVerify(exactly = 0) { otp.verifyOtp(any()) }
        coVerify(exactly = 0) { store.applyPendingWithdrawChange(any(), any(), any()) }
    }

    @Test
    fun unregisteredTotpCannotBeSelected() {
        coEvery { store.find(user) } returns initial.copy(withdraw = setOf(SMS), version = 1)
        coEvery { otp.totpStatus(user) } returns TotpStatus(false, true)
        val error = assertThrows(OpexException::class.java) {
            runBlocking { service.requestWithdrawMethodChange(user, TOTP, ENABLE) }
        }
        assertEquals(OpexError.TOTPSetupIncomplete, error.error)
        coVerify(exactly = 0) { store.savePendingWithdrawChange(any(), any(), any(), any()) }
    }

    @Test
    fun invalidAuthenticatorCodeDoesNotDisableTotp() {
        coEvery { store.find(user) } returns initial.copy(withdraw = setOf(TOTP, EMAIL), version = 1)
        coEvery { store.findPendingWithdrawChangeId(user, setOf(EMAIL), 1) } returns UUID.randomUUID()
        coEvery { otp.verifyTotp(user, "000000") } returns false
        val error = assertThrows(OpexException::class.java) {
            runBlocking { service.confirmWithdrawMethodChange(user, ConfirmWithdrawOtp(TOTP, "000000"), DISABLE) }
        }
        assertEquals(OpexError.InvalidTOTPCode, error.error)
        coVerify(exactly = 0) { store.applyPendingWithdrawChange(any(), any(), any()) }
    }

    @Test
    fun missingContactIdentifiesTheAffectedChannel() {
        coEvery { profiles.getProfile(user) } returns Profile(null, user)
        for ((method, expected) in listOf(SMS to OpexError.OTPMobileNotSet, EMAIL to OpexError.OTPEmailNotSet)) {
            val error = assertThrows(OpexException::class.java) {
                runBlocking { service.requestWithdrawMethodChange(user, method, DISABLE) }
            }
            assertEquals(expected, error.error)
        }
        coVerify(exactly = 0) { otp.requestOtp(any()) }
    }

    @Test
    fun duplicateAdminSelectionIsRejected() {
        val error = assertThrows(OpexException::class.java) {
            runBlocking { service.replaceWithdrawMethodsAsAdmin("admin", user, AdminWithdrawOtpRequest(listOf(SMS, SMS))) }
        }
        assertEquals(OpexError.DuplicateWithdrawOTPMethod, error.error)
    }

    @Test
    fun staleRequestAndConfirmationReportSettingsConflict() {
        val id = UUID.randomUUID()
        coEvery { store.savePendingWithdrawChange(user, any(), any(), any()) } returns false
        val requestError = assertThrows(OpexException::class.java) {
            runBlocking { service.requestWithdrawMethodChange(user, EMAIL, DISABLE) }
        }
        assertEquals(OpexError.OTPSettingsConflict, requestError.error)

        coEvery { store.findPendingWithdrawChangeId(user, setOf(SMS), 0) } returns id
        coEvery { otp.verifyOtp(any()) } returns OTPVerifyResponse(true, OTPResultType.VALID)
        coEvery { store.applyPendingWithdrawChange(user, id, 0) } returns false
        val confirmError = assertThrows(OpexException::class.java) {
            runBlocking { service.confirmWithdrawMethodChange(user, ConfirmWithdrawOtp(EMAIL, "123456"), DISABLE) }
        }
        assertEquals(OpexError.OTPSettingsConflict, confirmError.error)
    }
}

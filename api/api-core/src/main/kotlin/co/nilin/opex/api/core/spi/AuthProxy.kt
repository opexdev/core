package co.nilin.opex.api.core.spi

import co.nilin.opex.api.core.inout.ConfirmTwoFactorRequest
import co.nilin.opex.api.core.inout.RecipientName
import co.nilin.opex.api.core.inout.SetupTOTPResponse
import co.nilin.opex.api.core.inout.TOTPCode
import co.nilin.opex.api.core.inout.TwoFactorConfigResponse
import co.nilin.opex.api.core.inout.TwoFactorRequest
import co.nilin.opex.api.core.inout.TwoFactorResponse
import co.nilin.opex.api.core.inout.auth.*

interface AuthProxy {

    suspend fun findRecipient(token: String, sender: String, username: String): RecipientName

    suspend fun requestGetToken(request: PasswordFlowTokenRequest): TokenResponse
    suspend fun confirmGetToken(request: ConfirmPasswordFlowTokenRequest): TokenResponse
    suspend fun resendLoginOtp(request: ResendOtpRequest, token: String): ResendOtpResponse
    suspend fun getToken(request: ExternalIdpTokenRequest): TokenResponse
    suspend fun refreshToken(request: RefreshTokenRequest): TokenResponse
    suspend fun renewToken(request: RenewTokenRequest, token: String): TokenResponse
    suspend fun invalidateAllTokens(token: String)
    suspend fun registerUser(request: RegisterUserRequest): TempOtpResponse
    suspend fun resendRegistrationOtp(request: ResendOtpRequest): TempOtpResponse
    suspend fun verifyRegister(request: VerifyOTPRequest): OTPActionTokenResponse
    suspend fun confirmRegister(request: ConfirmRegisterRequest): Token
    suspend fun registerExternalIdpUser(request: ExternalIdpUserRegisterRequest): TokenResponse
    suspend fun forgetPassword(request: ForgotPasswordRequest): TempOtpResponse
    suspend fun resendForgetOtp(request: ResendOtpRequest): TempOtpResponse
    suspend fun verifyForget(request: VerifyOTPRequest): OTPActionTokenResponse
    suspend fun confirmForget(request: ConfirmForgetRequest)
    suspend fun logout(token: String)
    suspend fun logout(sessionId: String, token: String)
    suspend fun getSessions(request: SessionRequest, token: String): List<Sessions>
    suspend fun logoutOthers(token: String)
    suspend fun logoutAll(token: String)

    suspend fun getTwoFactorConfig(token: String): TwoFactorConfigResponse
    suspend fun requestEnableTwoFactor(request: TwoFactorRequest, token: String): TwoFactorResponse
    suspend fun confirmEnableTwoFactor(request: ConfirmTwoFactorRequest, token: String): OTPVerifyResponse
    suspend fun requestDisableTwoFactor(request: TwoFactorRequest, token: String): TwoFactorResponse
    suspend fun confirmDisableTwoFactor(request: ConfirmTwoFactorRequest, token: String): OTPVerifyResponse
    suspend fun setupTOTP(token: String): SetupTOTPResponse
    suspend fun verifyTOTPSetup(request: TOTPCode, token: String)

    suspend fun requestChangePassword(request: ChangePasswordRequest, token: String): ChangePasswordResponse
    suspend fun resendChangePasswordOtp(request: ResendChangePasswordOtpRequest, token: String): ResendOtpResponse
    suspend fun confirmChangePassword(request: ConfirmChangePasswordRequest, token: String)

    suspend fun forceChangePassword(request: ForceChangePasswordRequest)

    // Admin
    suspend fun createLegalRepresentative(request: ProvisionUserRequest, token: String): ProvisionUserResponse
    suspend fun createNaturalUser(request: ProvisionUserRequest, token: String): ProvisionUserResponse
    suspend fun deleteUser(uuid: String, token: String)
    suspend fun sendCredentials(uuid: String, token: String): SendCredentialsResponse
    suspend fun getUserSecurity(uuid: String, token: String): UserSecurityResponse
    suspend fun updateUserSecurity(uuid: String, request: UpdateUserSecurityRequest, token: String): UserSecurityResponse
    suspend fun getAccessCatalog(token: String): AccessCatalogResponse
    suspend fun getUserAccess(uuid: String, token: String): UserAccessResponse
    suspend fun updateUserPermissions(uuid: String, request: UpdateUserPermissionsRequest, token: String): UserAccessResponse
    suspend fun addUserRole(uuid: String, role: String, token: String): UserAccessResponse
    suspend fun removeUserRole(uuid: String, role: String, token: String): UserAccessResponse

}

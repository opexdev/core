package co.nilin.opex.api.ports.proxy.impl

import co.nilin.opex.api.core.inout.*
import co.nilin.opex.api.core.inout.auth.*
import co.nilin.opex.api.core.spi.AuthProxy
import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.LoggerDelegate
import co.nilin.opex.common.utils.isValidInternalId
import kotlinx.coroutines.reactive.awaitFirstOrElse
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.awaitBodilessEntity
import org.springframework.web.reactive.function.client.awaitBody
import org.springframework.web.reactive.function.client.body
import org.springframework.web.reactive.function.client.bodyToMono
import reactor.core.publisher.Mono

@Component
class AuthProxyImpl(@Qualifier("nlbWebClient") private val webClient: WebClient) : AuthProxy {

    private val logger by LoggerDelegate()

    @Value("\${app.auth-gateway.url}")
    private lateinit var baseUrl: String

    @Value("\${app.system.uuid:1}")
    private lateinit var systemUuid: String

    private data class TransferRecipient(val uuid: String, val firstName: String?, val lastName: String?)

    override suspend fun findRecipient(token: String, sender: String, username: String): RecipientName {
        if (!isValidInternalId(username)) throw OpexError.BadRequest.exception("Invalid username")
        val recipient = webClient.get()
            .uri("$baseUrl/internal/user/recipient/{username}", username)
            .headers { it.setBearerAuth(token) }
            .retrieve()
            .onStatus({ it == HttpStatus.NOT_FOUND }) { Mono.error(OpexError.UserNotFound.exception()) }
            .awaitBody<TransferRecipient>()
        if (recipient.uuid == systemUuid) throw OpexError.UserNotFound.exception()
        if (recipient.uuid == sender) throw OpexError.BadRequest.exception("Cannot transfer to yourself")
        return RecipientName(recipient.firstName, recipient.lastName)
    }

    override suspend fun requestGetToken(request: PasswordFlowTokenRequest): TokenResponse {
        return webClient.post()
            .uri("$baseUrl/v1/oauth/protocol/openid-connect/token")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TokenResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get token") }
    }

    override suspend fun confirmGetToken(request: ConfirmPasswordFlowTokenRequest): TokenResponse {
        return webClient.post()
            .uri("$baseUrl/v1/oauth/protocol/openid-connect/token/confirm")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TokenResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to confirm token") }
    }

    override suspend fun resendLoginOtp(
        request: ResendOtpRequest,
        token: String
    ): ResendOtpResponse {
        return webClient.post()
            .uri("$baseUrl/v1/oauth/protocol/openid-connect/token/resend-otp")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<ResendOtpResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to resend otp") }
    }

    override suspend fun getToken(request: ExternalIdpTokenRequest): TokenResponse {
        return webClient.post()
            .uri("$baseUrl/v1/oauth/protocol/openid-connect/token-external")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TokenResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get token") }
    }

    override suspend fun refreshToken(request: RefreshTokenRequest): TokenResponse {
        return webClient.post()
            .uri("$baseUrl/v1/oauth/protocol/openid-connect/refresh")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TokenResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to refresh token") }
    }

    override suspend fun renewToken(request: RenewTokenRequest, token: String): TokenResponse {
        return webClient.post()
            .uri("$baseUrl/v1/oauth/protocol/openid-connect/token/renew")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TokenResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to renew token") }
    }

    override suspend fun invalidateAllTokens(token: String) {
        webClient.post()
            .uri("$baseUrl/v1/admin/access/invalidate-tokens")
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .awaitBodilessEntity()
    }

    override suspend fun registerUser(request: RegisterUserRequest): TempOtpResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/public/register")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TempOtpResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to register user") }
    }

    override suspend fun resendRegistrationOtp(request: ResendOtpRequest): TempOtpResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/public/register/resend-otp")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TempOtpResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to resend registration OTP") }
    }

    override suspend fun verifyRegister(request: VerifyOTPRequest): OTPActionTokenResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/public/register/verify")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<OTPActionTokenResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to verify register") }
    }

    override suspend fun confirmRegister(request: ConfirmRegisterRequest): Token {
        return webClient.post()
            .uri("$baseUrl/v1/user/public/register/confirm")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<Token>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to confirm register") }
    }

    override suspend fun registerExternalIdpUser(request: ExternalIdpUserRegisterRequest): TokenResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/public/register-external")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TokenResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to register user") }
    }

    override suspend fun forgetPassword(request: ForgotPasswordRequest): TempOtpResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/public/forget")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TempOtpResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to forget password") }
    }

    override suspend fun resendForgetOtp(request: ResendOtpRequest): TempOtpResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/public/forget/resend-otp")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TempOtpResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to resend forgot-password OTP") }
    }

    override suspend fun verifyForget(request: VerifyOTPRequest): OTPActionTokenResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/public/forget/verify")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<OTPActionTokenResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to verify forget password") }
    }

    override suspend fun confirmForget(request: ConfirmForgetRequest) {
        webClient.post()
            .uri("$baseUrl/v1/user/public/forget/confirm")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun logout(token: String) {
        webClient.post()
            .uri("$baseUrl/v1/user/logout")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun logout(sessionId: String, token: String) {
        webClient.delete()
            .uri("$baseUrl/v1/user/session/$sessionId")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun getSessions(
        request: SessionRequest,
        token: String
    ): List<Sessions> {
        return webClient.post()
            .uri("$baseUrl/v1/user/session")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<List<Sessions>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get sessions") }
    }

    override suspend fun logoutOthers(token: String) {
        webClient.post()
            .uri("$baseUrl/v1/user/session/delete-others")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun logoutAll(token: String) {
        webClient.post()
            .uri("$baseUrl/v1/user/session/delete-all")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun getTwoFactorConfig(token: String): TwoFactorConfigResponse {
        return webClient.get()
            .uri("$baseUrl/v1/user/2fa")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TwoFactorConfigResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get 2fa config") }
    }

    override suspend fun requestEnableTwoFactor(
        request: TwoFactorRequest,
        token: String
    ): TwoFactorResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/2fa/enable/request")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TwoFactorResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to request enable 2fa") }
    }

    override suspend fun confirmEnableTwoFactor(
        request: ConfirmTwoFactorRequest,
        token: String
    ): OTPVerifyResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/2fa/enable/confirm")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<OTPVerifyResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to confirm enable 2fa") }
    }

    override suspend fun requestDisableTwoFactor(
        request: TwoFactorRequest,
        token: String
    ): TwoFactorResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/2fa/disable/request")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TwoFactorResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to request disable 2fa") }
    }

    override suspend fun confirmDisableTwoFactor(
        request: ConfirmTwoFactorRequest,
        token: String
    ): OTPVerifyResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/2fa/disable/confirm")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<OTPVerifyResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to confirm disable 2fa") }
    }

    override suspend fun setupTOTP(token: String): SetupTOTPResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/2fa/totp/setup")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<SetupTOTPResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to setup TOTP") }
    }

    override suspend fun verifyTOTPSetup(request: TOTPCode, token: String) {
        webClient.post()
            .uri("$baseUrl/v1/user/2fa/totp/verify")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun requestChangePassword(
        request: ChangePasswordRequest,
        token: String
    ): ChangePasswordResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/password/change")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<ChangePasswordResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to request change password") }
    }

    override suspend fun resendChangePasswordOtp(
        request: ResendChangePasswordOtpRequest,
        token: String
    ): ResendOtpResponse {
        return webClient.post()
            .uri("$baseUrl/v1/user/password/change/resend-otp")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<ResendOtpResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to resend change password otp") }
    }

    override suspend fun confirmChangePassword(request: ConfirmChangePasswordRequest, token: String) {
        webClient.post()
            .uri("$baseUrl/v1/user/password/change/confirm")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun forceChangePassword(request: ForceChangePasswordRequest) {
        webClient.post()
            .uri("$baseUrl/v1/user/password/force-change")
            .accept(MediaType.APPLICATION_JSON)
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun createLegalRepresentative(
        request: ProvisionUserRequest,
        token: String
    ): ProvisionUserResponse {
        return webClient.post()
            .uri("$baseUrl/v1/admin/user/legal-representative")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<ProvisionUserResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to create legal representative") }
    }

    override suspend fun deleteUser(uuid: String, token: String) {
        webClient.delete()
            .uri("$baseUrl/v1/admin/user/$uuid")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun createNaturalUser(
        request: ProvisionUserRequest,
        token: String
    ): ProvisionUserResponse {
        return webClient.post()
            .uri("$baseUrl/v1/admin/user/natural")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<ProvisionUserResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to create natural user") }
    }

    override suspend fun sendCredentials(uuid: String, token: String): SendCredentialsResponse {
        return webClient.post()
            .uri("$baseUrl/v1/admin/user/$uuid/credentials")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<SendCredentialsResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to send credentials of $uuid") }
    }

    override suspend fun getUserSecurity(uuid: String, token: String): UserSecurityResponse {
        return webClient.get()
            .uri("$baseUrl/v1/admin/user/$uuid/security")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<UserSecurityResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get security settings of $uuid") }
    }

    override suspend fun updateUserSecurity(
        uuid: String,
        request: UpdateUserSecurityRequest,
        token: String
    ): UserSecurityResponse {
        return webClient.put()
            .uri("$baseUrl/v1/admin/user/$uuid/security")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<UserSecurityResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to update security settings of $uuid") }
    }

    override suspend fun getAccessCatalog(token: String): AccessCatalogResponse {
        return webClient.get()
            .uri("$baseUrl/v1/admin/access")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<AccessCatalogResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get the access catalog") }
    }

    override suspend fun getUserAccess(uuid: String, token: String): UserAccessResponse {
        return webClient.get()
            .uri("$baseUrl/v1/admin/user/$uuid/access")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<UserAccessResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get access of $uuid") }
    }

    override suspend fun updateUserPermissions(
        uuid: String,
        request: UpdateUserPermissionsRequest,
        token: String
    ): UserAccessResponse {
        return webClient.put()
            .uri("$baseUrl/v1/admin/user/$uuid/access/permissions")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<UserAccessResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to update permissions of $uuid") }
    }

    override suspend fun addUserRole(uuid: String, role: String, token: String): UserAccessResponse {
        return webClient.put()
            .uri("$baseUrl/v1/admin/user/{uuid}/access/roles/{role}", uuid, role)
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<UserAccessResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to add role $role to $uuid") }
    }

    override suspend fun removeUserRole(uuid: String, role: String, token: String): UserAccessResponse {
        return webClient.delete()
            .uri("$baseUrl/v1/admin/user/{uuid}/access/roles/{role}", uuid, role)
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<UserAccessResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to remove role $role from $uuid") }
    }
}

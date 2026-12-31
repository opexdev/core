package co.nilin.opex.api.ports.proxy.impl

import co.nilin.opex.api.core.inout.auth.OTPVerifyResponse
import co.nilin.opex.api.core.inout.CompleteProfileRequest
import co.nilin.opex.api.core.inout.ContactUpdateConfirmRequest
import co.nilin.opex.api.core.inout.ContactUpdateRequest
import co.nilin.opex.api.core.inout.ProfileApprovalRequestUser
import co.nilin.opex.api.core.inout.*
import co.nilin.opex.api.core.inout.auth.TempOtpResponse
import co.nilin.opex.api.core.spi.ProfileProxy
import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.LoggerDelegate
import kotlinx.coroutines.reactive.awaitFirstOrElse
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.awaitBodilessEntity
import org.springframework.web.reactive.function.client.awaitBody
import org.springframework.web.reactive.function.client.body
import org.springframework.web.reactive.function.client.bodyToMono
import reactor.core.publisher.Mono
import java.util.UUID

@Component
class ProfileProxyImpl(@Qualifier("nlbWebClient") private val webClient: WebClient) : ProfileProxy {

    private val logger by LoggerDelegate()

    @Value("\${app.profile.url}")
    private lateinit var baseUrl: String

    override suspend fun getUserOtpSettings(token: String, uuid: String): OtpSettings =
        webClient.get().uri("$baseUrl/admin/profile/{uuid}/otp-settings", uuid)
            .headers { it.setBearerAuth(token) }.retrieve().awaitBody()

    override suspend fun updateUserWithdrawSettings(token: String, uuid: String, request: AdminWithdrawOtpRequest): OtpSettings =
        webClient.put().uri("$baseUrl/admin/profile/{uuid}/otp-settings/withdraw", uuid)
            .headers { it.setBearerAuth(token) }.bodyValue(request).retrieve().awaitBody()

    override suspend fun getWithdrawOtpSettings(token: String): WithdrawOtpSettings =
        webClient.get().uri("$baseUrl/otp-settings").headers { it.setBearerAuth(token) }
            .retrieve().awaitBody()

    override suspend fun requestEnableWithdrawOtp(token: String, request: WithdrawOtpRequest): WithdrawOtpResponse =
        webClient.post().uri("$baseUrl/otp-settings/withdraw/enable/request").headers { it.setBearerAuth(token) }
            .bodyValue(request).retrieve().awaitBody()

    override suspend fun confirmEnableWithdrawOtp(token: String, request: ConfirmWithdrawOtp): OTPVerifyResponse =
        webClient.post().uri("$baseUrl/otp-settings/withdraw/enable/confirm").headers { it.setBearerAuth(token) }
            .bodyValue(request).retrieve().awaitBody()

    override suspend fun requestDisableWithdrawOtp(token: String, request: WithdrawOtpRequest): WithdrawOtpResponse =
        webClient.post().uri("$baseUrl/otp-settings/withdraw/disable/request").headers { it.setBearerAuth(token) }
            .bodyValue(request).retrieve().awaitBody()

    override suspend fun confirmDisableWithdrawOtp(token: String, request: ConfirmWithdrawOtp): OTPVerifyResponse =
        webClient.post().uri("$baseUrl/otp-settings/withdraw/disable/confirm").headers { it.setBearerAuth(token) }
            .bodyValue(request).retrieve().awaitBody()

    override suspend fun getProfiles(
        token: String,
        profileRequest: ProfileRequest,
    ): List<Profile> {
        return webClient.post()
            .uri("$baseUrl/admin/profile")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(profileRequest))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<List<Profile>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get profiles") }
    }

    override suspend fun getProfileAdmin(token: String, uuid: String): Profile {
        return webClient.get()
            .uri("$baseUrl/admin/profile/$uuid")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<Profile>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get profile of $uuid") }
    }

    override suspend fun getProfileHistory(
        token: String,
        uuid: String,
        limit: Int,
        offset: Int
    ): List<ProfileHistory> {
        return webClient.get()
            .uri("$baseUrl/admin/profile/history/$uuid?limit=$limit&offset=$offset")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<List<ProfileHistory>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get profile history of $uuid") }
    }

    override suspend fun getProfileApprovalRequests(
        token: String,
        request: ProfileApprovalRequestFilter
    ): List<ProfileApprovalAdminResponse> {
        return webClient.post()
            .uri("$baseUrl/admin/profile/approval-requests")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<List<ProfileApprovalAdminResponse>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get profile approval requests") }
    }

    override suspend fun getProfileApprovalRequest(
        token: String,
        requestId: Long
    ): ProfileApprovalAdminResponse {
        return webClient.get()
            .uri("$baseUrl/admin/profile/approval-request/$requestId")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<ProfileApprovalAdminResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get profile approval request $requestId") }
    }

    override suspend fun updateProfileApprovalRequest(
        token: String,
        request: UpdateApprovalRequestBody
    ): ProfileApprovalAdminResponse {
        return webClient.put()
            .uri("$baseUrl/admin/profile/approval-request")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<ProfileApprovalAdminResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to update profile approval request ${request.id}") }
    }

    override suspend fun resolveUsers(request: ResolveUsersRequest): Map<String, String?> {
        return try {
            webClient.post()
                .uri("$baseUrl/admin/profile/users/resolve")
                .accept(MediaType.APPLICATION_JSON)
                .body(Mono.just(request))
                .retrieve()
                .onStatus({ t -> t.isError }, { it.createException() })
                .bodyToMono(object : org.springframework.core.ParameterizedTypeReference<Map<String, String?>>() {})
                .awaitFirstOrElse { emptyMap() }
        } catch (t: Throwable) {
            emptyMap()
        }
    }

    override suspend fun addAddressBook(
        token: String,
        request: AddAddressBookItemRequest
    ): AddressBookResponse {
        return webClient.post()
            .uri("$baseUrl/address-book")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<AddressBookResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to add address book") }
    }

    override suspend fun getAllAddressBooks(token: String): List<AddressBookResponse> {
        return webClient.get()
            .uri("$baseUrl/address-book")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<List<AddressBookResponse>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get address books") }
    }

    override suspend fun deleteAddressBook(
        token: String,
        id: Long
    ) {
        webClient.delete()
            .uri("$baseUrl/address-book/$id")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun updateAddressBook(
        token: String,
        id: Long,
        request: AddAddressBookItemRequest
    ): AddressBookResponse {
        return webClient.put()
            .uri("$baseUrl/address-book/$id")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<AddressBookResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to update address book") }
    }

    override suspend fun addBankAccount(
        token: String,
        request: AddBankAccountRequest
    ): BankAccountResponse {
        return webClient.post()
            .uri("$baseUrl/bank-account")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<BankAccountResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to add bank account") }
    }

    override suspend fun getBankAccounts(token: String): List<BankAccountResponse> {
        return webClient.get()
            .uri("$baseUrl/bank-account")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<List<BankAccountResponse>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get bank accounts") }
    }

    override suspend fun deleteBankAccount(token: String, id: Long) {
        webClient.delete()
            .uri("$baseUrl/bank-account/$id")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun getUserBankAccountApprovalRequest(
        token: String,
        bankAccountId: Long
    ): BankAccountApprovalUserResponse {
        return webClient.get()
            .uri("$baseUrl/bank-account/$bankAccountId/approval-request")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<BankAccountApprovalUserResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get bank account approval request of $bankAccountId") }
    }

    override suspend fun getBankAccountsOfUser(token: String, uuid: String): List<BankAccountAdminResponse> {
        return webClient.get()
            .uri("$baseUrl/admin/bank-account/user/$uuid")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<List<BankAccountAdminResponse>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get bank accounts of $uuid") }
    }

    override suspend fun addBankAccountForUser(
        token: String,
        uuid: String,
        request: AddBankAccountAdminRequest
    ): BankAccountAdminResponse {
        return webClient.post()
            .uri("$baseUrl/admin/bank-account/user/$uuid")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<BankAccountAdminResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to add a bank account for $uuid") }
    }

    override suspend fun deleteBankAccountOfUser(token: String, uuid: String, id: Long) {
        webClient.delete()
            .uri("$baseUrl/admin/bank-account/user/$uuid/$id")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }) { response -> response.createException() }
            .awaitBodilessEntity()
    }

    override suspend fun getBankAccountApprovalRequests(
        token: String,
        request: BankAccountApprovalRequestFilter
    ): List<BankAccountApprovalAdminResponse> {
        return webClient.post()
            .uri("$baseUrl/admin/bank-account/approval-requests")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<List<BankAccountApprovalAdminResponse>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get bank account approval requests") }
    }

    override suspend fun getBankAccountApprovalRequest(
        token: String,
        requestId: Long
    ): BankAccountApprovalAdminResponse {
        return webClient.get()
            .uri("$baseUrl/admin/bank-account/approval-request/$requestId")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<BankAccountApprovalAdminResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get bank account approval request $requestId") }
    }

    override suspend fun updateBankAccountApprovalRequest(
        token: String,
        request: UpdateBankAccountApprovalBody
    ): BankAccountApprovalAdminResponse {
        return webClient.put()
            .uri("$baseUrl/admin/bank-account/approval-request")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<BankAccountApprovalAdminResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to update bank account approval request ${request.id}") }
    }

    override suspend fun shahkarInquiry(
        token: String,
        request: ShahkarInquiryRequest
    ): ShahkarInquiryResponse {
        return webClient.post()
            .uri("$baseUrl/admin/inquiry/shahkar")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<ShahkarInquiryResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to run the shahkar inquiry") }
    }

    override suspend fun identitySimilarityInquiry(
        token: String,
        request: IdentitySimilarityInquiryRequest
    ): IdentitySimilarityInquiryResponse {
        return webClient.post()
            .uri("$baseUrl/admin/inquiry/identity-similarity")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<IdentitySimilarityInquiryResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to run the identity similarity inquiry") }
    }

    override suspend fun cardOwnershipInquiry(
        token: String,
        request: CardOwnershipInquiryRequest
    ): VerifyOwnershipInquiryResponse {
        return webClient.post()
            .uri("$baseUrl/admin/inquiry/card-ownership")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<VerifyOwnershipInquiryResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to run the card ownership inquiry") }
    }

    override suspend fun ibanOwnershipInquiry(
        token: String,
        request: IbanOwnershipInquiryRequest
    ): VerifyOwnershipInquiryResponse {
        return webClient.post()
            .uri("$baseUrl/admin/inquiry/iban-ownership")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<VerifyOwnershipInquiryResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to run the iban ownership inquiry") }
    }

    override suspend fun cardInfoInquiry(
        token: String,
        request: CardInfoInquiryRequest
    ): IbanInfoInquiryResponse {
        return webClient.post()
            .uri("$baseUrl/admin/inquiry/card-info")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<IbanInfoInquiryResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to run the card info inquiry") }
    }

    override suspend fun ibanInfoInquiry(
        token: String,
        request: IbanInfoInquiryRequest
    ): IbanInfoInquiryResponse {
        return webClient.post()
            .uri("$baseUrl/admin/inquiry/iban-info")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<IbanInfoInquiryResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to run the iban info inquiry") }
    }

    override suspend fun getProfile(token: String): Profile {
        return webClient.get()
            .uri("$baseUrl/personal-data")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<Profile>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get profile") }
    }

    override suspend fun completeProfile(
        token: String,
        request: CompleteProfileRequest
    ): Profile? {
        return webClient.put()
            .uri("$baseUrl/completion")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<Profile>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to complete profile") }
    }

    override suspend fun requestContactUpdate(
        token: String,
        request: ContactUpdateRequest
    ): TempOtpResponse {
        return webClient.post()
            .uri("$baseUrl/contact/update/otp-request")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<TempOtpResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to request contact update") }
    }

    override suspend fun confirmContactUpdate(
        token: String,
        request: ContactUpdateConfirmRequest
    ) {
        webClient.post()
            .uri("$baseUrl/contact/update/otp-verification")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .bodyValue(request)
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun getUserProfileApprovalRequest(token: String): ProfileApprovalRequestUser {
        return webClient.get()
            .uri("$baseUrl/approval-request")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<ProfileApprovalRequestUser>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get profile approval request") }
    }


    override suspend fun ensureNaturalAccountAvailable(token: String, request: NaturalAccountAvailabilityRequest) {
        webClient.post()
            .uri("$baseUrl/admin/profile/natural-account/availability")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ it.isError }) { response -> response.createException() }
            .awaitBodilessEntity()
    }

    override suspend fun registerNaturalAccount(token: String, request: RegisterNaturalAccountRequest): Profile {
        return webClient.post()
            .uri("$baseUrl/admin/profile/natural-account")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<Profile>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to register natural account") }
    }

    override suspend fun approveNaturalAccount(
        token: String,
        uuid: String,
        request: ApproveNaturalAccountRequest
    ): Profile {
        return webClient.post()
            .uri("$baseUrl/admin/profile/natural-account/$uuid/approve")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<Profile>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to approve natural account $uuid") }
    }

    override suspend fun getCompany(token: String): CompanyResponse {
        return webClient.get()
            .uri("$baseUrl/company")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<CompanyResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get company") }
    }

    override suspend fun ensureLegalAccountAvailable(token: String, request: LegalAccountAvailabilityRequest) {
        webClient.post()
            .uri("$baseUrl/admin/company/legal-account/availability")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ it.isError }) { response -> response.createException() }
            .awaitBodilessEntity()
    }

    override suspend fun registerLegalAccount(
        token: String,
        request: RegisterLegalAccountRequest
    ): CompanyAdminResponse {
        return webClient.post()
            .uri("$baseUrl/admin/company/legal-account")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<CompanyAdminResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to register legal account") }
    }

    override suspend fun getCompanyByNationalId(token: String, nationalId: String): CompanyAdminResponse {
        return webClient.get()
            .uri("$baseUrl/admin/company/national-id/$nationalId")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<CompanyAdminResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get company $nationalId") }
    }

    override suspend fun getCompanyAdmin(token: String, uuid: String): CompanyAdminResponse {
        return webClient.get()
            .uri("$baseUrl/admin/company/$uuid")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<CompanyAdminResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get company of $uuid") }
    }

    override suspend fun getCompanyByUuid(token: String, companyUuid: UUID): CompanyAdminResponse {
        return webClient.get()
            .uri("$baseUrl/admin/company/uuid/$companyUuid")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<CompanyAdminResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get company $companyUuid") }
    }

    override suspend fun updateCompany(
        token: String,
        companyUuid: UUID,
        request: UpdateCompanyRequest
    ): CompanyAdminResponse {
        return webClient.put()
            .uri("$baseUrl/admin/company/$companyUuid")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<CompanyAdminResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to update company $companyUuid") }
    }

    override suspend fun searchCompanies(
        token: String,
        filter: CompanySearchFilter
    ): List<CompanyAdminResponse> {
        return webClient.post()
            .uri("$baseUrl/admin/company/search")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(filter))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<List<CompanyAdminResponse>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to search companies") }
    }

    override suspend fun getMyActionLimitUsage(token: String): List<ActionLimitUsageResponse> =
        webClient.get().uri("$baseUrl/action-limits")
            .headers { it.setBearerAuth(token) }.retrieve().awaitBody()

    override suspend fun getLimitActions(token: String): List<LimitAction> =
        webClient.get().uri("$baseUrl/admin/action-limits/actions")
            .headers { it.setBearerAuth(token) }.retrieve().awaitBody()

    override suspend fun getUserActionLimits(token: String, userId: String): List<ActionLimitResponse> =
        webClient.get().uri("$baseUrl/admin/action-limits/user/{userId}", userId)
            .headers { it.setBearerAuth(token) }.retrieve().awaitBody()

    override suspend fun getUserActionLimitUsage(token: String, userId: String): List<ActionLimitUsageResponse> =
        webClient.get().uri("$baseUrl/admin/action-limits/user/{userId}/usage", userId)
            .headers { it.setBearerAuth(token) }.retrieve().awaitBody()

    override suspend fun getUserActionLimitHistory(token: String, userId: String, offset: Int, size: Int): List<ActionLimitResponse> =
        webClient.get().uri("$baseUrl/admin/action-limits/user/{userId}/history?offset={offset}&size={size}", userId, offset, size)
            .headers { it.setBearerAuth(token) }.retrieve().awaitBody()

    override suspend fun createActionLimit(token: String, userId: String, request: ActionLimitRequest): ActionLimitResponse =
        webClient.post().uri("$baseUrl/admin/action-limits/user/{userId}", userId)
            .headers { it.setBearerAuth(token) }.bodyValue(request).retrieve().awaitBody()

    override suspend fun updateActionLimit(
        token: String,
        userId: String,
        id: Long,
        request: ActionLimitRequest
    ): ActionLimitResponse =
        webClient.put().uri("$baseUrl/admin/action-limits/user/{userId}/{id}", userId, id)
            .headers { it.setBearerAuth(token) }.bodyValue(request).retrieve().awaitBody()

    override suspend fun updateActionLimitStatus(token: String, id: Long, request: UpdateActionLimitStatusRequest): ActionLimitResponse =
        webClient.patch().uri("$baseUrl/admin/action-limits/{id}/status", id)
            .headers { it.setBearerAuth(token) }.bodyValue(request).retrieve().awaitBody()

    override suspend fun resetActionLimitUsage(token: String, userId: String, request: ResetActionLimitUsageRequest) {
        webClient.post().uri("$baseUrl/admin/action-limits/user/{userId}/usage/reset", userId)
            .headers { it.setBearerAuth(token) }.bodyValue(request).retrieve().awaitBodilessEntity()
    }

    override suspend fun getWithdrawLimitConfigs(token: String?): List<WithdrawLimitConfig> =
        webClient.get().uri("$baseUrl/internal/action-limits/withdraw/defaults")
            .headers { if (token != null) it.setBearerAuth(token) }.retrieve().awaitBody()

    override suspend fun getDepositLimitConfigs(token: String?): List<DepositLimitConfig> =
        webClient.get().uri("$baseUrl/internal/action-limits/deposit/defaults")
            .headers { if (token != null) it.setBearerAuth(token) }.retrieve().awaitBody()
}

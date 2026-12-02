package co.nilin.opex.profile.core.spi

import co.nilin.opex.profile.core.data.kyc.KycLevel
import co.nilin.opex.profile.core.data.profile.*
import reactor.core.publisher.Mono

interface ProfilePersister {

    suspend fun completeProfile(
        id: String,
        data: CompleteProfileRequest,
        mobileIdentityMatch: Boolean?,
        personalIdentityMatch: Boolean?
    ): Mono<Profile>

    suspend fun createProfile(data: Profile): Mono<Profile>
    suspend fun getProfile(userId: String): Profile
    suspend fun getAllProfile(profileRequest: ProfileRequest): List<Profile>
    suspend fun resolveUsers(uuids: List<String>): Map<String, String?>
    suspend fun getHistory(userId: String, offset: Int, limit: Int): List<ProfileHistory>
    suspend fun updateUserLevelAndStatus(userId: String, userLevel: KycLevel, retry: Boolean)
    suspend fun validateEmailForUpdate(userId: String, email: String)
    suspend fun validateMobileForUpdate(userId: String, mobile: String)
    suspend fun updateMobile(userId: String, mobile: String)
    suspend fun updateEmail(userId: String, email: String)
    suspend fun updateStatus(userId: String, status: ProfileStatus, applicator: String?): Profile
    suspend fun ensureNaturalAccountAvailable(availability: NaturalAccountAvailability)
    suspend fun registerNaturalAccount(registration: NaturalAccountRegistration, applicator: String): Profile
    suspend fun approveNaturalAccount(
        userId: String,
        approval: NaturalAccountApproval,
        applicator: String
    ): Profile
}


package co.nilin.opex.profile.ports.postgres.imp

import co.nilin.opex.common.OpexError
import co.nilin.opex.profile.core.data.kyc.KycLevel
import co.nilin.opex.profile.core.data.kyc.KycLevelDetail
import co.nilin.opex.profile.core.data.kyc.ManualUpdateRequest
import co.nilin.opex.profile.core.data.limitation.ActionType
import co.nilin.opex.profile.core.data.limitation.LimitationReason
import co.nilin.opex.profile.core.data.limitation.LimitationUpdateType
import co.nilin.opex.profile.core.data.limitation.UpdateLimitationRequest
import co.nilin.opex.profile.core.data.profile.*
import co.nilin.opex.profile.core.spi.ProfilePersister
import co.nilin.opex.profile.core.utils.compare
import co.nilin.opex.profile.core.utils.convert
import co.nilin.opex.profile.ports.kyc.imp.KycProxyImp
import co.nilin.opex.profile.ports.postgres.dao.ProfileHistoryRepository
import co.nilin.opex.profile.ports.postgres.dao.ProfileRepository
import co.nilin.opex.profile.ports.postgres.model.entity.ProfileModel
import co.nilin.opex.profile.ports.postgres.utils.RegexPatterns
import co.nilin.opex.profile.ports.postgres.utils.asLocalDateTime
import co.nilin.opex.profile.ports.postgres.utils.toProfileModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.reactive.awaitFirstOrNull
import kotlinx.coroutines.reactive.awaitSingle
import org.slf4j.LoggerFactory
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import reactor.core.publisher.Mono
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@Service
class ProfileManagementImp(
    private var profileRepository: ProfileRepository,
    private var profileHistoryRepository: ProfileHistoryRepository,
    private var limitationManagementImp: LimitationManagementImp,
    private var kycProxyImp: KycProxyImp,
) : ProfilePersister {
    private val logger = LoggerFactory.getLogger(ProfileManagementImp::class.java)


    override suspend fun completeProfile(
        id: String,
        data: CompleteProfileRequest,
        mobileIdentityMatch: Boolean?,
        personalIdentityMatch: Boolean?
    ): Mono<Profile> {
        val existingProfile = profileRepository.findByUserId(id)?.awaitFirstOrNull()
            ?: throw OpexError.ProfileNotfound.exception()

        val latestProfileByIdentifier = profileRepository.findLatestByIdentifier(data.identifier).awaitFirstOrNull()
        if (latestProfileByIdentifier != null && (latestProfileByIdentifier.status !=
                    ProfileStatus.PROFILE_COMPLETED && latestProfileByIdentifier.status !=
                    ProfileStatus.ADMIN_REJECTED) && latestProfileByIdentifier.userId != id
        ) throw OpexError.InvalidProfileData.exception()

        val newProfileModel = data.toProfileModel(
            existing = existingProfile,
            mobileMatch = mobileIdentityMatch,
            personalMatch = personalIdentityMatch
        )

        return profileRepository.save(newProfileModel).map {
            it.convert(Profile::class.java)
        }
    }

    override suspend fun createProfile(data: Profile): Mono<Profile> {
        if (data.email.isNullOrBlank() && data.mobile.isNullOrBlank()) {
            throw OpexError.BadRequest.exception("email and mobile is null or empty")
        }
        profileRepository.findByUserIdOrEmailOrMobile(data.userId!!, data.email, data.mobile)?.awaitFirstOrNull()?.let {
            throw OpexError.UserIdAlreadyExists.exception()
        }
        val profile: ProfileModel = data.convert(ProfileModel::class.java)
        val saved = profileRepository.save(profile)
            .awaitFirstOrNull() ?: throw OpexError.BadRequest.exception("Failed to save profile")
        return Mono.just(saved.convert(Profile::class.java))
    }

    override suspend fun getProfile(userId: String): Profile {
        return profileRepository.findByUserId(userId)
            .awaitFirstOrNull()
            ?.convert(Profile::class.java)
            ?: throw OpexError.ProfileNotfound.exception()
    }

    override suspend fun getAllProfile(profileRequest: ProfileRequest): List<Profile> {
        val createDateFrom = profileRequest.createDateFrom?.let {
            LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault())
        }
        val createDateTo = profileRequest.createDateTo?.let {
            LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault())
        }

        val profiles = if (profileRequest.ascendingByTime) {
            profileRepository.findByCriteriaAsc(
                userId = profileRequest.userId,
                firstName = profileRequest.firstName,
                lastName = profileRequest.lastName,
                mobile = profileRequest.mobile,
                email = profileRequest.email,
                identifier = profileRequest.identifier,
                nationality = profileRequest.nationality,
                gender = profileRequest.gender,
                status = profileRequest.status,
                kycLevel = profileRequest.kycLevel,
                personType = profileRequest.personType,
                companyName = profileRequest.companyName,
                createDateFrom = createDateFrom,
                createDateTo = createDateTo,
                limit = profileRequest.limit,
                offset = profileRequest.offset
            )
        } else {
            profileRepository.findByCriteriaDesc(
                userId = profileRequest.userId,
                firstName = profileRequest.firstName,
                lastName = profileRequest.lastName,
                mobile = profileRequest.mobile,
                email = profileRequest.email,
                identifier = profileRequest.identifier,
                nationality = profileRequest.nationality,
                gender = profileRequest.gender,
                status = profileRequest.status,
                kycLevel = profileRequest.kycLevel,
                personType = profileRequest.personType,
                companyName = profileRequest.companyName,
                createDateFrom = createDateFrom,
                createDateTo = createDateTo,
                limit = profileRequest.limit,
                offset = profileRequest.offset
            )
        }
        return profiles
            .map { it.convert(Profile::class.java) }
            .collectList()
            .awaitSingle()
    }

    override suspend fun resolveUsers(uuids: List<String>): Map<String, String?> {

        return profileRepository.findFullNameByUuid(uuids).collectMap(
            { it.uuid },
            { it.fullName }
        ).awaitSingle()

    }

    override suspend fun getHistory(userId: String, offset: Int, limit: Int): List<ProfileHistory> {
        val resp: MutableList<ProfileHistory> = ArrayList()

        profileRepository.findByUserId(userId)?.awaitFirstOrNull() ?: throw OpexError.UserNotFound.exception()
        profileHistoryRepository.findByUserId(
            userId,
            PageRequest.of(offset, limit, Sort.by(Sort.Direction.DESC, "changeRequestDate"))
        )
            .map { p ->
                p.convert(ProfileHistory::class.java)
            }
            .toList()
            .windowed(2, 1, true)
            .forEach { window: List<ProfileHistory> ->
                val new = window.first()
                val past = window.last()
                if (past.userId?.isNotBlank() == true) {
                    new.updatedItem = new.compare(past)
                    resp.add(new)
                } else
                    resp.add(past)
            }

        return resp.toList()
    }

    override suspend fun updateUserLevelAndStatus(userId: String, userLevel: KycLevel, retry: Boolean) {
        profileRepository.findByUserId(userId).awaitFirstOrNull()?.let { profileModel ->
            profileModel.kycLevel = userLevel
            profileRepository.updateKycLevelByUserId(userId, userLevel.name).awaitFirstOrNull()
        } ?: run {
            if (retry) {
                delay(50)
                updateUserLevelAndStatus(userId, userLevel, false)
            } else
                throw OpexError.UserNotFound.exception()
        }
    }

    override suspend fun validateEmailForUpdate(userId: String, email: String) {
        validateEmailFormat(email)

        val profile = profileRepository.findByUserId(userId)?.awaitFirstOrNull()
            ?: throw OpexError.ProfileNotfound.exception()

        if (!profile.email.isNullOrEmpty())
            throw OpexError.EmailAlreadySet.exception()
    }

    override suspend fun validateMobileForUpdate(userId: String, mobile: String) {
//        validateMobileFormat(mobile)

        val profile = profileRepository.findByUserId(userId)?.awaitFirstOrNull()
            ?: throw OpexError.ProfileNotfound.exception()

        if (!profile.mobile.isNullOrEmpty())
            throw OpexError.MobileAlreadySet.exception()
    }

    override suspend fun updateMobile(userId: String, mobile: String) {
        if (profileRepository.findByMobile(mobile)?.awaitFirstOrNull() != null)
            throw OpexError.MobileAlreadyExists.exception()
        val profile = profileRepository.findByUserId(userId)?.awaitFirstOrNull()
            ?: throw OpexError.ProfileNotfound.exception()
        profile.mobile = mobile
        profile.status = ProfileStatus.CONTACT_INFO_COMPLETED
        profileRepository.save(profile).awaitFirstOrNull()
    }

    override suspend fun updateEmail(userId: String, email: String) {
        if (profileRepository.findByEmail(email)?.awaitFirstOrNull() != null)
            throw OpexError.EmailAlreadyExists.exception()
        val profile = profileRepository.findByUserId(userId)?.awaitFirstOrNull()
            ?: throw OpexError.ProfileNotfound.exception()
        profile.email = email
        profile.status = ProfileStatus.CONTACT_INFO_COMPLETED
        profileRepository.save(profile).awaitFirstOrNull()
    }

    override suspend fun updateStatus(
        userId: String,
        status: ProfileStatus,
        applicator: String?
    ): Profile {
        val profile = profileRepository.findByUserId(userId)?.awaitFirstOrNull()
            ?: throw OpexError.ProfileNotfound.exception()
        profile.status = status
        applicator?.let {
            profile.applicator = it
            profile.lastUpdateDate = LocalDateTime.now()
        }
        val saved = profileRepository.save(profile).awaitSingle()
        return saved.convert(Profile::class.java)
    }

    fun isMajorChanges(oldData: ProfileModel, newData: UpdateProfileRequest): Boolean {
        return !oldData.firstName.equals(newData.firstName) || !oldData.lastName.equals(newData.lastName)
    }

    fun isContactChanges(oldData: ProfileModel, newData: UpdateProfileRequest): Boolean {
        // return oldData.email != newData.email ||
        return !oldData.mobile.equals(newData.mobile)
    }

    suspend fun applyMajorChangesRequirements(oldData: ProfileModel, newData: UpdateProfileRequest): KycLevel? {
        //todo
        //read from panel
        val newKycLevel = KycLevel.LEVEL_1

        updateKycLevel(userId = oldData.userId!!, kycLevel = newKycLevel, LimitationReason.MajorProfileChange.name)
        limitationManagementImp.updateLimitation(
            UpdateLimitationRequest(
                oldData.userId, arrayOf(

                    ActionType.CashOut, ActionType.Withdraw
                ).asList(), null, LimitationUpdateType.Revoke, null, null, LimitationReason.MajorProfileChange
            )
        )

        return newKycLevel
    }

    suspend fun applyContactChangesRequirements(oldData: ProfileModel, newData: UpdateProfileRequest): KycLevel? {
        //todo
        //read from panel
        val newKycLevel = KycLevel.LEVEL_1

        updateKycLevel(userId = oldData.userId!!, kycLevel = newKycLevel, LimitationReason.MajorProfileChange.name)
        limitationManagementImp.updateLimitation(
            UpdateLimitationRequest(
                oldData.userId, arrayOf(

                    ActionType.Withdraw
                ).asList(), null, LimitationUpdateType.Revoke, null, null, LimitationReason.ContactProfileChange
            )
        )
        return newKycLevel
    }

    suspend fun updateKycLevel(userId: String, kycLevel: KycLevel, reason: String?) {
        val kycLevelDetail =
            if (kycLevel == KycLevel.LEVEL_1) KycLevelDetail.ManualUpdateLevel1 else KycLevelDetail.ManualUpdateLevel3
        kycProxyImp.updateKycLevel(ManualUpdateRequest(kycLevelDetail).apply {
            this.userId = userId
            this.description = reason
        })
    }

    private fun validateEmailFormat(email: String) {
        if (!RegexPatterns.EMAIL.matches(email)) throw OpexError.InvalidEmail.exception()
    }

    private fun validateMobileFormat(mobile: String) {
        if (!RegexPatterns.MOBILE.matches(mobile)) throw OpexError.InvalidMobile.exception()
    }

    override suspend fun ensureNaturalAccountAvailable(availability: NaturalAccountAvailability) {
        profileRepository.findLatestByIdentifier(availability.nationalCode).awaitFirstOrNull()?.let {
            throw OpexError.NationalCodeAlreadyExists.exception()
        }
        availability.email?.let { email ->
            profileRepository.findByEmail(email)?.awaitFirstOrNull()?.let {
                throw OpexError.EmailAlreadyExists.exception()
            }
        }
        availability.mobile?.let { mobile ->
            profileRepository.findByMobile(mobile)?.awaitFirstOrNull()?.let {
                throw OpexError.MobileAlreadyExists.exception()
            }
        }
    }


    override suspend fun registerNaturalAccount(registration: NaturalAccountRegistration, applicator: String): Profile {
        profileRepository.upsertNaturalAccount(
            userId = registration.uuid,
            email = registration.email,
            mobile = registration.mobile,
            firstName = registration.firstName,
            lastName = registration.lastName,
            identifier = registration.nationalCode,
            nationality = registration.nationality.name,
            gender = registration.gender.name,
            birthDate = registration.birthDate.asLocalDateTime(),
            address = registration.address,
            telephone = registration.telephone,
            postalCode = registration.postalCode,
            personType = PersonType.NATURAL.name,
            kycLevel = KycLevel.LEVEL_1.name,
            status = registration.initialStatus().name,
            applicator = applicator,
        ).awaitFirstOrNull()

        return getProfile(registration.uuid)
    }

    private fun NaturalAccountRegistration.initialStatus(): ProfileStatus =
        if (email == null || mobile == null) ProfileStatus.CREATED else ProfileStatus.PROFILE_COMPLETED

    override suspend fun approveNaturalAccount(
        userId: String,
        approval: NaturalAccountApproval,
        applicator: String
    ): Profile {
        val profile = profileRepository.findByUserId(userId).awaitFirstOrNull()
            ?: throw OpexError.ProfileNotfound.exception()
        if (profile.personType != PersonType.NATURAL) throw OpexError.NotANaturalProfile.exception()
        if (profile.status == ProfileStatus.ADMIN_APPROVED) throw OpexError.ProfileAlreadyApproved.exception()

        profile.status = ProfileStatus.ADMIN_APPROVED
        approval.mobileIdentityMatch?.let { profile.mobileIdentityMatch = it }
        approval.personalIdentityMatch?.let { profile.personalIdentityMatch = it }
        profile.applicator = applicator
        profile.lastUpdateDate = LocalDateTime.now()

        profileRepository.save(profile).awaitSingle()
        return getProfile(profile.userId)
    }
}

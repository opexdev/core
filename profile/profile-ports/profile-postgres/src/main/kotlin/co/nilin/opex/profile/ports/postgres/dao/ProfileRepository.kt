package co.nilin.opex.profile.ports.postgres.dao

import co.nilin.opex.profile.core.data.kyc.KycLevel
import co.nilin.opex.profile.core.data.profile.Gender
import co.nilin.opex.profile.core.data.profile.NationalityType
import co.nilin.opex.profile.core.data.profile.PersonType
import co.nilin.opex.profile.core.data.profile.ProfileStatus
import co.nilin.opex.profile.ports.postgres.ProfileFullNameProjection
import co.nilin.opex.profile.ports.postgres.model.entity.ProfileModel
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.time.LocalDateTime

@Repository
interface ProfileRepository : ReactiveCrudRepository<ProfileModel, Long> {

    fun findByUserId(userId: String): Mono<ProfileModel>

    @Query("select * from profile where identifier = :identifier order by last_update_date desc limit 1")
    fun findLatestByIdentifier(identifier: String ): Mono<ProfileModel>

    @Query("select p.user_id AS uuid, CONCAT (p.first_name, ' ', p.last_name) AS full_name  from profile p where p.user_id in (:uuids)")
    fun findFullNameByUuid(uuids: List<String>): Flux<ProfileFullNameProjection>

    @Query(
        """
    SELECT * 
    FROM profile p 
    WHERE (:userId IS NULL OR p.user_id = :userId)
      AND (:firstName IS NULL OR p.first_name ILIKE CONCAT('%', :firstName, '%'))
      AND (:lastName IS NULL OR p.last_name ILIKE CONCAT('%', :lastName, '%'))
      AND (:mobile IS NULL OR p.mobile ILIKE CONCAT('%', :mobile, '%'))
      AND (:email IS NULL OR p.email ILIKE CONCAT('%', :email, '%'))
      AND (:identifier IS NULL OR p.identifier = :identifier)
      AND (:nationality IS NULL OR p.nationality = :nationality)
      AND (:gender IS NULL OR p.gender = :gender)
      AND (:status IS NULL OR p.status = :status)
      AND (:kycLevel IS NULL OR p.kyc_level = :kycLevel)
      AND (:personType IS NULL OR p.person_type = :personType)
      AND (:companyName IS NULL OR EXISTS (
          SELECT 1
          FROM company_representative cr
                   JOIN company c ON c.id = cr.company_id
          WHERE cr.uuid = p.user_id
            AND c.name ILIKE CONCAT('%', :companyName, '%')
      ))
      AND (:createDateFrom IS NULL OR p.create_date >= :createDateFrom)
      AND (:createDateTo IS NULL OR p.create_date <= :createDateTo)
    ORDER BY p.create_date DESC
    LIMIT :limit OFFSET :offset
    """
    )
    fun findByCriteriaDesc(
        userId: String?,
        firstName: String?,
        lastName: String?,
        mobile: String?,
        email: String?,
        identifier: String?,
        nationality: NationalityType?,
        gender: Gender?,
        status: ProfileStatus?,
        kycLevel: KycLevel?,
        personType: PersonType?,
        companyName: String?,
        createDateFrom: LocalDateTime?,
        createDateTo: LocalDateTime?,
        limit: Int,
        offset: Int
    ): Flux<ProfileModel>

    @Query(
        """
    SELECT * 
    FROM profile p 
    WHERE (:userId IS NULL OR p.user_id = :userId)
      AND (:firstName IS NULL OR p.first_name ILIKE CONCAT('%', :firstName, '%'))
      AND (:lastName IS NULL OR p.last_name ILIKE CONCAT('%', :lastName, '%'))
      AND (:mobile IS NULL OR p.mobile ILIKE CONCAT('%', :mobile, '%'))
      AND (:email IS NULL OR p.email ILIKE CONCAT('%', :email, '%'))
      AND (:identifier IS NULL OR p.identifier = :identifier)
      AND (:nationality IS NULL OR p.nationality = :nationality)
      AND (:gender IS NULL OR p.gender = :gender)
      AND (:status IS NULL OR p.status = :status)
      AND (:kycLevel IS NULL OR p.kyc_level = :kycLevel)
      AND (:personType IS NULL OR p.person_type = :personType)
      AND (:companyName IS NULL OR EXISTS (
          SELECT 1
          FROM company_representative cr
                   JOIN company c ON c.id = cr.company_id
          WHERE cr.uuid = p.user_id
            AND c.name ILIKE CONCAT('%', :companyName, '%')
      ))
      AND (:createDateFrom IS NULL OR p.create_date >= :createDateFrom)
      AND (:createDateTo IS NULL OR p.create_date <= :createDateTo)
    ORDER BY p.create_date
    LIMIT :limit OFFSET :offset
    """
    )
    fun findByCriteriaAsc(
        userId: String?,
        firstName: String?,
        lastName: String?,
        mobile: String?,
        email: String?,
        identifier: String?,
        nationality: NationalityType?,
        gender: Gender?,
        status: ProfileStatus?,
        kycLevel: KycLevel?,
        personType: PersonType?,
        companyName: String?,
        createDateFrom: LocalDateTime?,
        createDateTo: LocalDateTime?,
        limit: Int,
        offset: Int
    ): Flux<ProfileModel>

    @Query(
        """
        SELECT * FROM profile
        WHERE user_id = :userId
        OR ( :mobile IS NOT NULL AND mobile = :mobile )
        OR ( :email IS NOT NULL AND lower(email) = lower(:email) )
    """
    )
    fun findByUserIdOrEmailOrMobile(userId: String, email: String?, mobile: String?): Mono<ProfileModel>?

    fun findByMobile(mobile: String?): Mono<ProfileModel>?

    fun findByEmail(email: String?): Mono<ProfileModel>?

    @Query("UPDATE profile SET kyc_level = :level WHERE user_id = :userId")
    fun updateKycLevelByUserId(userId: String, level: String): Mono<Void>

    @Query(
        """
        INSERT INTO profile (user_id, email, mobile, first_name, last_name, identifier,
                             person_type, kyc_level, status, create_date, last_update_date, applicator)
        VALUES (:userId, :email, :mobile, :firstName, :lastName, :identifier,
                :personType, :kycLevel, :status, now(), now(), :applicator)
        ON CONFLICT (user_id) DO UPDATE
            SET email            = EXCLUDED.email,
                mobile           = EXCLUDED.mobile,
                first_name       = EXCLUDED.first_name,
                last_name        = EXCLUDED.last_name,
                identifier       = EXCLUDED.identifier,
                person_type      = EXCLUDED.person_type,
                kyc_level        = EXCLUDED.kyc_level,
                status           = EXCLUDED.status,
                applicator       = EXCLUDED.applicator,
                last_update_date = now()
            WHERE profile.identifier IS NULL
              AND profile.status = 'CREATED'
              AND profile.person_type = EXCLUDED.person_type
    """
    )
    fun upsertLegalRepresentative(
        userId: String,
        email: String?,
        mobile: String?,
        firstName: String,
        lastName: String,
        identifier: String,
        personType: String,
        kycLevel: String,
        status: String,
        applicator: String,
    ): Mono<Void>


    @Query(
        """
        INSERT INTO profile (user_id, email, mobile, first_name, last_name, identifier, nationality, gender,
                             birth_date, address, telephone, postal_code, person_type, kyc_level, status,
                             create_date, last_update_date, applicator)
        VALUES (:userId, :email, :mobile, :firstName, :lastName, :identifier, :nationality, :gender,
                :birthDate, :address, :telephone, :postalCode, :personType, :kycLevel, :status,
                now(), now(), :applicator)
        ON CONFLICT (user_id) DO UPDATE
            SET email            = EXCLUDED.email,
                mobile           = EXCLUDED.mobile,
                first_name       = EXCLUDED.first_name,
                last_name        = EXCLUDED.last_name,
                identifier       = EXCLUDED.identifier,
                nationality      = EXCLUDED.nationality,
                gender           = EXCLUDED.gender,
                birth_date       = EXCLUDED.birth_date,
                address          = EXCLUDED.address,
                telephone        = EXCLUDED.telephone,
                postal_code      = EXCLUDED.postal_code,
                person_type      = EXCLUDED.person_type,
                kyc_level        = EXCLUDED.kyc_level,
                status           = EXCLUDED.status,
                applicator       = EXCLUDED.applicator,
                last_update_date = now()
            WHERE profile.identifier IS NULL
              AND profile.status = 'CREATED'
              AND profile.person_type = EXCLUDED.person_type
    """
    )
    fun upsertNaturalAccount(
        userId: String,
        email: String?,
        mobile: String?,
        firstName: String,
        lastName: String,
        identifier: String,
        nationality: String,
        gender: String,
        birthDate: LocalDateTime,
        address: String?,
        telephone: String?,
        postalCode: String?,
        personType: String,
        kycLevel: String,
        status: String,
        applicator: String,
    ): Mono<Void>

}

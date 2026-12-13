package co.nilin.opex.profile.ports.postgres.dao

import co.nilin.opex.profile.ports.postgres.model.entity.OtpSettingsModel
import org.springframework.data.r2dbc.repository.Modifying
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

@Repository
interface OtpSettingsRepository : ReactiveCrudRepository<OtpSettingsModel, Long> {
    fun findByUserIdAndAction(userId: String, action: String): Mono<OtpSettingsModel>
    fun findAllByUserId(userId: String): Flux<OtpSettingsModel>

    @Modifying
    @Query("""
        INSERT INTO user_otp_settings (user_id, action, methods)
        VALUES (:userId, 'LOGIN', :login), (:userId, 'WITHDRAW', CASE WHEN :legacy THEN '{SMS,EMAIL}'::text[] ELSE '{}'::text[] END)
        ON CONFLICT (user_id, action) DO NOTHING
    """)
    fun initialize(userId: String, login: Array<String>, legacy: Boolean): Mono<Int>

    @Modifying
    @Query("""
        UPDATE user_otp_settings SET methods = :methods, updated_at = now()
        WHERE user_id = :userId AND action = 'WITHDRAW' AND methods = '{}'
    """)
    fun initializeWithdrawMethods(userId: String, methods: Array<String>): Mono<Int>

    @Modifying
    @Query("""
        UPDATE user_otp_settings SET methods = :methods, version = version + 1, updated_at = now()
        WHERE user_id = :userId AND action = 'WITHDRAW' AND version = :version
    """)
    fun updateWithdraw(userId: String, methods: Array<String>, version: Long): Mono<Int>

    @Modifying
    @Query("""
        UPDATE user_otp_settings SET methods = :login, version = version + 1, updated_at = now()
        WHERE user_id = :userId AND action = 'LOGIN' AND version = :version
    """)
    fun updateLogin(userId: String, login: Array<String>, version: Long): Mono<Int>

    @Query("SELECT version FROM user_otp_settings WHERE user_id = :userId AND action = 'WITHDRAW' FOR UPDATE")
    fun lockWithdrawVersion(userId: String): Mono<Long>
}

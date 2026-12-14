package co.nilin.opex.otp.app.repository

import co.nilin.opex.otp.app.model.TOTP
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.kotlin.CoroutineCrudRepository
import org.springframework.stereotype.Repository

@Repository
interface TOTPRepository : CoroutineCrudRepository<TOTP, Long> {

    @Query("""UPDATE totp SET last_used_step = :step
        WHERE id = :id AND is_activated AND is_enabled AND (last_used_step IS NULL OR last_used_step < :step)
        RETURNING id""")
    suspend fun consumeStep(id: Long, step: Long): Long?

    suspend fun findByUserId(userId: String): TOTP?

    @Query("""UPDATE totp SET is_activated = true, last_used_step = :step
        WHERE id = :id AND NOT is_activated AND is_enabled RETURNING id""")
    suspend fun markActivated(id: Long, step: Long): Long?
}
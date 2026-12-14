package co.nilin.opex.otp.app.repository

import co.nilin.opex.otp.app.model.OTP
import co.nilin.opex.otp.app.model.OTPType
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.kotlin.CoroutineCrudRepository
import org.springframework.stereotype.Repository

@Repository
interface OTPRepository : CoroutineCrudRepository<OTP, Long> {

    suspend fun findByTracingCode(traceCode: String): OTP?

    @Query("""SELECT * FROM otp WHERE type = 'COMPOSITE' AND is_active
        AND (user_id = :userId OR receiver = :receiver) ORDER BY expires_at DESC LIMIT 1""")
    suspend fun findActiveComposite(userId: String, receiver: String? = null): OTP?

    @Query("""SELECT * FROM otp WHERE user_id = :userId AND type = :type AND is_active
        AND action = :action AND receiver = :receiver ORDER BY id DESC LIMIT 1""")
    suspend fun findScoped(userId: String, type: OTPType, action: String, receiver: String): OTP?

    @Query("""SELECT * FROM otp WHERE user_id = :userId AND type = :type AND receiver = :receiver
        AND is_active AND starts_with(action, 'WITHDRAW_SETTINGS:') ORDER BY expires_at DESC LIMIT 1""")
    suspend fun findActiveWithdrawSettingsOtp(userId: String, type: OTPType, receiver: String): OTP?

    @Query("update otp set is_active = false where id = :id")
    suspend fun markInactive(id: Long)

    @Query("""UPDATE otp SET is_verified = true, is_active = false, verify_time = current_timestamp
        WHERE id = :id AND is_active AND expires_at > current_timestamp RETURNING id""")
    suspend fun markVerified(id: Long): Long?

}
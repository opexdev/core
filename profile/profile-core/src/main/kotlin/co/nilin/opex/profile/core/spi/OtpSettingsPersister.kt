package co.nilin.opex.profile.core.spi

import co.nilin.opex.profile.core.data.otp.*
import java.util.UUID

interface OtpSettingsPersister {
    suspend fun findLogin(userId: String): LoginOtpSettings?
    suspend fun find(userId: String): OtpSettings?
    suspend fun initialize(userId: String, login: LoginOtp, legacy: Boolean): Boolean
    suspend fun initializeWithdrawMethods(userId: String, methods: Set<OtpMethod>)
    suspend fun updateWithdraw(userId: String, methods: Set<OtpMethod>, version: Long): Boolean
    suspend fun updateLogin(userId: String, login: LoginOtp, version: Long): Boolean
    suspend fun savePendingWithdrawChange(userId: String, id: UUID, methods: Set<OtpMethod>, version: Long): Boolean
    suspend fun findPendingWithdrawChangeId(userId: String, methods: Set<OtpMethod>, version: Long): UUID?
    suspend fun applyPendingWithdrawChange(userId: String, id: UUID, version: Long): Boolean
}

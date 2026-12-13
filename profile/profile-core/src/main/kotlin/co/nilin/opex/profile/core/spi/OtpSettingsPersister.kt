package co.nilin.opex.profile.core.spi

import co.nilin.opex.profile.core.data.otp.*

interface OtpSettingsPersister {
    suspend fun findLogin(userId: String): LoginOtpSettings?
    suspend fun find(userId: String): OtpSettings?
    suspend fun initialize(userId: String, login: LoginOtp, legacy: Boolean): Boolean
    suspend fun initializeWithdrawMethods(userId: String, methods: Set<OtpMethod>)
    suspend fun updateWithdraw(userId: String, methods: Set<OtpMethod>, version: Long): Boolean
    suspend fun updateLogin(userId: String, login: LoginOtp, version: Long): Boolean
    suspend fun lockWithdrawVersion(userId: String): Long?
}

package co.nilin.opex.wallet.core.spi

import co.nilin.opex.wallet.core.inout.profile.Profile
import co.nilin.opex.wallet.core.model.ActionLimitRule
import co.nilin.opex.wallet.core.model.LimitAction
import co.nilin.opex.wallet.core.inout.otp.OTPType


interface ProfileProxy {
    suspend fun getEffectiveActionLimits(userUuid: String, action: LimitAction, userLevel: String?): List<ActionLimitRule>

    suspend fun withdrawMethods(token: String): Set<OTPType>

    suspend fun getProfile(token: String): Profile

    suspend fun verifyBankAccountOwnership(
        token: String,
        cardNumber: String? = null,
        iban: String? = null,
    ): Boolean

    suspend fun findAccountOwner(accountNumber: String? = null, iban: String? = null): String?
}

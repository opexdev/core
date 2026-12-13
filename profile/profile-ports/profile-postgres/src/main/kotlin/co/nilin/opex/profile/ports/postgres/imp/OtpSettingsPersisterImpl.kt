package co.nilin.opex.profile.ports.postgres.imp

import co.nilin.opex.profile.core.data.otp.*
import co.nilin.opex.profile.core.spi.OtpSettingsPersister
import co.nilin.opex.profile.ports.postgres.dao.OtpSettingsRepository
import co.nilin.opex.profile.ports.postgres.model.entity.OtpSettingsModel
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
class OtpSettingsPersisterImpl(private val repository: OtpSettingsRepository) : OtpSettingsPersister {
    override suspend fun findLogin(userId: String): LoginOtpSettings? =
        repository.findByUserIdAndAction(userId, LOGIN).awaitSingleOrNull()?.toLoginSettings()

    override suspend fun find(userId: String): OtpSettings? {
        val rows = repository.findAllByUserId(userId).collectMap { it.action }.awaitSingle()
        val login = rows[LOGIN]?.toLoginSettings() ?: return null
        val withdraw = rows[WITHDRAW] ?: return null
        return OtpSettings(login.login, withdraw.methods.toMethods(), withdraw.version)
    }

    override suspend fun initialize(userId: String, login: LoginOtp, legacy: Boolean): Boolean =
        repository.initialize(userId, arrayOf(login.name), legacy).awaitSingle() > 0

    override suspend fun initializeWithdrawMethods(userId: String, methods: Set<OtpMethod>) {
        repository.initializeWithdrawMethods(userId, methods.toNames()).awaitSingle()
    }

    override suspend fun updateWithdraw(userId: String, methods: Set<OtpMethod>, version: Long): Boolean =
        repository.updateWithdraw(userId, methods.toNames(), version).awaitSingle() == 1

    override suspend fun updateLogin(userId: String, login: LoginOtp, version: Long): Boolean =
        repository.updateLogin(userId, arrayOf(login.name), version).awaitSingle() == 1

    override suspend fun savePendingWithdrawChange(userId: String, id: UUID, methods: Set<OtpMethod>, version: Long): Boolean =
        repository.savePendingWithdrawChange(userId, id, methods.toNames(), version).awaitSingle() == 1

    override suspend fun findPendingWithdrawChangeId(userId: String, methods: Set<OtpMethod>, version: Long): UUID? =
        repository.findByUserIdAndAction(userId, WITHDRAW).awaitSingleOrNull()
            ?.takeIf { it.version == version && it.pendingMethods?.toMethods() == methods }?.pendingId

    override suspend fun applyPendingWithdrawChange(userId: String, id: UUID, version: Long): Boolean =
        repository.applyPendingWithdrawChange(userId, id, version).awaitSingle() == 1

    private fun OtpSettingsModel.toLoginSettings() = LoginOtpSettings(LoginOtp.valueOf(methods.single()), version)

    private fun Set<OtpMethod>.toNames() = sorted().map { it.name }.toTypedArray()

    private fun Array<String>.toMethods() = mapTo(linkedSetOf(), OtpMethod::valueOf)

    private companion object {
        const val LOGIN = "LOGIN"
        const val WITHDRAW = "WITHDRAW"
    }
}

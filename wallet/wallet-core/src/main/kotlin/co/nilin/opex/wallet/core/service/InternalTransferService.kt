package co.nilin.opex.wallet.core.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.isValidInternalId
import co.nilin.opex.common.security.Permissions
import co.nilin.opex.wallet.core.inout.TransferMethod
import co.nilin.opex.wallet.core.model.WithdrawType
import co.nilin.opex.wallet.core.spi.AddressHolderProxy
import co.nilin.opex.wallet.core.spi.TransferRecipient
import co.nilin.opex.wallet.core.spi.UserAccessProxy
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service

@Service
class InternalTransferService(
    private val users: UserAccessProxy,
    private val addresses: AddressHolderProxy,
    @Value("\${app.system.uuid}") private val systemUuid: String,
    @Value("\${app.withdraw.fiat-currencies:IRT}") private val fiatCurrencies: Set<String>
) {
    fun isFiat(currency: String) = currency in fiatCurrencies

    suspend fun recipient(token: String, sender: String, username: String): TransferRecipient {
        if (!isValidInternalId(username)) throw OpexError.BadRequest.exception("Invalid username")
        val user = users.findRecipient(token, username)
        if (user.uuid == systemUuid) throw OpexError.UserNotFound.exception()
        if (user.uuid == sender) throw OpexError.BadRequest.exception("Cannot transfer to yourself")
        return user
    }

    suspend fun addressOwner(token: String, sender: String, address: String, network: String, memo: String?): String? {
        if (address.isBlank() || network.isBlank()) throw OpexError.InvalidWithdrawAddress.exception()
        val holder = addresses.findHolder(token, address, network, memo)
        if (!holder.internal) return null
        if (holder.uuid == sender) throw OpexError.BadRequest.exception("Cannot transfer to yourself")
        return holder.uuid ?: systemUuid
    }

    suspend fun resolve(
        token: String, sender: String, type: WithdrawType?, method: TransferMethod?,
        address: String, network: String?, memo: String?
    ): String? = when {
        type == WithdrawType.ON_CHAIN ->
            addressOwner(token, sender, address, network ?: throw OpexError.InvalidWithdrawAddress.exception(), memo)
        method == TransferMethod.INTERNAL -> recipient(token, sender, address).uuid
        else -> null
    }

    suspend fun checkDepositPermission(receiver: String, currency: String) {
        if (receiver == systemUuid) return
        val required = if (isFiat(currency)) Permissions.User.DEPOSIT_FIAT else Permissions.User.DEPOSIT_CRYPTO
        if (required !in users.getPermissions(receiver)) throw OpexError.DepositLimitExceeded.exception()
    }
}

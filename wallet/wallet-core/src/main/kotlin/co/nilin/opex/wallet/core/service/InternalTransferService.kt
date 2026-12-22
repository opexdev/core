package co.nilin.opex.wallet.core.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.isValidInternalId
import co.nilin.opex.common.security.Permissions
import co.nilin.opex.wallet.core.inout.*
import co.nilin.opex.wallet.core.model.*
import co.nilin.opex.wallet.core.spi.*
import co.nilin.opex.wallet.core.model.WithdrawType
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service

import java.math.BigDecimal
import java.time.LocalDateTime
import java.util.UUID

@Service
class InternalTransferService(
    private val walletOwnerManager: WalletOwnerManager,
    private val walletManager: WalletManager,
    private val depositPersister: DepositPersister,
    private val withdrawPersister: WithdrawPersister,
    private val transferManager: TransferManager,
    private val depositEvents: DepositEventSubmitter,
    private val withdrawEvents: WithdrawRequestEventSubmitter,
    @Value("\${app.deposit.snapshot.enabled:true}") private val depositSnapshotEnabled: Boolean,
    private val users: UserAccessProxy,
    private val addresses: AddressHolderProxy,
    @Value("\${app.system.uuid}") private val systemUuid: String,
    @Value("\${app.withdraw.internal-transfer-fiat-currencies:IRT}") private val fiatCurrencies: Set<String>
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

    private suspend fun checkDepositPermission(receiver: String, currency: String) {
        if (receiver == systemUuid) return
        val required = if (isFiat(currency)) Permissions.User.DEPOSIT_FIAT else Permissions.User.DEPOSIT_CRYPTO
        if (required !in users.getPermissions(receiver)) throw OpexError.DepositLimitExceeded.exception()
    }

    // Runs within the OTP verification transaction, which holds the withdrawal lock.
    internal suspend fun execute(
        token: String,
        withdraw: Withdraw,
        reserveWithdraw: suspend () -> Withdraw
    ): WithdrawActionResult {
        val withdrawId = requireNotNull(withdraw.withdrawUuid)
        val receiver = with(withdraw) {
            resolve(token, ownerUuid, withdrawType, transferMethod, destAddress!!, destNetwork, destNote)
        } ?: throw OpexError.InvalidWithdrawAddress.exception()
        checkDepositPermission(receiver, withdraw.currency)
        val created = reserveWithdraw()
        val movement = creditInternal(created, receiver)
        val done = withdrawPersister.persist(created.copy(
            finalizedTransaction = movement.tx,
            destAmount = created.amount,
            destTransactionRef = withdrawBusinessReference(withdrawId, WithdrawStatus.DONE),
            status = WithdrawStatus.DONE,
            lastUpdateDate = LocalDateTime.now()
        ))
        withdrawEvents.publishWithdrawal(created, WithdrawStatus.CREATED)
        withdrawEvents.publishWithdrawal(done, WithdrawStatus.DONE, movement.transferResult)
        return WithdrawActionResult(withdrawId, WithdrawStatus.DONE)
    }

    private suspend fun creditInternal(withdraw: Withdraw, receiverUuid: String): TransferResultDetailed {
        val sender = walletManager.findWalletById(withdraw.wallet) ?: throw OpexError.WalletNotFound.exception()
        val receiver = walletOwnerManager.findWalletOwner(receiverUuid)
            ?: walletOwnerManager.createWalletOwner(receiverUuid, "not set", "")
        val destination = walletManager.findWalletByOwnerAndCurrencyAndType(receiver, WalletType.MAIN, sender.currency)
            ?: walletManager.createWallet(receiver, Amount(sender.currency, BigDecimal.ZERO), sender.currency, WalletType.MAIN)
        val reference = withdrawBusinessReference(requireNotNull(withdraw.withdrawUuid), WithdrawStatus.DONE)
        val deposit = depositPersister.persist(
            Deposit(
                ownerUuid = receiver.uuid,
                depositUuid = UUID.randomUUID().toString(),
                currency = withdraw.currency,
                amount = withdraw.amount,
                acceptedFee = BigDecimal.ZERO,
                appliedFee = BigDecimal.ZERO,
                sourceSymbol = withdraw.currency,
                network = withdraw.destNetwork,
                transactionRef = reference,
                status = DepositStatus.DONE,
                depositType = DepositType.OFF_CHAIN,
                attachment = null,
                transferMethod = TransferMethod.INTERNAL,
                gatewayUuid = withdraw.gatewayUuid
            )
        )
        val movement = transferManager.transfer(
            TransferCommand(
                sender, destination, Amount(sender.currency, withdraw.amount),
                TransferCategory.INTERNAL_TRANSFER.name, reference, TransferCategory.INTERNAL_TRANSFER,
                operationId = withdraw.withdrawUuid, transferMethod = TransferMethod.INTERNAL
            )
        )
        depositEvents.publishDeposit(
            depositSnapshotEnabled,
            deposit, movement.tx, TransferCategory.INTERNAL_TRANSFER, LocalDateTime.now(), movement.transferResult
        )
        return movement
    }
}

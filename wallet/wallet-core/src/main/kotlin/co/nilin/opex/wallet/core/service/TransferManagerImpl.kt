package co.nilin.opex.wallet.core.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.wallet.core.inout.TransferCommand
import co.nilin.opex.wallet.core.inout.TransferResult
import co.nilin.opex.wallet.core.inout.TransferResultDetailed
import co.nilin.opex.wallet.core.model.*
import co.nilin.opex.wallet.core.spi.*
import java.math.BigDecimal
import org.slf4j.LoggerFactory
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime
import java.util.*

@Component
class TransferManagerImpl(
    private val walletManager: WalletManager,
    private val walletListener: WalletListener,
    private val walletOwnerManager: WalletOwnerManager,
    private val transactionManager: TransactionManager,
    private val userTransactionManager: UserTransactionManager,
    private val accountingTransactionEventSubmitter: AccountingTransactionEventSubmitter,
    private val swapEventSubmitter: SwapEventSubmitter? = null,
) : TransferManager {

    private val logger = LoggerFactory.getLogger(TransferManagerImpl::class.java)

    @Transactional
    override suspend fun transfer(transferCommand: TransferCommand): TransferResultDetailed {
        resolveIdempotentTransfer(transferCommand)?.let { return it }

        //pre transfer hook (dispatch pre transfer event)
        val srcWallet = transferCommand.sourceWallet
        val srcWalletOwner = srcWallet.owner
        val srcWalletBalance = srcWallet.balance

        //todo need to review(compare symbols instead of objects)
        if (srcWallet.currency.symbol != transferCommand.amount.currency.symbol)
            throw OpexError.BadRequest.exception()
        if (srcWalletBalance.amount < transferCommand.amount.amount)
            throw OpexError.NotEnoughBalance.exception()
        val limited = !transferCommand.transferCategory.isLimitExempt
        if (limited && !walletOwnerManager.isWithdrawAllowed(srcWalletOwner, transferCommand.amount))
            throw OpexError.WithdrawNotAllowed.exception()
        if (limited && !walletManager.isWithdrawAllowed(srcWallet, transferCommand.amount.amount))
            throw OpexError.WithdrawNotAllowed.exception()

        val destWallet = transferCommand.destWallet
        val destWalletOwner = destWallet.owner
        //todo need to review(compare symbols instead of objects)
        if (destWallet.currency.symbol != transferCommand.destAmount.currency.symbol)
            throw OpexError.BadRequest.exception()
        //check wallet if it can accept the value type
        val amountToTransfer = transferCommand.destAmount.amount

        if (limited && !walletOwnerManager.isDepositAllowed(destWalletOwner, Amount(destWallet.currency, amountToTransfer)))
            throw OpexError.DepositLimitExceeded.exception()
        if (limited && !walletManager.isDepositAllowed(destWallet, amountToTransfer))
            throw OpexError.DepositLimitExceeded.exception()

        val postedAt = LocalDateTime.now()
        val tx = try {
            transactionManager.save(
                Transaction(
                    srcWallet,
                    destWallet,
                    transferCommand.amount.amount,
                    amountToTransfer,
                    transferCommand.description,
                    transferCommand.transferRef,
                    transferCommand.transferCategory,
                    postedAt,
                    operationId = transferCommand.operationId,
                    transferMethod = transferCommand.transferMethod,
                    applicator = transferCommand.applicator
                )
            )
        } catch (e: DuplicateKeyException) {
            resolveIdempotentTransfer(transferCommand)?.let { return it }
            throw e
        }

        walletManager.decreaseBalance(srcWallet, transferCommand.amount.amount)
        walletManager.increaseBalance(destWallet, amountToTransfer)
        val balanceChange = resolveBalanceChange(srcWallet, destWallet, transferCommand.amount.amount, amountToTransfer)
        //TODO make tx long by default
        createUserTX(transferCommand, tx, postedAt)

        //get the result and add to return result type
        walletListener.onDeposit(destWallet, srcWallet, transferCommand.amount, amountToTransfer, tx.toString())
        walletListener.onWithdraw(srcWallet, destWallet, transferCommand.amount, tx.toString())
        emitAccountingEventForTransfer(transferCommand, tx.toString(), balanceChange)
        //post transfer hook(dispatch post transfer event)

        //notify balance change
        return TransferResultDetailed(
            TransferResult(
                Date().time,
                srcWalletOwner.uuid,
                srcWallet.type,
                srcWalletBalance,
                balanceChange.senderBalanceAfter?.let { Amount(srcWallet.currency, it) }
                    ?: walletManager.findWalletById(srcWallet.id!!)!!.balance,
                transferCommand.amount,
                destWalletOwner.uuid,
                destWallet.type,
                Amount(destWallet.currency, amountToTransfer),
                srcWallet.id,
                destWallet.id,
            ), tx.toString()
        )
    }

    private suspend fun resolveIdempotentTransfer(transferCommand: TransferCommand): TransferResultDetailed? {
        val transferRef = transferCommand.transferRef ?: return null
        val persistedTransaction = transactionManager.findTransactionByTransferRef(transferRef) ?: return null
        val existingTxId = persistedTransaction.id
        val existingTransaction = persistedTransaction.transaction

        if (!matchesIdempotentTransfer(transferCommand, existingTransaction)) {
            throw OpexError.BadRequest.exception("transferRef=$transferRef already exists with different parameters")
        }

        logger.info("Idempotent transfer hit for transferRef={}", transferRef)
        return buildIdempotentResult(existingTransaction, existingTxId)
    }

    private fun matchesIdempotentTransfer(transferCommand: TransferCommand, existingTransaction: Transaction): Boolean {
        return transferCommand.sourceWallet.id == existingTransaction.sourceWallet.id &&
            transferCommand.destWallet.id == existingTransaction.destWallet.id &&
            transferCommand.amount == Amount(existingTransaction.sourceWallet.currency, existingTransaction.sourceAmount) &&
            transferCommand.destAmount == Amount(existingTransaction.destWallet.currency, existingTransaction.destAmount) &&
            transferCommand.transferCategory == existingTransaction.transferCategory &&
            transferCommand.description == existingTransaction.description &&
            (existingTransaction.operationId == null || transferCommand.operationId == existingTransaction.operationId) &&
            (existingTransaction.transferMethod == null || transferCommand.transferMethod == existingTransaction.transferMethod) &&
            (existingTransaction.applicator == null || transferCommand.applicator == existingTransaction.applicator)
    }

    private fun buildIdempotentResult(existingTransaction: Transaction, existingTxId: Long): TransferResultDetailed {
        val srcWallet = existingTransaction.sourceWallet
        val destWallet = existingTransaction.destWallet
        return TransferResultDetailed(
            TransferResult(
                Date().time,
                srcWallet.owner.uuid,
                srcWallet.type,
                srcWallet.balance,
                srcWallet.balance,
                Amount(srcWallet.currency, existingTransaction.sourceAmount),
                destWallet.owner.uuid,
                destWallet.type,
                Amount(destWallet.currency, existingTransaction.destAmount),
                srcWallet.id,
                destWallet.id,
            ),
            existingTxId.toString()
        )
    }

    /**
     * Balances read back inside the same DB transaction, right after both updates.
     * The updated wallet rows stay locked until commit, so "before" is derived exactly from "after"
     * minus this transfer's own net change on that wallet.
     */
    private suspend fun resolveBalanceChange(
        srcWallet: Wallet,
        destWallet: Wallet,
        sourceAmount: BigDecimal,
        destAmount: BigDecimal
    ): TransferBalanceChange {
        val sameWallet = srcWallet.id == destWallet.id
        val netOnSource = if (sameWallet) destAmount.subtract(sourceAmount) else sourceAmount.negate()
        val netOnDest = if (sameWallet) netOnSource else destAmount
        val senderAfter = walletManager.findWalletById(srcWallet.id!!)?.balance?.amount
        val receiverAfter = if (sameWallet) senderAfter else walletManager.findWalletById(destWallet.id!!)?.balance?.amount
        return TransferBalanceChange(
            senderBalanceBefore = senderAfter?.subtract(netOnSource),
            senderBalanceAfter = senderAfter,
            receiverBalanceBefore = receiverAfter?.subtract(netOnDest),
            receiverBalanceAfter = receiverAfter
        )
    }

    private data class TransferBalanceChange(
        val senderBalanceBefore: BigDecimal?,
        val senderBalanceAfter: BigDecimal?,
        val receiverBalanceBefore: BigDecimal?,
        val receiverBalanceAfter: BigDecimal?
    )

    private suspend fun emitAccountingEventForTransfer(
        transferCommand: TransferCommand,
        txId: String,
        balanceChange: TransferBalanceChange
    ) {
        val sourceUserId = transferCommand.sourceWallet.owner.uuid
        val destUserId = transferCommand.destWallet.owner.uuid
        val asset = transferCommand.amount.currency.symbol
        val amount = transferCommand.amount.amount
        val transferCategory = transferCommand.transferCategory.name
        val operationId = transferCommand.operationId ?: extractWithdrawOperationId(transferCommand.transferRef)
        val withdrawStatus = withdrawStatusForCategory(transferCommand.transferCategory, sourceUserId == destUserId)

        // Every wallet transfer is captured. Exhaustive on purpose: a new TransferCategory must be mapped here.
        val eventType = when (transferCommand.transferCategory) {
            TransferCategory.TRADE -> "TRADE"
            TransferCategory.FEE -> "FEE"
            TransferCategory.PURCHASE_FINALIZED,
            TransferCategory.IMPERSONATED_PURCHASE_FINALIZED -> "SWAP"
            TransferCategory.REFERRAL_COMMISSION,
            TransferCategory.REFERENT_COMMISSION -> "REFERRAL"
            TransferCategory.REFERRAL_KYC_REWARD,
            TransferCategory.KYC_ACCEPTED_REWARD -> "REWARD"
            TransferCategory.DEPOSIT,
            TransferCategory.DEPOSIT_MANUALLY -> "DEPOSIT"
            TransferCategory.INTERNAL_TRANSFER,
            TransferCategory.WITHDRAW_ACCEPT,
            TransferCategory.WITHDRAW_MANUALLY -> "WITHDRAW"
            // One category for every step of a withdrawal made by an admin for a user. Only the last step leaves the
            // user; request, reject and cancel move money between the user's own wallets.
            TransferCategory.IMPERSONATED_WITHDRAW ->
                if (sourceUserId == destUserId) "WITHDRAW_HOLD" else "WITHDRAW"
            // Internal holds (main <-> cashout). No external outflow; the withdrawal lifecycle
            // publisher keeps the status history, this keeps the wallet movement itself.
            TransferCategory.WITHDRAW_REQUEST,
            TransferCategory.WITHDRAW_REJECT,
            TransferCategory.WITHDRAW_CANCEL -> "WITHDRAW_HOLD"
            // Internal order locks (main <-> exchange).
            TransferCategory.ORDER_CREATE,
            TransferCategory.ORDER_CANCEL,
            TransferCategory.ORDER_FINALIZED -> "ORDER_LOCK"
            // Uncategorized transfers are kept and labelled so they can be identified later.
            // The exact category (NO_CATEGORY or NORMAL) stays in transferCategory.
            TransferCategory.NO_CATEGORY,
            TransferCategory.NORMAL -> "NO_CATEGORY"
        }
        // Direction belongs to a named party, not to an operation category.
        val perspective = transferCommand.perspectivePartyId ?: when (eventType) {
            "DEPOSIT", "REFERRAL", "REWARD" -> destUserId
            else -> sourceUserId
        }
        val side = if (sourceUserId == destUserId && perspective == sourceUserId) "INTERNAL" else when (perspective) {
            sourceUserId -> "OUT"
            destUserId -> "IN"
            else -> null
        }
        val now = LocalDateTime.now()

        accountingTransactionEventSubmitter.send(
            AccountingTransactionEvent(
                txId = txId,
                eventId = "wallet-transfer:$txId",
                userId = perspective,
                type = eventType,
                symbol = transferCommand.amount.currency.symbol,
                asset = asset,
                amount = amount,
                fee = null,
                feeAsset = asset,
                principalAmount = null,
                grossAmount = amount,
                withdrawStatus = withdrawStatus,
                transferCategory = transferCategory,
                operationId = operationId,
                transferMethod = transferCommand.transferMethod?.name,
                applicator = transferCommand.applicator,
                financialActionId = transferCommand.transferRef
                    ?.takeIf { it.startsWith("accountant:fiActions:") }
                    ?.removePrefix("accountant:fiActions:"),
                businessReference = transferCommand.transferRef,
                walletTransactionRef = txId,
                recordRole = when (eventType) {
                    "SWAP" -> "SWAP_SETTLEMENT"
                    "TRADE" -> "TRADE_SETTLEMENT"
                    "FEE" -> "FEE_SETTLEMENT"
                    "WITHDRAW" -> withdrawRecordRoleForCategory(transferCommand.transferCategory, eventType)
                    "WITHDRAW_HOLD" -> "WITHDRAW_HOLD"
                    "ORDER_LOCK" -> "ORDER_LOCK"
                    else -> "TRANSFER"
                },
                senderPartyId = sourceUserId,
                receiverPartyId = destUserId,
                senderWalletId = transferCommand.sourceWallet.id?.toString(),
                receiverWalletId = transferCommand.destWallet.id?.toString(),
                senderWalletType = transferCommand.sourceWallet.type.name,
                receiverWalletType = transferCommand.destWallet.type.name,
                perspectivePartyId = perspective,
                sourceAsset = asset,
                sourceAmount = amount,
                destinationAsset = transferCommand.destAmount.currency.symbol,
                destinationAmount = transferCommand.destAmount.amount,
                source = "CORE_WALLET",
                referenceId = txId,
                side = side,
                price = null,
                quantity = null,
                operationCreatedAt = null,
                lifecycleTransitionAt = now,
                completedAt = null,
                occurredAt = now,
                senderBalanceBefore = balanceChange.senderBalanceBefore,
                senderBalanceAfter = balanceChange.senderBalanceAfter,
                receiverBalanceBefore = balanceChange.receiverBalanceBefore,
                receiverBalanceAfter = balanceChange.receiverBalanceAfter,
                senderOwnerLevel = transferCommand.sourceWallet.owner.level.takeIf { it.isNotBlank() },
                receiverOwnerLevel = transferCommand.destWallet.owner.level.takeIf { it.isNotBlank() }
            )
        )
    }

    private fun withdrawStatusForCategory(category: TransferCategory, ownWallets: Boolean): String? {
        return when (category) {
            TransferCategory.INTERNAL_TRANSFER,
            TransferCategory.WITHDRAW_ACCEPT,
            TransferCategory.WITHDRAW_MANUALLY -> WithdrawStatus.DONE.name
            TransferCategory.IMPERSONATED_WITHDRAW -> WithdrawStatus.DONE.name.takeUnless { ownWallets }
            else -> null
        }
    }

    private fun extractWithdrawOperationId(transferRef: String?): String? {
        if (transferRef == null) return null
        val parts = transferRef.split(":")
        if (parts.size < 3 || parts[0] != "wallet" || parts[1] != "withdraw") return null
        return parts[2]
    }

    private fun withdrawRecordRoleForCategory(category: TransferCategory, eventType: String): String? {
        if (eventType != "WITHDRAW") return null
        return when (category) {
            TransferCategory.WITHDRAW_MANUALLY -> "WITHDRAW_COMPLETION"
            TransferCategory.INTERNAL_TRANSFER,
            TransferCategory.WITHDRAW_ACCEPT,
            TransferCategory.IMPERSONATED_WITHDRAW -> "INTERNAL_MOVEMENT"
            else -> null
        }
    }

    private suspend fun createUserTX(command: TransferCommand, txId: Long, postedAt: LocalDateTime) {
        suspend fun saveHistory(row: UserTransaction) {
            userTransactionManager.save(row.copy(
                date = postedAt,
                operationId = command.operationId,
                financialActionId = command.transferRef
                    ?.takeIf { it.startsWith("accountant:fiActions:") }
                    ?.removePrefix("accountant:fiActions:")
            ))
        }
        val currency = command.amount.currency.symbol
        val amount = command.amount.amount

        when (command.transferCategory) {
            TransferCategory.TRADE -> {
                val loserOwner = command.sourceWallet.owner.id
                val loserMainWallet = walletManager.findWallet(loserOwner!!, currency, WalletType.MAIN) ?: return
                val loserBalance = loserMainWallet.balance

                val gainerOwner = command.destWallet.owner.id!!
                val gainerMainWallet = command.destWallet
                val gainerBalance = gainerMainWallet.balance.amount

                val loserTx = UserTransaction(
                    loserOwner,
                    txId,
                    currency,
                    loserBalance,
                    -amount,
                    UserTransactionCategory.TRADE
                )
                saveHistory(loserTx)

                val gainerTx = UserTransaction(
                    gainerOwner,
                    txId,
                    currency,
                    gainerBalance + amount,
                    amount,
                    UserTransactionCategory.TRADE,
                )
                saveHistory(gainerTx)
            }

            TransferCategory.FEE -> {
                val tx = UserTransaction(
                    command.sourceWallet.owner.id!!,
                    txId,
                    command.amount.currency.symbol,
                    command.sourceWallet.balance.amount - amount,
                    -amount,
                    UserTransactionCategory.FEE
                )
                saveHistory(tx)
            }

            TransferCategory.DEPOSIT -> {
                val tx = UserTransaction(
                    command.destWallet.owner.id!!,
                    txId,
                    currency,
                    command.destWallet.balance.amount + amount,
                    amount,
                    UserTransactionCategory.DEPOSIT,
                    command.description

                )
                saveHistory(tx)
            }

            TransferCategory.DEPOSIT_MANUALLY -> {
                // TX for user
                val tx = UserTransaction(
                    command.destWallet.owner.id!!,
                    txId,
                    currency,
                    command.destWallet.balance.amount + amount,
                    amount,
                    UserTransactionCategory.DEPOSIT,
                    command.description
                )
                saveHistory(tx)

                // TX for admin
                val adminTx = UserTransaction(
                    command.sourceWallet.owner.id!!,
                    txId,
                    currency,
                    command.sourceWallet.balance.amount - amount,
                    -amount,
                    UserTransactionCategory.DEPOSIT_TO
                )
                saveHistory(adminTx)
            }

            TransferCategory.WITHDRAW_MANUALLY -> {
                // TX for user
                val tx = UserTransaction(
                    command.sourceWallet.owner.id!!,
                    txId,
                    currency,
                    command.sourceWallet.balance.amount - amount,
                    -amount,
                    UserTransactionCategory.WITHDRAW,
                    command.description
                )
                saveHistory(tx)

                // TX for admin
                val adminTx = UserTransaction(
                    command.destWallet.owner.id!!,
                    txId,
                    currency,
                    command.destWallet.balance.amount + amount,
                    amount,
                    UserTransactionCategory.WITHDRAW_FROM
                )
                saveHistory(adminTx)
            }

            TransferCategory.INTERNAL_TRANSFER -> {
                val sender = command.sourceWallet.owner.id!!
                val main = walletManager.findWallet(sender, currency, WalletType.MAIN)
                    ?: throw OpexError.WalletNotFound.exception()
                saveHistory(UserTransaction(
                    sender, txId, currency, main.balance, -amount,
                    UserTransactionCategory.WITHDRAW, command.description
                ))
                saveHistory(UserTransaction(
                    command.destWallet.owner.id!!, txId, currency, command.destWallet.balance.amount + amount, amount,
                    UserTransactionCategory.DEPOSIT, command.description
                ))
            }

            TransferCategory.WITHDRAW_ACCEPT, TransferCategory.IMPERSONATED_WITHDRAW -> {
                // request, reject and cancel of an impersonated withdraw only move money between the user's own wallets
                if (command.transferCategory == TransferCategory.IMPERSONATED_WITHDRAW &&
                    command.sourceWallet.owner.id == command.destWallet.owner.id
                ) return
                val userOwnerId = command.sourceWallet.owner.id!!
                val userWallet = walletManager.findWallet(userOwnerId, currency, WalletType.MAIN) ?: return
                val tx = UserTransaction(
                    userOwnerId,
                    txId,
                    currency,
                    userWallet.balance,
                    -amount,
                    UserTransactionCategory.WITHDRAW
                )
                saveHistory(tx)
            }

            TransferCategory.PURCHASE_FINALIZED, TransferCategory.IMPERSONATED_PURCHASE_FINALIZED -> {
                val srcTx = UserTransaction(
                    command.sourceWallet.owner.id!!,
                    txId,
                    currency,
                    command.sourceWallet.balance.amount - amount,
                    -amount,
                    UserTransactionCategory.SWAP,
                    command.description
                )
                saveHistory(srcTx)

                val dstTx = UserTransaction(
                    command.destWallet.owner.id!!,
                    txId,
                    currency,
                    command.destWallet.balance.amount + amount,
                    amount,
                    UserTransactionCategory.SWAP
                )
                saveHistory(dstTx)
            }

            TransferCategory.KYC_ACCEPTED_REWARD -> {
                val loserOwner = command.sourceWallet.owner.id!!
                val loserMainWallet = command.sourceWallet
                val loserBalance = loserMainWallet.balance.amount

                val gainerOwner = command.destWallet.owner.id!!
                val gainerMainWallet = command.destWallet
                val gainerBalance = gainerMainWallet.balance.amount

                val loserTx = UserTransaction(
                    loserOwner,
                    txId,
                    currency,
                    loserBalance - amount,
                    -amount,
                    UserTransactionCategory.KYC_ACCEPTED_REWARD
                )
                saveHistory(loserTx)

                val gainerTx = UserTransaction(
                    gainerOwner,
                    txId,
                    currency,
                    gainerBalance + amount,
                    amount,
                    UserTransactionCategory.KYC_ACCEPTED_REWARD,
                )
                saveHistory(gainerTx)
            }

            TransferCategory.REFERRAL_COMMISSION -> {
                val loserOwner = command.sourceWallet.owner.id!!
                val loserMainWallet = command.sourceWallet
                val loserBalance = loserMainWallet.balance.amount

                val gainerOwner = command.destWallet.owner.id!!
                val gainerMainWallet = command.destWallet
                val gainerBalance = gainerMainWallet.balance.amount

                val loserTx = UserTransaction(
                    loserOwner,
                    txId,
                    currency,
                    loserBalance - amount,
                    -amount,
                    UserTransactionCategory.REFERRAL_COMMISSION
                )
                saveHistory(loserTx)

                val gainerTx = UserTransaction(
                    gainerOwner,
                    txId,
                    currency,
                    gainerBalance + amount,
                    amount,
                    UserTransactionCategory.REFERRAL_COMMISSION,
                )
                saveHistory(gainerTx)
            }

            TransferCategory.REFERENT_COMMISSION -> {
                val loserOwner = command.sourceWallet.owner.id!!
                val loserMainWallet = command.sourceWallet
                val loserBalance = loserMainWallet.balance.amount

                val gainerOwner = command.destWallet.owner.id!!
                val gainerMainWallet = command.destWallet
                val gainerBalance = gainerMainWallet.balance.amount

                val loserTx = UserTransaction(
                    loserOwner,
                    txId,
                    currency,
                    loserBalance - amount,
                    -amount,
                    UserTransactionCategory.REFERENT_COMMISSION
                )
                saveHistory(loserTx)

                val gainerTx = UserTransaction(
                    gainerOwner,
                    txId,
                    currency,
                    gainerBalance + amount,
                    amount,
                    UserTransactionCategory.REFERENT_COMMISSION,
                )
                saveHistory(gainerTx)
            }

            TransferCategory.REFERRAL_KYC_REWARD -> {
                val loserOwner = command.sourceWallet.owner.id!!
                val loserMainWallet = command.sourceWallet
                val loserBalance = loserMainWallet.balance.amount

                val gainerOwner = command.destWallet.owner.id!!
                val gainerMainWallet = command.destWallet
                val gainerBalance = gainerMainWallet.balance.amount

                val loserTx = UserTransaction(
                    loserOwner,
                    txId,
                    currency,
                    loserBalance - amount,
                    -amount,
                    UserTransactionCategory.REFERRAL_KYC_REWARD
                )
                saveHistory(loserTx)

                val gainerTx = UserTransaction(
                    gainerOwner,
                    txId,
                    currency,
                    gainerBalance + amount,
                    amount,
                    UserTransactionCategory.REFERRAL_KYC_REWARD,
                )
                saveHistory(gainerTx)
            }
            else -> {
                // No tx needed for other types
            }
        }
    }
}
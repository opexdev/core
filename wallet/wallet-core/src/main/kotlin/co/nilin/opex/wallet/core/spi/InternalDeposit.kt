package co.nilin.opex.wallet.core.spi

import co.nilin.opex.wallet.core.inout.TransferResultDetailed
import co.nilin.opex.wallet.core.model.Withdraw

interface InternalDeposit {
    suspend fun creditInternal(withdraw: Withdraw, receiverUuid: String): TransferResultDetailed
}

package co.nilin.opex.eventlog.ports.postgres.model

import org.springframework.data.relational.core.mapping.Column
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

data class WalletDailyBalanceModel(
    val day: LocalDate,
    @Column("wallet_id")
    val walletId: String,
    @Column("wallet_type")
    val walletType: String?,
    val uuid: String,
    @Column("owner_level")
    val ownerLevel: String,
    @Column("owner_kind")
    val ownerKind: String,
    val currency: String,
    @Column("opening_balance")
    val openingBalance: BigDecimal,
    @Column("total_in")
    val totalIn: BigDecimal,
    @Column("total_out")
    val totalOut: BigDecimal,
    @Column("closing_balance")
    val closingBalance: BigDecimal,
    val movements: Long
)

data class WalletDailyTotalModel(
    val day: LocalDate,
    @Column("owner_kind")
    val ownerKind: String,
    val currency: String,
    val wallets: Long,
    @Column("opening_balance")
    val openingBalance: BigDecimal,
    @Column("total_in")
    val totalIn: BigDecimal,
    @Column("total_out")
    val totalOut: BigDecimal,
    @Column("closing_balance")
    val closingBalance: BigDecimal,
    val movements: Long
)

data class WalletMovementModel(
    @Column("tx_id")
    val txId: String,
    @Column("occurred_at")
    val occurredAt: LocalDateTime,
    val type: String,
    @Column("transfer_category")
    val transferCategory: String?,
    @Column("transfer_method")
    val transferMethod: String?,
    @Column("operation_id")
    val operationId: String?,
    val reference: String?,
    @Column("wallet_id")
    val walletId: String,
    @Column("wallet_type")
    val walletType: String?,
    val uuid: String,
    @Column("owner_level")
    val ownerLevel: String,
    @Column("owner_kind")
    val ownerKind: String,
    val currency: String,
    @Column("amount_in")
    val amountIn: BigDecimal,
    @Column("amount_out")
    val amountOut: BigDecimal,
    @Column("balance_before")
    val balanceBefore: BigDecimal,
    @Column("balance_after")
    val balanceAfter: BigDecimal,
    @Column("counterparty_uuid")
    val counterpartyUuid: String?,
    @Column("counterparty_wallet_type")
    val counterpartyWalletType: String?,
    @Column("counterparty_kind")
    val counterpartyKind: String?
)

package co.nilin.opex.eventlog.ports.postgres.model

import org.springframework.data.relational.core.mapping.Column
import java.math.BigDecimal

data class WalletBalanceModel(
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
    val closingBalance: BigDecimal
)

package co.nilin.opex.wallet.core.model

private val limitExemptCategories = setOf(
    TransferCategory.IMPERSONATED_WITHDRAW,
    TransferCategory.IMPERSONATED_PURCHASE_FINALIZED,
    TransferCategory.PURCHASE_FINALIZED_REVERSAL
)

/**
 * Wallet limits are not checked for this category, the balance always is.
 * Only admin operations may use it: generic transfer entry points must reject it.
 */
val TransferCategory.isLimitExempt: Boolean get() = this in limitExemptCategories

package co.nilin.opex.profile.core.data.limitation

enum class LimitAction(val adminOnly: Boolean = false) {
    DEPOSIT, WITHDRAW,
    ADMIN_MANUAL_DEPOSIT(true), ADMIN_MANUAL_WITHDRAW(true), ADMIN_IMPERSONATED_WITHDRAW(true),
    ADMIN_IMPERSONATED_SWAP(true)
}

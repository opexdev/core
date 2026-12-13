package co.nilin.opex.profile.app.dto

data class AddBankAccountAdminRequest(
    val title: String? = null,
    val ownerName: String? = null,
    val cardNumber: String? = null,
    val iban: String? = null,
    val accountNumber: String? = null,
    val bank: String? = null,
)

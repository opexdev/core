package co.nilin.opex.profile.app.dto

data class AddBankAccountRequest(
    val title: String? = null,
    val cardNumber: String? = null,
    val iban: String? = null,
)

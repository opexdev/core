package co.nilin.opex.profile.core.data.inquiry

data class IbanInfoResponse(
    val ibanInfo: IbanInfo? = null,
    val cardInfo: CardInfo? = null,
    val code: String? = null,
    val message: String? = null
) {
    fun isError() = !code.isNullOrEmpty()

    fun ownerName(): String? = ibanInfo?.ownerName() ?: cardInfo?.ownerName?.takeIf { it.isNotBlank() }
}

data class IbanInfo(
    val bank: String,
    val depositNumber: String,
    val iban: String,
    val owners: List<IbanOwner>? = null,
) {
    fun ownerName(): String? = owners
        ?.map { listOfNotNull(it.firstName, it.lastName).joinToString(" ").trim() }
        ?.filter { it.isNotEmpty() }
        ?.takeIf { it.isNotEmpty() }
        ?.joinToString(", ")
}

data class IbanOwner(
    val firstName: String? = null,
    val lastName: String? = null,
)

data class CardInfo(
    val ownerName: String? = null,
)

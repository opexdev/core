package co.nilin.opex.common.utils

fun isValidInternalId(username: String): Boolean {
    if (username.length != 8 || username.any { it !in '0'..'9' }) return false
    return username.take(6).sumOf { it.digitToInt() } == username.takeLast(2).toInt()
}

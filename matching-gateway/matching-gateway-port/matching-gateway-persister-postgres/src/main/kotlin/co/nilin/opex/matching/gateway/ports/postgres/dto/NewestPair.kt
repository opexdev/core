package co.nilin.opex.matching.gateway.ports.postgres.dto

import java.time.LocalDateTime

data class NewestPair(val pair: String, val createDate: LocalDateTime)

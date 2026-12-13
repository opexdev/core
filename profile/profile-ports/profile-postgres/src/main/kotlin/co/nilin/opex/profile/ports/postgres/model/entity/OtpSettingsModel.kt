package co.nilin.opex.profile.ports.postgres.model.entity

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.time.OffsetDateTime
import java.util.UUID

@Table("user_otp_settings")
data class OtpSettingsModel(
    @Id val id: Long? = null,
    val userId: String,
    val action: String,
    val methods: Array<String>,
    val version: Long,
    val pendingId: UUID?,
    val pendingMethods: Array<String>?,
    val updatedAt: OffsetDateTime
)

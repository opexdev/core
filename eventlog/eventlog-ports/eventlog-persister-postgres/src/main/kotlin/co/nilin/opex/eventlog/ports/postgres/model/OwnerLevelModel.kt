package co.nilin.opex.eventlog.ports.postgres.model

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Column
import org.springframework.data.relational.core.mapping.Table
import java.time.LocalDateTime

/** Latest known wallet owner level per uuid, learned from wallet movements. */
@Table("opex_owner_levels")
data class OwnerLevelModel(
    @Id val uuid: String,
    val level: String,
    @Column("updated_at")
    val updatedAt: LocalDateTime
)

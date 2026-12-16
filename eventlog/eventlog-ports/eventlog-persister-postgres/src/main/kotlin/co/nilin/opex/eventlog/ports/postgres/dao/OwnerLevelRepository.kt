package co.nilin.opex.eventlog.ports.postgres.dao

import co.nilin.opex.eventlog.ports.postgres.model.OwnerLevelModel
import org.springframework.data.r2dbc.repository.Modifying
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Mono
import java.time.LocalDateTime

@Repository
interface OwnerLevelRepository : ReactiveCrudRepository<OwnerLevelModel, String> {

    /** Insert or update; an older movement (replayed or out of order) never overwrites a newer level. */
    @Modifying
    @Query(
        """
        insert into opex_owner_levels (uuid, level, updated_at)
        values (:uuid, :level, :updatedAt)
        on conflict (uuid) do update set level = excluded.level, updated_at = excluded.updated_at
        where opex_owner_levels.updated_at <= excluded.updated_at
        """
    )
    fun upsert(uuid: String, level: String, updatedAt: LocalDateTime): Mono<Int>
}

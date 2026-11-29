package co.nilin.opex.eventlog.ports.postgres.dao

import co.nilin.opex.eventlog.ports.postgres.model.FundingModel
import co.nilin.opex.eventlog.ports.postgres.model.FundingSummaryModel
import org.springframework.data.domain.Pageable
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import reactor.core.publisher.Mono
import reactor.core.publisher.Flux
import java.time.LocalDateTime

interface FundingRepository : ReactiveCrudRepository<FundingModel, Long> {
    fun findByTypeAndEventId(type: String, eventId: String): Mono<FundingModel>
    fun findByTypeAndOperationIdOrderByOccurredAtAsc(type: String, operationId: String): Flux<FundingModel>
    fun findByTypeAndStatusAndOperationIdIn(type: String, status: String, operationIds: Collection<String>): Flux<FundingModel>
    fun findBySourceTopicAndSourcePartitionAndSourceOffset(topic: String, partition: Int, offset: Long): Mono<FundingModel>
    fun findByOccurredAtBetweenOrderByOccurredAtDesc(from: LocalDateTime, to: LocalDateTime, page: Pageable): Flux<FundingModel>

    @Query("""
        WITH ranked AS (
            SELECT f.*, ROW_NUMBER() OVER (
                PARTITION BY type, operation_id
                ORDER BY occurred_at DESC,
                    CASE status WHEN 'DONE' THEN 5 WHEN 'REJECTED' THEN 4 WHEN 'CANCELED' THEN 4
                        WHEN 'ACCEPTED' THEN 3 WHEN 'CREATED' THEN 2 WHEN 'REQUESTED' THEN 1 ELSE 0 END DESC,
                    event_id DESC
            ) AS rn
            FROM opex_funding_operations f
            WHERE occurred_at <= :to
        )
        SELECT * FROM ranked
        WHERE rn = 1 AND occurred_at >= :from
            AND ((type = 'DEPOSIT' AND status = 'DONE')
                OR (type = 'WITHDRAW' AND status IN ('ACCEPTED', 'DONE')))
        ORDER BY occurred_at DESC, event_id DESC
        LIMIT :limit
    """)
    fun findReportable(@Param("from") from: LocalDateTime, @Param("to") to: LocalDateTime, @Param("limit") limit: Int): Flux<FundingModel>

    /** ownerLevel is the latest known wallet owner level of the user (UNKNOWN when never seen in a movement). */
    @Query(
        """
        select f.* from opex_funding_operations f
        left join opex_owner_levels l on l.uuid = f.user_id
        where f.type = :type
            and (:from is null or f.occurred_at > :from)
            and (:to is null or f.occurred_at <= :to)
            and (:uuid is null or f.user_id = :uuid)
            and (:statuses is null or f.status = any(:statuses))
            and (:currencies is null or f.currency = any(:currencies))
            and (:operationId is null or f.operation_id = :operationId)
            and (:ownerLevels is null or upper(coalesce(l.level, 'UNKNOWN')) = any(:ownerLevels))
        order by CASE WHEN :ascendingByTime=true THEN f.occurred_at END ASC,
                 CASE WHEN :ascendingByTime=false THEN f.occurred_at END DESC,
                 f.id
        limit :limit
        offset :offset
        """
    )
    fun findOperations(
        type: String,
        from: LocalDateTime?,
        to: LocalDateTime?,
        uuid: String?,
        statuses: Array<String>?,
        currencies: Array<String>?,
        operationId: String?,
        ownerLevels: Array<String>?,
        ascendingByTime: Boolean,
        limit: Int,
        offset: Int
    ): Flux<FundingModel>

    @Query(
        """
        select case when :interval is null then null else date_trunc(:interval, (f.occurred_at at time zone :storedZone) at time zone :zone) end as period,
               upper(coalesce(l.level, 'UNKNOWN')) as owner_level,
               f.currency as currency,
               f.status as status,
               count(*) as operation_count,
               coalesce(sum(f.amount), 0) as total_amount,
               coalesce(sum(f.applied_customer_fee), 0) as total_fee
        from opex_funding_operations f
        left join opex_owner_levels l on l.uuid = f.user_id
        where f.type = :type
            and (:from is null or f.occurred_at > :from)
            and (:to is null or f.occurred_at <= :to)
            and (:uuid is null or f.user_id = :uuid)
            and (:statuses is null or f.status = any(:statuses))
            and (:currencies is null or f.currency = any(:currencies))
            and (:operationId is null or f.operation_id = :operationId)
            and (:ownerLevels is null or upper(coalesce(l.level, 'UNKNOWN')) = any(:ownerLevels))
        group by 1, 2, 3, 4
        order by 1, 2, 3, 4
        """
    )
    fun summarizeOperations(
        type: String,
        from: LocalDateTime?,
        to: LocalDateTime?,
        uuid: String?,
        statuses: Array<String>?,
        currencies: Array<String>?,
        operationId: String?,
        ownerLevels: Array<String>?,
        interval: String?,
        storedZone: String,
        zone: String
    ): Flux<FundingSummaryModel>
}

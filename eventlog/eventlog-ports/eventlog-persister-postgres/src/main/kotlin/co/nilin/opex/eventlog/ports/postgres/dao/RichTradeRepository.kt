package co.nilin.opex.eventlog.ports.postgres.dao

import co.nilin.opex.eventlog.ports.postgres.model.RichTradeModel
import co.nilin.opex.eventlog.ports.postgres.model.RichTradeSummaryModel
import org.springframework.data.domain.Pageable
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import reactor.core.publisher.Mono
import reactor.core.publisher.Flux
import java.time.LocalDateTime

interface RichTradeRepository : ReactiveCrudRepository<RichTradeModel, Long> {
    fun findByExecutionReference(executionReference: String): Mono<RichTradeModel>
    fun findByExecutionReferenceIn(executionReferences: Collection<String>): Flux<RichTradeModel>
    fun findBySourceTopicAndSourcePartitionAndSourceOffset(topic: String, partition: Int, offset: Long): Mono<RichTradeModel>
    fun findByTradeDateTimeBetweenOrderByTradeDateTimeDesc(from: LocalDateTime, to: LocalDateTime, page: Pageable): Flux<RichTradeModel>

    /** ownerLevels matches when the taker or the maker has one of the levels (UNKNOWN when never seen in a movement). */
    @Query(
        """
        select t.* from opex_rich_trades t
        left join opex_owner_levels tl on tl.uuid = t.taker_uuid
        left join opex_owner_levels ml on ml.uuid = t.maker_uuid
        where (:from is null or t.trade_date_time > :from)
            and (:to is null or t.trade_date_time <= :to)
            and (:uuid is null or t.taker_uuid = :uuid or t.maker_uuid = :uuid)
            and (:symbols is null or t.pair = any(:symbols))
            and (:ownerLevels is null
                or upper(coalesce(tl.level, 'UNKNOWN')) = any(:ownerLevels)
                or upper(coalesce(ml.level, 'UNKNOWN')) = any(:ownerLevels))
        order by CASE WHEN :ascendingByTime=true THEN t.trade_date_time END ASC,
                 CASE WHEN :ascendingByTime=false THEN t.trade_date_time END DESC,
                 t.id
        limit :limit
        offset :offset
        """
    )
    fun findTrades(
        from: LocalDateTime?,
        to: LocalDateTime?,
        uuid: String?,
        symbols: Array<String>?,
        ownerLevels: Array<String>?,
        ascendingByTime: Boolean,
        limit: Int,
        offset: Int
    ): Flux<RichTradeModel>

    /**
     * One row per participant: each trade is counted once for its taker and once for its maker, each with that
     * party's owner level and role. Sum only role = TAKER (or MAKER) for market totals without double counting.
     */
    @Query(
        """
        select case when :interval is null then null else date_trunc(:interval, (t.trade_date_time at time zone :storedZone) at time zone :zone) end as period,
               upper(coalesce(l.level, 'UNKNOWN')) as owner_level,
               p.role as role,
               t.pair as symbol,
               t.base_asset as base_currency,
               t.quote_asset as quote_currency,
               count(*) as trade_count,
               coalesce(sum(t.matched_quantity), 0) as base_volume,
               coalesce(sum(t.matched_quantity * t.matched_price), 0) as quote_volume
        from opex_rich_trades t
        cross join lateral (values ('TAKER', t.taker_uuid), ('MAKER', t.maker_uuid)) as p(role, party)
        left join opex_owner_levels l on l.uuid = p.party
        where (:from is null or t.trade_date_time > :from)
            and (:to is null or t.trade_date_time <= :to)
            and (:uuid is null or p.party = :uuid)
            and (:symbols is null or t.pair = any(:symbols))
            and (:ownerLevels is null or upper(coalesce(l.level, 'UNKNOWN')) = any(:ownerLevels))
        group by 1, 2, 3, 4, 5, 6
        order by 1, 2, 3, 4, 5, 6
        """
    )
    fun summarizeTrades(
        from: LocalDateTime?,
        to: LocalDateTime?,
        uuid: String?,
        symbols: Array<String>?,
        ownerLevels: Array<String>?,
        interval: String?,
        storedZone: String,
        zone: String
    ): Flux<RichTradeSummaryModel>
}

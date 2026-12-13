package co.nilin.opex.eventlog.ports.postgres.dao

import co.nilin.opex.eventlog.ports.postgres.model.SwapMarketPriceModel
import co.nilin.opex.eventlog.ports.postgres.model.SwapModel
import co.nilin.opex.eventlog.ports.postgres.model.SwapSummaryModel
import org.springframework.data.domain.Pageable
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import reactor.core.publisher.Mono
import reactor.core.publisher.Flux
import java.time.LocalDateTime

interface SwapRepository : ReactiveCrudRepository<SwapModel, Long> {
    fun findByTxId(txId: String): Mono<SwapModel>
    fun findByTxIdIn(txIds: Collection<String>): Flux<SwapModel>
    fun findBySourceTopicAndSourcePartitionAndSourceOffset(topic: String, partition: Int, offset: Long): Mono<SwapModel>
    fun findByCreateDateBetweenOrderByCreateDateDesc(from: LocalDateTime, to: LocalDateTime, page: Pageable): Flux<SwapModel>

    /** ownerLevel is the latest known wallet owner level of the customer (UNKNOWN when never seen in a movement). */
    @Query(
        """
        select s.* from opex_swaps s
        left join opex_owner_levels l on l.uuid = s.uuid
        where (:from is null or s.create_date > :from)
            and (:to is null or s.create_date <= :to)
            and (:uuid is null or s.uuid = :uuid or s.receiver_party_id = :uuid)
            and (:currencies is null or s.source_asset = any(:currencies) or s.dest_asset = any(:currencies))
            and (:ownerLevels is null or upper(coalesce(l.level, 'UNKNOWN')) = any(:ownerLevels))
        order by CASE WHEN :ascendingByTime=true THEN s.create_date END ASC,
                 CASE WHEN :ascendingByTime=false THEN s.create_date END DESC,
                 s.id
        limit :limit
        offset :offset
        """
    )
    fun findSwaps(
        from: LocalDateTime?,
        to: LocalDateTime?,
        uuid: String?,
        currencies: Array<String>?,
        ownerLevels: Array<String>?,
        ascendingByTime: Boolean,
        limit: Int,
        offset: Int
    ): Flux<SwapModel>

    /** Last trade on our exchange between the swap's currencies, up to the swap; a trade with oneself is no market price. */
    @Query(
        """
        select s.tx_id, t.base_asset, t.quote_asset, t.matched_price, t.trade_date_time
        from opex_swaps s
        cross join lateral (
            select r.base_asset, r.quote_asset, r.matched_price, r.trade_date_time
            from opex_rich_trades r
            where ((r.base_asset = s.source_asset and r.quote_asset = s.dest_asset)
                    or (r.base_asset = s.dest_asset and r.quote_asset = s.source_asset))
                and r.trade_date_time <= s.create_date
                and r.taker_uuid <> r.maker_uuid
            order by r.trade_date_time desc, r.id desc
            limit 1
        ) t
        where s.tx_id = any(:txIds)
        """
    )
    fun findMarketPrices(txIds: Array<String>): Flux<SwapMarketPriceModel>

    @Query(
        """
        select case when :interval is null then null else date_trunc(:interval, (s.create_date at time zone :storedZone) at time zone :zone) end as period,
               upper(coalesce(l.level, 'UNKNOWN')) as owner_level,
               s.source_asset as source_currency,
               s.dest_asset as dest_currency,
               count(*) as swap_count,
               coalesce(sum(s.source_amount), 0) as total_source_amount,
               coalesce(sum(s.dest_amount), 0) as total_dest_amount
        from opex_swaps s
        left join opex_owner_levels l on l.uuid = s.uuid
        where (:from is null or s.create_date > :from)
            and (:to is null or s.create_date <= :to)
            and (:uuid is null or s.uuid = :uuid or s.receiver_party_id = :uuid)
            and (:currencies is null or s.source_asset = any(:currencies) or s.dest_asset = any(:currencies))
            and (:ownerLevels is null or upper(coalesce(l.level, 'UNKNOWN')) = any(:ownerLevels))
        group by 1, 2, 3, 4
        order by 1, 2, 3, 4
        """
    )
    fun summarizeSwaps(
        from: LocalDateTime?,
        to: LocalDateTime?,
        uuid: String?,
        currencies: Array<String>?,
        ownerLevels: Array<String>?,
        interval: String?,
        storedZone: String,
        zone: String
    ): Flux<SwapSummaryModel>
}

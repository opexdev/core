package co.nilin.opex.matching.gateway.ports.postgres.dao

import co.nilin.opex.matching.gateway.ports.postgres.dto.NewestPair
import co.nilin.opex.matching.gateway.ports.postgres.model.PairSettingModel
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.math.BigDecimal

@Repository
interface PairSettingRepository : ReactiveCrudRepository<PairSettingModel, String> {
    fun findByPair(pair: String): Mono<PairSettingModel>

    @Query(
        """
    SELECT pair, create_date
    FROM pair_setting
    WHERE pair = ANY(:pairs)
      AND (CAST(:quote AS varchar) IS NULL OR split_part(pair, '_', 2) = :quote)
    ORDER BY create_date DESC, pair COLLATE "C"
    LIMIT :limit
    """
    )
    fun findNewest(pairs: Array<String>, quote: String?, limit: Int): Flux<NewestPair>

    @Query("insert into pair_setting(pair,is_available,min_order,max_order,order_types,internal_chart,global_chart) values(:pair,:isAvailable,:minOrder,:maxOrder,:orderTypes,:internalChart,:globalChart) ")
    fun insert(
        pair: String,
        isAvailable: Boolean,
        minOrder: BigDecimal,
        maxOrder: BigDecimal,
        orderTypes: String,
        internalChart: Boolean,
        globalChart: Boolean
    ): Mono<Void>
}

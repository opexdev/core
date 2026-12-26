package co.nilin.opex.matching.gateway.ports.postgres.service

import co.nilin.opex.matching.gateway.ports.postgres.dto.PairSetting
import co.nilin.opex.matching.gateway.ports.postgres.dto.NewestPair

interface PairSettingService {
    suspend fun load(pair: String): PairSetting
    suspend fun loadAll(): List<PairSetting>
    suspend fun loadNewest(pairs: Set<String>, quote: String?, limit: Int): List<NewestPair>
    suspend fun update(pairSetting: PairSetting, applicator: String): PairSetting
}
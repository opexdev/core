package co.nilin.opex.api.app.config

import co.nilin.opex.common.security.TokenVersionStore
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.ReactiveStringRedisTemplate

@Configuration
class TokenVersionConfig {

    @Bean
    fun tokenVersionStore(redisTemplate: ReactiveStringRedisTemplate) = TokenVersionStore(redisTemplate)
}

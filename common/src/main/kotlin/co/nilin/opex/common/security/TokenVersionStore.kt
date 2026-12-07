package co.nilin.opex.common.security

import kotlinx.coroutines.delay
import kotlinx.coroutines.reactor.awaitSingle
import org.slf4j.LoggerFactory
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.security.oauth2.jwt.Jwt
import reactor.core.publisher.Mono
import java.time.Duration
import java.time.Instant

class TokenVersionStore(
    private val redis: ReactiveStringRedisTemplate,
    private val ttl: Duration = Duration.ofDays(2)
) {
    private val logger = LoggerFactory.getLogger(TokenVersionStore::class.java)

    companion object {
        private val READ_TIMEOUT = Duration.ofSeconds(2)

        const val GLOBAL_KEY = "auth:token-version:global"
        fun userKey(uuid: String) = "auth:token-version:user:$uuid"
    }

    /** Lowest `iat` a token of this user may have; 0 when nothing changed. */
    fun minIssuedAt(uuid: String): Mono<Long> =
        redis.opsForValue().multiGet(listOf(GLOBAL_KEY, userKey(uuid)))
            .map { values -> values.mapNotNull { (it as String?)?.toLongOrNull() }.maxOrNull() ?: 0L }
            .defaultIfEmpty(0L)
            .timeout(READ_TIMEOUT)
            .onErrorResume {
                // Fails open: a Redis outage must not lock every user out
                logger.error("Could not read token version of {}, accepting the token unchecked: {}", uuid, it.message)
                Mono.just(0L)
            }

    fun isStale(jwt: Jwt): Mono<Boolean> {
        val subject = jwt.subject ?: return Mono.just(false)
        val issuedAt = jwt.issuedAt?.epochSecond ?: return Mono.just(false)
        return minIssuedAt(subject).map { issuedAt < it }
    }

    suspend fun isStale(accessToken: String): Boolean {
        val payload = JwtUtils.decodePayload(accessToken)
        val subject = payload["sub"] as? String ?: return false
        val issuedAt = (payload["iat"] as? Number)?.toLong() ?: return false
        return issuedAt < minIssuedAt(subject).awaitSingle()
    }

    /** Makes every token of this user issued until now stale. */
    suspend fun bumpUser(uuid: String) {
        redis.opsForValue().set(userKey(uuid), nextVersion().toString(), ttl).awaitSingle()
    }

    /** Makes every token issued until now stale, for all users. */
    suspend fun bumpAll() {
        redis.opsForValue().set(GLOBAL_KEY, nextVersion().toString(), ttl).awaitSingle()
    }

    /**
     * Calls [issue] and, if the token it returns is still stale because it was minted in the same second as a
     * bump, waits for that second to pass and calls it once more.
     */
    suspend fun <T> issueFresh(accessToken: (T) -> String, issue: suspend () -> T): T {
        val first = issue()
        val payload = JwtUtils.decodePayload(accessToken(first))
        val subject = payload["sub"] as? String ?: return first
        val issuedAt = (payload["iat"] as? Number)?.toLong() ?: return first
        val minIssuedAt = minIssuedAt(subject).awaitSingle()
        if (issuedAt >= minIssuedAt) return first

        delay((minIssuedAt * 1000 - Instant.now().toEpochMilli()).coerceAtLeast(0) + 50)
        return issue()
    }

    private fun nextVersion() = Instant.now().epochSecond + 1
}

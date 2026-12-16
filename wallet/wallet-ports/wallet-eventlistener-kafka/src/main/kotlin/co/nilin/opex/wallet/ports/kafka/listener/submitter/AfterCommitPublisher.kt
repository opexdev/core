package co.nilin.opex.wallet.ports.kafka.listener.submitter

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.reactor.awaitSingleOrNull
import kotlinx.coroutines.reactor.mono
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.transaction.NoTransactionException
import org.springframework.transaction.reactive.TransactionSynchronization
import org.springframework.transaction.reactive.TransactionSynchronizationManager
import reactor.core.publisher.Mono

private val logger = LoggerFactory.getLogger("co.nilin.opex.wallet.ports.kafka.listener.submitter.AfterCommitPublisher")

private const val MAX_ATTEMPTS = 10
private const val FIRST_DELAY_MILLIS = 1_000L
private const val DELAY_MULTIPLIER = 1.8
private const val MAX_DELAY_MILLIS = 5 * 60 * 1_000L

/**
 * Sends [event] once the surrounding database transaction has committed, and never if it rolls back: an event must not
 * describe a movement that did not happen. Events of one transaction are sent in the order they were submitted.
 * Without a transaction the data is already stored, so the event is sent right away.
 * [reference] names the operation in the log.
 *
 * The money has moved by the time this sends, so a failure is logged and not thrown: the caller must not see the
 * operation as failed.
 */
internal suspend fun <K, V> KafkaTemplate<K, V>.sendAfterCommit(topic: String, key: K & Any, event: V, reference: String) {
    val transaction = TransactionSynchronizationManager.forCurrentTransaction()
        .onErrorResume(NoTransactionException::class.java) { Mono.empty() }
        .awaitSingleOrNull()

    if (transaction == null || !transaction.isSynchronizationActive) {
        sendWithRetry(topic, key, event, reference)
        return
    }
    transaction.registerSynchronization(object : TransactionSynchronization {
        override fun afterCommit(): Mono<Void> = mono { sendWithRetry(topic, key, event, reference) }.then()
    })
}

/** Not cancellable: a caller that hangs up after the commit must not stop the event. Waits without holding a thread. */
private suspend fun <K, V> KafkaTemplate<K, V>.sendWithRetry(topic: String, key: K & Any, event: V, reference: String) =
    withContext(NonCancellable + Dispatchers.IO) {
        var waitMillis = FIRST_DELAY_MILLIS
        for (attempt in 1..MAX_ATTEMPTS) {
            try {
                Mono.fromFuture(send(topic, key, event).completable()).awaitSingleOrNull()
                logger.info("Event sent: topic={}, reference={}", topic, reference)
                return@withContext
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                if (attempt == MAX_ATTEMPTS) {
                    logger.error("Event LOST after {} attempts: topic={}, reference={}", attempt, topic, reference, ex)
                    return@withContext
                }
                logger.warn("Event not sent, attempt {} of {}: topic={}, reference={}", attempt, MAX_ATTEMPTS, topic, reference, ex)
                delay(waitMillis)
                waitMillis = (waitMillis * DELAY_MULTIPLIER).toLong().coerceAtMost(MAX_DELAY_MILLIS)
            }
        }
    }

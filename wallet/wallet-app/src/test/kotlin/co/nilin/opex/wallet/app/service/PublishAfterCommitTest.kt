package co.nilin.opex.wallet.app.service

import co.nilin.opex.wallet.core.model.AccountingTransactionEvent
import co.nilin.opex.wallet.ports.kafka.listener.submitter.AccountingTransactionSubmitter
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.support.SendResult
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.reactive.AbstractReactiveTransactionManager
import org.springframework.transaction.reactive.GenericReactiveTransaction
import org.springframework.transaction.reactive.TransactionSynchronizationManager
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait
import org.springframework.util.concurrent.SettableListenableFuture
import reactor.core.publisher.Mono

class PublishAfterCommitTest {

    private val log = mutableListOf<String>()
    private var failures = 0
    private val sendThreads = mutableListOf<String>()

    private val kafka = mockk<KafkaTemplate<String, AccountingTransactionEvent>> {
        every { send(any<String>(), any<String>(), any<AccountingTransactionEvent>()) } answers {
            sendThreads += Thread.currentThread().name
            SettableListenableFuture<SendResult<String, AccountingTransactionEvent>>().apply {
                if (failures-- > 0) setException(IllegalStateException("broker down"))
                else {
                    log += "sent ${thirdArg<AccountingTransactionEvent>().txId}"
                    set(mockk())
                }
            }
        }
    }
    private val submitter = AccountingTransactionSubmitter(kafka)
    private val transaction = TransactionalOperator.create(object : AbstractReactiveTransactionManager() {
        override fun doGetTransaction(manager: TransactionSynchronizationManager): Any = Any()
        override fun doBegin(manager: TransactionSynchronizationManager, tx: Any, definition: TransactionDefinition): Mono<Void> =
            Mono.empty()
        override fun doCommit(manager: TransactionSynchronizationManager, status: GenericReactiveTransaction): Mono<Void> =
            Mono.fromRunnable { log += "commit" }
        override fun doRollback(manager: TransactionSynchronizationManager, status: GenericReactiveTransaction): Mono<Void> =
            Mono.fromRunnable { log += "rollback" }
    })

    @Test
    fun `movements are sent after the commit, in order`() = runBlocking<Unit> {
        transaction.executeAndAwait {
            submitter.send(event("1"))
            submitter.send(event("2"))
            log += "work done"
        }

        assertThat(log).containsExactly("work done", "commit", "sent 1", "sent 2")
    }

    @Test
    fun `a rolled back first leg leaves no movement`() {
        assertThatThrownBy {
            runBlocking {
                transaction.executeAndAwait {
                    submitter.send(event("1"))
                    throw IllegalStateException("second leg failed")
                }
            }
        }.hasMessageContaining("second leg failed")

        assertThat(log).containsExactly("rollback")
    }

    @Test
    fun `a failed send is retried off the caller's thread and does not fail the committed operation`() = runBlocking<Unit> {
        failures = 1
        transaction.executeAndAwait { submitter.send(event("1")) }

        assertThat(log).containsExactly("commit", "sent 1")
        assertThat(sendThreads).hasSize(2).noneMatch { it.startsWith(Thread.currentThread().name) }
    }

    @Test
    fun `without a transaction the movement is sent right away`() = runBlocking<Unit> {
        submitter.send(event("1"))

        assertThat(log).containsExactly("sent 1")
    }

    private fun event(id: String) = mockk<AccountingTransactionEvent> {
        every { txId } returns id
        every { userId } returns "customer"
        every { perspectivePartyId } returns "customer"
    }
}

package co.nilin.opex.accountant.app.listener

import co.nilin.opex.accountant.core.model.WithdrawStatus
import co.nilin.opex.accountant.core.model.WithdrawStatus.*
import co.nilin.opex.accountant.core.spi.UserWithdrawVolumePersister
import co.nilin.opex.accountant.ports.kafka.listener.inout.WithdrawRequestEvent
import io.mockk.coEvery
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList

class WithdrawVolumeCountingTest {

    @Test
    fun `a request that has not passed the OTP is not counted`() {
        assertThat(counted(REQUESTED to null)).isEmpty()
    }

    @Test
    fun `a completed customer withdrawal is counted once, at CREATED`() {
        assertThat(counted(REQUESTED to null, CREATED to "76", ACCEPTED to "76", DONE to "76"))
            .containsExactly(CREATED)
    }

    @Test
    fun `a rejected or canceled withdrawal is counted and then released`() {
        assertThat(counted(REQUESTED to null, CREATED to "76", REJECTED to "76"))
            .containsExactlyInAnyOrder(CREATED, REJECTED)
        assertThat(counted(REQUESTED to null, CREATED to "76", CANCELED to "76"))
            .containsExactlyInAnyOrder(CREATED, CANCELED)
    }

    @Test
    fun `a manual withdrawal only sends DONE and is counted there`() {
        assertThat(counted(DONE to null)).containsExactly(DONE)
    }

    private fun counted(vararg steps: Pair<WithdrawStatus, String?>): List<WithdrawStatus> {
        val recorded = CopyOnWriteArrayList<WithdrawStatus>()
        val volumes = mockk<UserWithdrawVolumePersister>()
        coEvery { volumes.update(any(), any(), any(), any(), any()) } answers { recorded.add(arg(4)); Unit }
        val listener = WithdrawRequestEventListener(volumes)
        steps.forEachIndexed { i, (status, requestTransactionId) ->
            listener.onEvent(
                WithdrawRequestEvent(
                    uuid = "customer", currency = "USDT", amount = BigDecimal("101"), status = status,
                    createDate = LocalDateTime.parse("2026-11-16T10:00:00"), requestTransactionId = requestTransactionId
                ), 0, i.toLong(), 0
            )
        }
        Thread.sleep(300) // the listener stores volumes on its own coroutine scope
        return recorded
    }
}

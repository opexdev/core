package co.nilin.opex.accountant.ports.kafka.listener.config

import co.nilin.opex.accountant.core.model.WithdrawStatus
import co.nilin.opex.accountant.ports.kafka.listener.consumer.WithdrawRequestKafkaListener
import co.nilin.opex.accountant.ports.kafka.listener.inout.WithdrawRequestEvent
import co.nilin.opex.accountant.ports.kafka.listener.spi.WithdrawRequestListener
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.test.EmbeddedKafkaBroker
import org.springframework.kafka.test.utils.ContainerTestUtils
import org.springframework.kafka.test.utils.KafkaTestUtils
import org.springframework.test.util.ReflectionTestUtils
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class UnreadableMessageTest {

    @Test
    fun `an unreadable withdrawal goes to the dead letter topic and the next one is processed`() {
        val broker = EmbeddedKafkaBroker(1, true, 1, "withdraw_request", "withdraw_request.DLT")
        broker.afterPropertiesSet()
        try {
            val config = AccountantKafkaConfig()
            ReflectionTestUtils.setField(config, "bootstrapServers", broker.brokersAsString)
            ReflectionTestUtils.setField(config, "groupId", "accountant")

            val received = LinkedBlockingQueue<WithdrawRequestEvent>()
            val listener = WithdrawRequestKafkaListener()
            listener.addListener(object : WithdrawRequestListener {
                override fun id() = "test"
                override fun onEvent(event: WithdrawRequestEvent, partition: Int, offset: Long, timestamp: Long) {
                    received.add(event)
                }
            })
            val container = config.withdrawRequestListenerContainer(
                listener,
                config.withdrawRequestKafkaTemplate(config.withdrawRequestProducerFactory()),
                config.withdrawRequestConsumerFactory(config.consumerConfigs())
            )
            container.start()
            ContainerTestUtils.waitForAssignment(container, 1)

            val unreadable = message("SOME_FUTURE_STATUS")
            send(broker, unreadable)
            send(broker, message("CREATED"))

            val next = received.poll(20, TimeUnit.SECONDS)
            assertThat(next?.status).isEqualTo(WithdrawStatus.CREATED)
            assertThat(next?.requestTransactionId).isEqualTo("76")

            val consumer = DefaultKafkaConsumerFactory(
                KafkaTestUtils.consumerProps("dlt-check", "true", broker), StringDeserializer(), StringDeserializer()
            ).createConsumer()
            consumer.use {
                broker.consumeFromAnEmbeddedTopic(it, "withdraw_request.DLT")
                assertThat(KafkaTestUtils.getSingleRecord(it, "withdraw_request.DLT", 20_000).value()).isEqualTo(unreadable)
            }
            container.stop()
        } finally {
            broker.destroy()
        }
    }

    private fun message(status: String) =
        """{"uuid":"customer","currency":"IRT","amount":1000000,"status":"$status","createDate":"2026-12-12T10:00:00","requestTransactionId":"76","note":null}"""

    private fun send(broker: EmbeddedKafkaBroker, json: String) {
        val template = KafkaTemplate(
            DefaultKafkaProducerFactory(KafkaTestUtils.producerProps(broker), StringSerializer(), StringSerializer())
        )
        val record = ProducerRecord<String, String>("withdraw_request", json)
        record.headers().add("__TypeId__", "withdrawRequestEvent".toByteArray())
        template.send(record).get(10, TimeUnit.SECONDS)
        template.destroy()
    }
}

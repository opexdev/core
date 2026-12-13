package co.nilin.opex.accountant.ports.kafka.listener.config

import co.nilin.opex.accountant.core.inout.KycLevelUpdatedEvent
import co.nilin.opex.accountant.ports.kafka.listener.consumer.*
import co.nilin.opex.accountant.ports.kafka.listener.inout.DepositEvent
import co.nilin.opex.accountant.ports.kafka.listener.inout.FinancialActionResponseEvent
import co.nilin.opex.accountant.ports.kafka.listener.inout.WithdrawRequestEvent
import co.nilin.opex.matching.engine.core.eventh.events.CoreEvent
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.core.*
import org.springframework.kafka.listener.*
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer
import org.springframework.kafka.support.serializer.JsonDeserializer
import org.springframework.kafka.support.serializer.JsonSerializer
import org.springframework.util.backoff.FixedBackOff
import java.util.regex.Pattern

@Configuration
class AccountantKafkaConfig {

    @Value("\${spring.kafka.bootstrap-servers}")
    private lateinit var bootstrapServers: String

    @Value("\${spring.kafka.consumer.group-id}")
    private lateinit var groupId: String

    @Bean("consumerConfig")
    fun consumerConfigs(): Map<String, Any> {
        return mapOf(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to bootstrapServers,
            ConsumerConfig.GROUP_ID_CONFIG to groupId,
            ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
            // Hands an unreadable message to the error handler (dead letter topic) instead of retrying it forever
            ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG to ErrorHandlingDeserializer::class.java,
            ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS to JsonDeserializer::class.java,
            JsonDeserializer.TRUSTED_PACKAGES to "co.nilin.opex.*",
            JsonDeserializer.TYPE_MAPPINGS to "order_request_event:co.nilin.opex.accountant.ports.kafka.listener.inout.OrderRequestEvent,order_request_submit:co.nilin.opex.accountant.ports.kafka.listener.inout.OrderSubmitRequestEvent,order_request_cancel:co.nilin.opex.accountant.ports.kafka.listener.inout.OrderCancelRequestEvent,kyc_level_updated_event:co.nilin.opex.accountant.core.inout.KycLevelUpdatedEvent,fiAction_response_event:co.nilin.opex.accountant.ports.kafka.listener.inout.FinancialActionResponseEvent,withdrawRequestEvent:co.nilin.opex.accountant.ports.kafka.listener.inout.WithdrawRequestEvent,depositEvent:co.nilin.opex.accountant.ports.kafka.listener.inout.DepositEvent"
        )
    }

    private fun deadLetterProducerConfigs(valueSerializer: Class<*>): Map<String, Any> {
        return mapOf(
            ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to bootstrapServers,
            ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG to StringSerializer::class.java,
            ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG to valueSerializer
        )
    }

    // Unreadable messages reach the dead letter topic as their original bytes
    @Bean("deadLetterBytesKafkaTemplate")
    fun deadLetterBytesKafkaTemplate(): KafkaTemplate<String, ByteArray> {
        return KafkaTemplate(DefaultKafkaProducerFactory(deadLetterProducerConfigs(ByteArraySerializer::class.java)))
    }

    @Bean("accountantConsumerFactory")
    fun consumerFactory(@Qualifier("consumerConfig") consumerConfigs: Map<String, Any?>): ConsumerFactory<String, CoreEvent> {
        return DefaultKafkaConsumerFactory(consumerConfigs)
    }

    @Bean("KycConsumerFactory")
    fun kycConsumerFactory(@Qualifier("consumerConfig") consumerConfigs: Map<String, Any?>): ConsumerFactory<String, KycLevelUpdatedEvent> {
        return DefaultKafkaConsumerFactory(consumerConfigs)
    }

    @Bean("faResponseConsumerFactory")
    fun faResponseConsumerFactory(@Qualifier("consumerConfig") consumerConfigs: Map<String, Any?>): ConsumerFactory<String, FinancialActionResponseEvent> {
        return DefaultKafkaConsumerFactory(consumerConfigs)
    }

    @Bean("withdrawRequestConsumerFactory")
    fun withdrawRequestConsumerFactory(@Qualifier("consumerConfig") consumerConfigs: Map<String, Any?>): ConsumerFactory<String, WithdrawRequestEvent> {
        return DefaultKafkaConsumerFactory(consumerConfigs)
    }

    @Bean("depositConsumerFactory")
    fun depositConsumerFactory(@Qualifier("consumerConfig") consumerConfigs: Map<String, Any?>): ConsumerFactory<String, DepositEvent> {
        return DefaultKafkaConsumerFactory(consumerConfigs)
    }

    @Bean("tradeKafkaListenerContainer")
    @ConditionalOnBean(TradeKafkaListener::class)
    fun tradeListenerContainer(
        tradeListener: TradeKafkaListener,
        @Qualifier("accountantEventKafkaTemplate") template: KafkaTemplate<String?, CoreEvent>,
        @Qualifier("accountantConsumerFactory") consumerFactory: ConsumerFactory<String, CoreEvent>
    ): ConcurrentMessageListenerContainer<String, CoreEvent> {
        val containerProps = ContainerProperties(Pattern.compile("trades_.*"))
        containerProps.messageListener = tradeListener
        val container = ConcurrentMessageListenerContainer(consumerFactory, containerProps)
        container.setBeanName("TradeKafkaListenerContainer")
        container.commonErrorHandler = createConsumerErrorHandler(template, "trades.DLT")
        return container
    }

    @Bean("eventKafkaListenerContainer")
    @ConditionalOnBean(EventKafkaListener::class)
    fun eventListenerContainer(
        eventListener: EventKafkaListener,
        @Qualifier("accountantEventKafkaTemplate") template: KafkaTemplate<String?, CoreEvent>,
        @Qualifier("accountantConsumerFactory") consumerFactory: ConsumerFactory<String, CoreEvent>
    ): ConcurrentMessageListenerContainer<String, CoreEvent> {
        val containerProps = ContainerProperties(Pattern.compile("events_.*"))
        containerProps.messageListener = eventListener
        val container = ConcurrentMessageListenerContainer(consumerFactory, containerProps)
        container.setBeanName("EventKafkaListenerContainer")
        container.commonErrorHandler = createConsumerErrorHandler(template, "events.DLT")
        return container
    }

    @Bean("orderKafkaListenerContainer")
    @ConditionalOnBean(OrderKafkaListener::class)
    fun orderListenerContainer(
        orderListener: OrderKafkaListener,
        @Qualifier("accountantEventKafkaTemplate") template: KafkaTemplate<String?, CoreEvent>,
        @Qualifier("accountantConsumerFactory") consumerFactory: ConsumerFactory<String, CoreEvent>
    ): ConcurrentMessageListenerContainer<String, CoreEvent> {
        val containerProps = ContainerProperties(Pattern.compile("orders_.*"))
        containerProps.messageListener = orderListener
        val container = ConcurrentMessageListenerContainer(consumerFactory, containerProps)
        container.setBeanName("OrderKafkaListenerContainer")
        container.commonErrorHandler = createConsumerErrorHandler(template, "orders.DLT")
        return container
    }

    @Bean("tempEventKafkaListenerContainer")
    @ConditionalOnBean(TempEventKafkaListener::class)
    fun tempEventListenerContainer(
        eventListener: TempEventKafkaListener,
        @Qualifier("accountantEventKafkaTemplate") template: KafkaTemplate<String?, CoreEvent>,
        @Qualifier("accountantConsumerFactory") consumerFactory: ConsumerFactory<String, CoreEvent>
    ): ConcurrentMessageListenerContainer<String, CoreEvent> {
        val containerProps = ContainerProperties(Pattern.compile("tempevents"))
        containerProps.messageListener = eventListener
        val container = ConcurrentMessageListenerContainer(consumerFactory, containerProps)
        container.setBeanName("TempEventKafkaListenerContainer")
        container.commonErrorHandler = createConsumerErrorHandler(template, "tempevents.DLT")
        return container
    }

    @Bean("faResponseKafkaListenerContainer")
    @ConditionalOnBean(FAResponseKafkaListener::class)
    fun faResponseListenerContainer(
        eventListener: FAResponseKafkaListener,
        @Qualifier("faResponseConsumerFactory") consumerFactory: ConsumerFactory<String, FinancialActionResponseEvent>
    ): ConcurrentMessageListenerContainer<String, FinancialActionResponseEvent> {
        val containerProps = ContainerProperties(Pattern.compile("fiAction_response"))
        containerProps.messageListener = eventListener
        val container = ConcurrentMessageListenerContainer(consumerFactory, containerProps)
        container.setBeanName("FAResponseKafkaListenerContainer")
        return container
    }

    @Bean("kycLevelUpdatedProducerFactory")
    fun kycLevelUpdatedProducerFactory(): ProducerFactory<String, KycLevelUpdatedEvent> {
        return DefaultKafkaProducerFactory(deadLetterProducerConfigs(JsonSerializer::class.java))
    }

    @Bean("kycLevelUpdatedKafkaTemplate")
    fun kycLevelUpdatedKafkaTemplate(@Qualifier("kycLevelUpdatedProducerFactory") producerFactory: ProducerFactory<String, KycLevelUpdatedEvent>): KafkaTemplate<String, KycLevelUpdatedEvent> {
        return KafkaTemplate(producerFactory)
    }

    @Bean("kycLevelUpdatedKafkaListenerContainer")
    @ConditionalOnBean(KycLevelUpdatedKafkaListener::class)
    fun kycListenerContainer(
        listener: KycLevelUpdatedKafkaListener,
        @Qualifier("kycLevelUpdatedKafkaTemplate") template: KafkaTemplate<String, KycLevelUpdatedEvent>,
        @Qualifier("KycConsumerFactory") consumerFactory: ConsumerFactory<String, KycLevelUpdatedEvent>
    ): ConcurrentMessageListenerContainer<String, KycLevelUpdatedEvent> {
        val containerProps = ContainerProperties(Pattern.compile("kyc_level_updated"))
        containerProps.messageListener = listener
        val container = ConcurrentMessageListenerContainer(consumerFactory, containerProps)
        container.setBeanName("KycLevelUpdatedKafkaListenerContainer")
        container.commonErrorHandler = createConsumerErrorHandler(template, "kyc_level_updated.DLT")
        return container
    }

    @Bean("withdrawRequestProducerFactory")
    fun withdrawRequestProducerFactory(): ProducerFactory<String, WithdrawRequestEvent> {
        return DefaultKafkaProducerFactory(deadLetterProducerConfigs(JsonSerializer::class.java))
    }

    @Bean("withdrawRequestKafkaTemplate")
    fun withdrawRequestKafkaTemplate(@Qualifier("withdrawRequestProducerFactory") producerFactory: ProducerFactory<String, WithdrawRequestEvent>): KafkaTemplate<String, WithdrawRequestEvent> {
        return KafkaTemplate(producerFactory)
    }

    @Bean("withdrawRequestKafkaListenerContainer")
    @ConditionalOnBean(WithdrawRequestKafkaListener::class)
    fun withdrawRequestListenerContainer(
        listener: WithdrawRequestKafkaListener,
        @Qualifier("withdrawRequestKafkaTemplate") template: KafkaTemplate<String, WithdrawRequestEvent>,
        @Qualifier("withdrawRequestConsumerFactory") consumerFactory: ConsumerFactory<String, WithdrawRequestEvent>
    ): ConcurrentMessageListenerContainer<String, WithdrawRequestEvent> {
        val containerProps = ContainerProperties(Pattern.compile("withdraw_request"))
        containerProps.messageListener = listener
        val container = ConcurrentMessageListenerContainer(consumerFactory, containerProps)
        container.setBeanName("WithdrawRequestKafkaListenerContainer")
        container.commonErrorHandler = createConsumerErrorHandler(template, "withdraw_request.DLT")
        return container
    }

    @Bean("depositProducerFactory")
    fun depositProducerFactory(): ProducerFactory<String, DepositEvent> {
        return DefaultKafkaProducerFactory(deadLetterProducerConfigs(JsonSerializer::class.java))
    }

    @Bean("depositKafkaTemplate")
    fun depositKafkaTemplate(@Qualifier("depositProducerFactory") producerFactory: ProducerFactory<String, DepositEvent>): KafkaTemplate<String, DepositEvent> {
        return KafkaTemplate(producerFactory)
    }

    @Bean("depositKafkaListenerContainer")
    @ConditionalOnBean(DepositKafkaListener::class)
    fun depositListenerContainer(
        listener: DepositKafkaListener,
        @Qualifier("depositKafkaTemplate") template: KafkaTemplate<String, DepositEvent>,
        @Qualifier("depositConsumerFactory") consumerFactory: ConsumerFactory<String, DepositEvent>
    ): ConcurrentMessageListenerContainer<String, DepositEvent> {
        val containerProps = ContainerProperties(Pattern.compile("deposit"))
        containerProps.messageListener = listener
        val container = ConcurrentMessageListenerContainer(consumerFactory, containerProps)
        container.setBeanName("DepositKafkaListenerContainer")
        container.commonErrorHandler = createConsumerErrorHandler(template, "deposit.DLT")
        return container
    }

    private fun createConsumerErrorHandler(kafkaTemplate: KafkaTemplate<*, *>, dltTopic: String): CommonErrorHandler {
        val templates = linkedMapOf<Class<*>, KafkaOperations<*, *>>(
            ByteArray::class.java to deadLetterBytesKafkaTemplate(),
            Any::class.java to kafkaTemplate
        )
        val recoverer = DeadLetterPublishingRecoverer(templates) { cr, _ ->
            cr.headers().add("dlt-origin-module", "ACCOUNTANT".toByteArray())
            TopicPartition(dltTopic, cr.partition())
        }
        return DefaultErrorHandler(recoverer, FixedBackOff(5_000, 20))
    }
}
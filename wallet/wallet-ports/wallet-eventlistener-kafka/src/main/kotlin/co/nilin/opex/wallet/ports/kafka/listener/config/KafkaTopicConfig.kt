package co.nilin.opex.wallet.ports.kafka.listener.config

import org.apache.kafka.clients.admin.NewTopic
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.context.support.GenericApplicationContext
import org.springframework.kafka.config.TopicBuilder
import java.util.function.Supplier

@Configuration
@Profile("!otc")
class KafkaTopicConfig {

    @Autowired
    fun createTopics(applicationContext: GenericApplicationContext) {
        applicationContext.registerBean("topic_auth", NewTopic::class.java, Supplier {
            TopicBuilder.name("auth")
                .partitions(1)
                .replicas(1)
                .build()
        })
    }

    @Autowired
    fun withdrawRequestTopics(applicationContext: GenericApplicationContext) {
        applicationContext.registerBean("topic_withdrawRequest", NewTopic::class.java, Supplier {
            TopicBuilder.name("withdraw_request")
                .partitions(1)
                .replicas(1)
                .build()
        })

    }

    @Autowired
    fun depositTopics(applicationContext: GenericApplicationContext) {
        applicationContext.registerBean("topic_deposit", NewTopic::class.java, Supplier {
            TopicBuilder.name("deposit")
                .partitions(1)
                .replicas(1)
                .build()
        })
    }

    @Autowired
    fun swapTopics(applicationContext: GenericApplicationContext) {
        applicationContext.registerBean("topic_swap", NewTopic::class.java, Supplier {
            TopicBuilder.name("swap")
                .partitions(1)
                .replicas(1)
                .build()
        })
    }

    @Autowired
    fun accountingTransactionTopics(applicationContext: GenericApplicationContext) {
        applicationContext.registerBean("topic_accountingTransactions", NewTopic::class.java, Supplier {
            TopicBuilder.name("accounting_transactions")
                .partitions(1)
                .replicas(1)
                .build()
        })
    }

}
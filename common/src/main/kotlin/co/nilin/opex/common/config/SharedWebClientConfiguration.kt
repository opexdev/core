package co.nilin.opex.common.config

import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.web.reactive.function.client.ExchangeFilterFunction
import org.springframework.web.reactive.function.client.WebClient

@AutoConfiguration
class SharedWebClientConfiguration : BeanPostProcessor {
    override fun postProcessAfterInitialization(bean: Any, beanName: String): Any = when (bean) {
        is WebClient -> bean.mutate().filters(::configure).build()
        is WebClient.Builder -> bean.filters(::configure)
        else -> bean
    }

    companion object {
        private val traceFilter = HttpTraceFilter.propagate()

        fun builder(): WebClient.Builder = WebClient.builder().filters(::configure)

        private fun configure(filters: MutableList<ExchangeFilterFunction>) {
            filters.remove(traceFilter)
            filters.add(0, traceFilter)
        }
    }
}

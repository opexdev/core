package co.nilin.opex.price.app.config

import co.nilin.opex.common.security.opexErrorResponses
import co.nilin.opex.common.security.Permissions.Admin
import co.nilin.opex.common.security.ReactiveCustomJwtConverter
import co.nilin.opex.common.security.perm
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpMethod
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity
import org.springframework.security.config.web.server.ServerHttpSecurity
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder
import org.springframework.security.web.server.SecurityWebFilterChain
import org.springframework.web.reactive.function.client.WebClient

@EnableWebFluxSecurity
@Configuration
class SecurityConfig {

    @Value("\${app.auth.cert-url}")
    private lateinit var certUrl: String

    @Bean
    fun springSecurityFilterChain(http: ServerHttpSecurity): SecurityWebFilterChain {
        return http
            .csrf { it.disable() }
            .authorizeExchange {
                it.pathMatchers("/actuator/**").permitAll()
                    .pathMatchers(HttpMethod.GET, "/admin/**", "/prices/**").hasAuthority(perm(Admin.PRICE_READ))
                    .pathMatchers(HttpMethod.POST, "/prices/history", "/prices/*/history","/prices/at").hasAuthority(perm(Admin.PRICE_READ))
                    .pathMatchers("/admin/**", "/prices/**").hasAuthority(perm(Admin.PRICE_WRITE))
                    .anyExchange().permitAll()
            }
            .oauth2ResourceServer {
                it.jwt { jwt ->
                    jwt.jwtAuthenticationConverter(ReactiveCustomJwtConverter())
                }
            }
            .opexErrorResponses()
            .build()
    }

    @Bean
    fun reactiveJwtDecoder(): ReactiveJwtDecoder {
        return NimbusReactiveJwtDecoder.withJwkSetUri(certUrl)
            .webClient(WebClient.create())
            .build()
    }
}
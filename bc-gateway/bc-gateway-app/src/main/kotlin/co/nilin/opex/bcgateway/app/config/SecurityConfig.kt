package co.nilin.opex.bcgateway.app.config

import co.nilin.opex.common.security.opexErrorResponses
import co.nilin.opex.bcgateway.app.utils.AudienceValidator
import co.nilin.opex.bcgateway.app.utils.hasRoleAndLevel
import co.nilin.opex.common.security.Permissions.Admin
import co.nilin.opex.common.security.ReactiveCustomJwtConverter
import co.nilin.opex.common.security.perm
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Profile
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity
import org.springframework.security.config.web.server.ServerHttpSecurity
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder
import org.springframework.security.web.server.SecurityWebFilterChain
import org.springframework.web.reactive.function.client.WebClient

@EnableWebFluxSecurity
class SecurityConfig(private val webClient: WebClient) {

    @Value("\${app.auth.cert-url}")
    private lateinit var certUrl: String
    @Value("\${app.auth.iss-url}")
    private lateinit var issUrl: String

    @Bean
    @Profile("!otc")
    fun springSecurityFilterChain(http: ServerHttpSecurity): SecurityWebFilterChain? {
        http.csrf().disable()
            .authorizeExchange()
            .pathMatchers("/actuator/**").permitAll()
            .pathMatchers("/swagger-ui/**").permitAll()
            .pathMatchers("/swagger-resources/**").permitAll()
            // called without a token by the chain scanner
            .pathMatchers("/wallet-sync/**").permitAll()
            .pathMatchers("/currency/**").permitAll()
            .pathMatchers("/filter/**").authenticated()
            .pathMatchers(HttpMethod.POST, "/admin/address/assignments/search", "/admin/address/reserved/search")
            .hasAuthority(perm(Admin.ADDRESS_READ))
            .pathMatchers(HttpMethod.GET, "/admin/address/**").hasAuthority(perm(Admin.ADDRESS_READ))
            .pathMatchers("/admin/address/**", "/admin/addresses").hasAuthority(perm(Admin.ADDRESS_WRITE))
            .pathMatchers("/admin/**").hasAuthority(perm(Admin.GATEWAY_WRITE))
            // called by api without a user token; the gateway checks deposit:crypto before it gets here
            .pathMatchers("/v1/address/assign").permitAll()
            .pathMatchers(HttpMethod.PUT, "/v1/address").hasAuthority(perm(Admin.ADDRESS_WRITE))
            .pathMatchers("/deposit/**").permitAll()
            .pathMatchers("/addresses/**").hasAuthority(perm(Admin.ADDRESS_READ))
            .pathMatchers("/scanner/**").permitAll()
            .pathMatchers(HttpMethod.POST, "/crypto-currency/*/gateway").hasAuthority(perm(Admin.GATEWAY_WRITE))
            .pathMatchers(HttpMethod.PUT, "/crypto-currency/*/gateway/*").hasAuthority(perm(Admin.GATEWAY_WRITE))
            .pathMatchers(HttpMethod.DELETE, "/crypto-currency/*/gateway/*").hasAuthority(perm(Admin.GATEWAY_WRITE))
            .pathMatchers("/crypto-currency/**").permitAll()
            .pathMatchers("/currency/**").permitAll()
            .pathMatchers("/omni-balance/bc/**").hasAuthority(perm(Admin.WALLET_READ))
            .pathMatchers("/actuator/**").permitAll()
            .pathMatchers("/scanner/**").permitAll()
            .pathMatchers(HttpMethod.GET,"/v1/address/*/holder").permitAll()
            .anyExchange().authenticated()
            .and()
            .oauth2ResourceServer()
            .jwt { it.jwtAuthenticationConverter(ReactiveCustomJwtConverter()) }
        return http.opexErrorResponses().build()
    }


    @Bean
    @Profile("otc")
    fun otcSpringSecurityFilterChain(http: ServerHttpSecurity): SecurityWebFilterChain? {
        http.csrf().disable()
            .authorizeExchange()
            .pathMatchers("/actuator/**").permitAll()
            .pathMatchers("/swagger-ui/**").permitAll()
            .pathMatchers(HttpMethod.PUT, "/v1/address").hasRoleAndLevel("Admin")
            .pathMatchers("/swagger-resources/**").permitAll()
            .pathMatchers("/admin/**").hasRoleAndLevel("Admin")
            .pathMatchers("/wallet-sync/**").hasRoleAndLevel("System")
            .pathMatchers(HttpMethod.GET, "/crypto-currency/chain", "/crypto-currency/chain/{name}").permitAll()
            .pathMatchers(HttpMethod.POST, "/crypto-currency/*/gateway").hasRoleAndLevel("Admin")
            .pathMatchers(HttpMethod.PUT, "/crypto-currency/*/gateway/*").hasRoleAndLevel("Admin")
            .pathMatchers(HttpMethod.DELETE, "/crypto-currency/*/gateway/*").hasRoleAndLevel("Admin")
            .pathMatchers("/crypto-currency/**").hasRoleAndLevel("System")
            .pathMatchers("/omni-balance/bc/**").hasRoleAndLevel("Admin")
            .pathMatchers("/actuator/**").permitAll()
            .pathMatchers("/scanner/**").permitAll()
            .anyExchange().authenticated()
            .and()
            .oauth2ResourceServer()
            .jwt()
        return http.opexErrorResponses().build()
    }



    @Bean
    @Profile("!otc")
    @Throws(Exception::class)
    fun reactiveJwtDecoder(): ReactiveJwtDecoder? {
        val decoder = NimbusReactiveJwtDecoder.withJwkSetUri(certUrl)
            .webClient(WebClient.create())
            .build()
        val issuerValidator = JwtValidators.createDefaultWithIssuer(issUrl)
        val audienceValidator = AudienceValidator(
            setOf(
                "ios-app",
                "web-app",
                "android-app",
                "opex-api-key"
            )
        )
        decoder.setJwtValidator(
            DelegatingOAuth2TokenValidator(
                issuerValidator,
                audienceValidator
            )
        )
        return decoder
    }


    @Bean
    @Profile("otc")
    @Throws(Exception::class)
    fun otcReactiveJwtDecoder(): ReactiveJwtDecoder? {
        return NimbusReactiveJwtDecoder.withJwkSetUri(certUrl)
            .webClient(WebClient.create())
            .build()
    }

}

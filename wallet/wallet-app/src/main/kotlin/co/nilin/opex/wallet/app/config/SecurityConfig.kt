package co.nilin.opex.wallet.app.config

import co.nilin.opex.common.security.opexErrorResponses
import co.nilin.opex.common.security.Permissions
import co.nilin.opex.common.security.Permissions.Admin
import co.nilin.opex.common.security.Permissions.Service
import co.nilin.opex.common.security.Permissions.User
import co.nilin.opex.common.security.ReactiveCustomJwtConverter
import co.nilin.opex.common.security.perm
import co.nilin.opex.common.security.perms
import co.nilin.opex.wallet.app.utils.AudienceValidator
import co.nilin.opex.wallet.app.utils.hasRoleAndLevel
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
@Profile("!test")
class SecurityConfig {

    @Value("\${app.auth.cert-url}")
    private lateinit var certUrl: String

    @Value("\${app.auth.iss-url}")
    private lateinit var issUrl: String

    @Bean
    @Profile("!otc")
    fun springSecurityFilterChain(http: ServerHttpSecurity): SecurityWebFilterChain? {
        http.csrf().disable()
            .authorizeExchange()
            .pathMatchers("/v1/deposit/webhook").permitAll()
            .pathMatchers(HttpMethod.POST, "/internal/action-limits/*/usage").permitAll() // block in nginx
            .pathMatchers(HttpMethod.POST, "/internal/action-limits/*/usage/reset/*").permitAll() // block in nginx
            .pathMatchers("/balanceOf/**").authenticated()
            .pathMatchers("/owner/**").authenticated()
            .pathMatchers("/currency/localization/**").hasAuthority(perm(Admin.CURRENCY_WRITE))
            .pathMatchers("/offchain-gateway/**").hasAuthority(perm(Admin.GATEWAY_WRITE))
            .pathMatchers(HttpMethod.GET, "/currency/**").permitAll()
            .pathMatchers("/currency/*/gateway/**", "/currency/gateway/**").hasAuthority(perm(Admin.GATEWAY_WRITE))
            .pathMatchers("/currency/**").hasAuthority(perm(Admin.CURRENCY_WRITE))
            .pathMatchers("/manually/**").hasAnyAuthority(*perms(Admin.MANUAL_DEPOSIT_WRITE, Admin.MANUAL_WITHDRAW_WRITE))
            // the exact withdraw permission (crypto/fiat) is checked in WithdrawService
            .pathMatchers("/withdraw/history/**").authenticated()
            .pathMatchers("/withdraw").authenticated()
            .pathMatchers("/withdraw/**").authenticated()
            .pathMatchers("/transaction/**").authenticated()
            .pathMatchers("/admin/v2/transaction/**").hasAuthority(perm(Admin.TRANSACTION_READ))
            .pathMatchers("/admin/v1/swap/history").hasAuthority(perm(Admin.TRANSACTION_READ))
            .pathMatchers("/admin/v1/transfer/**").hasAuthority(perm(Admin.TRANSFER_WRITE))
            .pathMatchers("/admin/withdraw/manually/**", "/admin/withdraw/impersonate").hasAuthority(perm(Admin.MANUAL_WITHDRAW_WRITE))
            .pathMatchers(HttpMethod.POST, "/admin/withdraw/*/accept", "/admin/withdraw/*/reject")
            .hasAuthority(perm(Admin.WITHDRAW_APPROVE))
            .pathMatchers(HttpMethod.POST, "/admin/withdraw/*/done").hasAuthority(perm(Admin.WITHDRAW_SETTLE))
            .pathMatchers("/admin/withdraw/history").hasAnyAuthority(*perms(Admin.WITHDRAW_READ, Admin.TRANSACTION_READ))
            .pathMatchers("/admin/withdraw/**").hasAuthority(perm(Admin.WITHDRAW_READ))
            .pathMatchers("/admin/deposit/manually/**").hasAuthority(perm(Admin.MANUAL_DEPOSIT_WRITE))
            .pathMatchers("/admin/deposit/history").hasAnyAuthority(*perms(Admin.DEPOSIT_READ, Admin.TRANSACTION_READ))
            .pathMatchers("/admin/deposit/search").hasAuthority(perm(Admin.DEPOSIT_READ))
            .pathMatchers("/admin/deposit/terminal/**", "/admin/terminal/**").hasAuthority(perm(Admin.GATEWAY_WRITE))
            .pathMatchers(HttpMethod.POST, "/admin/voucher/sell").hasAuthority(perm(Admin.VOUCHER_WRITE))
            .pathMatchers("/admin/voucher/**").hasAuthority(perm(Admin.VOUCHER_READ))
            // admin endpoints without a mapping above are super-admin only
            .pathMatchers("/admin/**").hasAuthority(perm(Permissions.ALL))
            .pathMatchers("/stats/total-assets/**").permitAll()
            .pathMatchers("/stats/detail-assets/**").permitAll()
            .pathMatchers("/stats/balance/**").authenticated()
            .pathMatchers("/stats/**").hasAuthority(perm(Admin.WALLET_READ))
            .pathMatchers("/actuator/**").permitAll()
            .pathMatchers(HttpMethod.GET, "/storage/**").hasAuthority(perm(Admin.STORAGE_READ))
            .pathMatchers("/storage/**").hasAuthority(perm(Admin.STORAGE_WRITE))
            // internal, reached only from inside the network
            .pathMatchers("/deposit/**").permitAll()
            .pathMatchers("/internal/deposit/**").permitAll()
            .pathMatchers("/internal/otc/**").permitAll()
            .pathMatchers("/payment/internal/**").permitAll()
            .pathMatchers("/inquiry/**").permitAll()
            .pathMatchers("/v2/transfer/**").permitAll()
            .pathMatchers("/voucher/**").hasAuthority(perm(User.VOUCHER_REDEEM))
            //otc
            .pathMatchers(HttpMethod.GET, "/otc/**").permitAll()
            .pathMatchers(HttpMethod.PUT, "/otc/rate").hasAnyAuthority(*perms(Admin.OTC_WRITE, Service.OTC_RATE_WRITE))
            .pathMatchers("/otc/**").hasAuthority(perm(Admin.OTC_WRITE))
            .anyExchange().authenticated()
            .and()
            .oauth2ResourceServer()
            .jwt { it.jwtAuthenticationConverter(ReactiveCustomJwtConverter()) }
        return http.opexErrorResponses().build()
    }


    @Bean
    @Profile("otc")
    fun decSpringSecurityFilterChain(http: ServerHttpSecurity): SecurityWebFilterChain? {
        //todo
        //.pathMatchers("/payment/internal/**").permitAll()

        http.csrf().disable()
            .authorizeExchange()
//                .pathMatchers("/transaction/**").hasAuthority("SCOPE_trust")
            .pathMatchers("/v1/deposit/webhook").permitAll()
            .pathMatchers(HttpMethod.POST, "/internal/action-limits/*/usage").permitAll() // block in nginx
            .pathMatchers(HttpMethod.POST, "/internal/action-limits/*/usage/reset/*").permitAll() // block in nginx
            .pathMatchers("/admin/**").hasRoleAndLevel("Admin")
            .pathMatchers(HttpMethod.PUT, "/otc/**").hasRoleAndLevel("Admin")
            .pathMatchers(HttpMethod.POST, "/otc/**").hasRoleAndLevel("Admin")
            .pathMatchers(HttpMethod.DELETE, "/otc/**").hasRoleAndLevel("Admin")
            .pathMatchers(HttpMethod.PUT, "/currency/**").hasRoleAndLevel("Admin")
            .pathMatchers(HttpMethod.POST, "/currency/**").hasRoleAndLevel("Admin")
            .pathMatchers(HttpMethod.DELETE, "/currency/**").hasRoleAndLevel("Admin")
            .pathMatchers("/manually/**").hasRoleAndLevel("Admin")
            .pathMatchers("/deposit/**").hasRoleAndLevel("System")
            .pathMatchers("/internal/deposit/**").hasRoleAndLevel("System")
            .pathMatchers("/withdraw/history/**").authenticated()
            .pathMatchers("/withdraw").hasRoleAndLevel("user", "Trusted")
            .pathMatchers("/withdraw/**").hasRoleAndLevel("user", "Trusted")
            .pathMatchers(HttpMethod.GET, "/otc/**").permitAll()
            .pathMatchers(HttpMethod.GET, "/currency/**").permitAll()
            .pathMatchers("/stats/**").hasRoleAndLevel("Admin")
            .pathMatchers("/actuator/**").permitAll()
            .pathMatchers("/storage/**").hasRoleAndLevel("Admin")
            .anyExchange().authenticated()
            .and()
            .oauth2ResourceServer()
            .jwt()
        return http.opexErrorResponses().build()
    }


    @Bean
    @Profile("otc")
    @Throws(Exception::class)
    fun otcReactiveJwtDecoder(): ReactiveJwtDecoder? {
        return NimbusReactiveJwtDecoder.withJwkSetUri(certUrl)
            .webClient(WebClient.create())
            .build()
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


}

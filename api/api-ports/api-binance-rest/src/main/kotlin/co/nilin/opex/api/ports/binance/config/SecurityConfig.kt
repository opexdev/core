package co.nilin.opex.api.ports.binance.config

import co.nilin.opex.common.security.opexErrorResponses
import co.nilin.opex.api.core.spi.APIKeyFilter
import co.nilin.opex.api.ports.binance.util.AudienceValidator
import co.nilin.opex.common.security.Permissions
import co.nilin.opex.common.security.Permissions.Admin
import co.nilin.opex.common.security.Permissions.Service
import co.nilin.opex.common.security.Permissions.User
import co.nilin.opex.common.security.ReactiveCustomJwtConverter
import co.nilin.opex.common.security.StaleTokenWebFilter
import co.nilin.opex.common.security.TokenVersionStore
import co.nilin.opex.common.security.perm
import co.nilin.opex.common.security.perms
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import org.springframework.core.annotation.Order
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity
import org.springframework.security.config.web.server.SecurityWebFiltersOrder
import org.springframework.security.config.web.server.ServerHttpSecurity
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder
import org.springframework.security.web.server.SecurityWebFilterChain
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.server.WebFilter

@EnableWebFluxSecurity
@Configuration("binanceSecurityConfig")
class SecurityConfig(
    private val apiKeyFilter: APIKeyFilter,
    @Value("\${app.auth.cert-url}")
    private val certUrl: String,
    @Value("\${app.auth.iss-url}")
    private val issUrl: String,
    @Qualifier("keycloakWebClient") private val webClient: WebClient,
    private val tokenVersionStore: TokenVersionStore,
) {
    @Value("\${swagger.auth.enabled:false}")
    private var swaggerAuthEnabled: Boolean = false

    @Value("\${swagger.auth.authority:PERM_all}")
    private lateinit var swaggerAuthority: String

    @Bean
    @Order(0)
    fun swaggerSecurityFilterChain(http: ServerHttpSecurity): SecurityWebFilterChain {
        val swaggerPaths = arrayOf(
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/v3/api-docs",
            "/v3/api-docs/**",
            "/webjars/**"
        )

        return http
            .securityMatcher(ServerWebExchangeMatchers.pathMatchers(*swaggerPaths))
            .csrf { it.disable() }
            .authorizeExchange {
                if (swaggerAuthEnabled) {
                    it.anyExchange().hasAuthority(swaggerAuthority)
                } else {
                    it.anyExchange().permitAll()
                }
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
    @Order(1)
    fun preAuthSecurityChain(http: ServerHttpSecurity): SecurityWebFilterChain {
        return http
            .securityMatcher(
                ServerWebExchangeMatchers.pathMatchers(
                    "/opex/v1/oauth/protocol/openid-connect/token/resend-otp"
                )
            )
            .csrf { it.disable() }
            .authorizeExchange { it.anyExchange().authenticated() }
            .oauth2ResourceServer { it.jwt { jwt -> jwt.jwtDecoder(preAuthJwtDecoder()) } }
            .opexErrorResponses()
            .build()
    }

    // Reachable with either a full token or the restricted pre-auth token a
    // must-change-password login hands out
    @Bean
    @Order(2)
    fun changePasswordSecurityChain(http: ServerHttpSecurity): SecurityWebFilterChain {
        return http
            .securityMatcher(ServerWebExchangeMatchers.pathMatchers("/opex/v1/user/password/change/**"))
            .csrf { it.disable() }
            .authorizeExchange { it.anyExchange().authenticated() }
            .oauth2ResourceServer { it.jwt { jwt -> jwt.jwtDecoder(changePasswordJwtDecoder()) } }
            .addFilterBefore(StaleTokenWebFilter(tokenVersionStore), SecurityWebFiltersOrder.AUTHORIZATION)
            .opexErrorResponses()
            .build()
    }

    @Bean
    @Order(3)
    fun apiSecurityFilterChain(http: ServerHttpSecurity): SecurityWebFilterChain {

        return http.csrf { it.disable() }
            .authorizeExchange {
                it.pathMatchers("/actuator/**").permitAll()
                    .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                    .pathMatchers("/v1/rate-limit").hasAuthority(perm(Admin.API_KEY_WRITE))
                    .pathMatchers("/v2/api-docs").permitAll()
                    .pathMatchers("/v3/depth").permitAll()
                    .pathMatchers("/v3/trades").permitAll()
                    .pathMatchers("/v3/ticker/**").permitAll()
                    .pathMatchers("/v3/exchangeInfo").permitAll()
                    .pathMatchers("/v3/currencyInfo/**").permitAll()
                    .pathMatchers("/v3/klines").permitAll()
                    .pathMatchers("/socket").permitAll()
                    .pathMatchers("/v1/landing/**").permitAll()
                    .pathMatchers(HttpMethod.POST, "/v3/order").hasAuthority(perm(User.ORDER_CREATE))
                    // cancel
                    .pathMatchers(HttpMethod.DELETE, "/v3/order").hasAuthority(perm(User.ORDER_CREATE))

                    // Opex endpoints
                    .pathMatchers("/opex/v1/oauth/protocol/openid-connect/token/renew").authenticated()
                    .pathMatchers("/opex/v1/oauth/protocol/openid-connect/**").permitAll()
                    .pathMatchers("/opex/v1/oauth.***").permitAll()
                    .pathMatchers("/opex/v1/user/2fa/**").authenticated()
                    .pathMatchers(HttpMethod.POST, "/opex/v1/user/password/force-change").permitAll()
                    .pathMatchers("/opex/v1/user/password/**").authenticated()
                    .pathMatchers("/opex/v1/user/public/**").permitAll()
                    .pathMatchers("/opex/v1/user/update/**").permitAll()
                    .pathMatchers("/v1/deposit/webhook").permitAll()
                    .pathMatchers("/v1/otc/").permitAll()
                    .pathMatchers("/opex/v1/storage/**").permitAll()
                    .pathMatchers(HttpMethod.GET, "/opex/v1/referral/codes/commission-share-steps").permitAll()
                    .pathMatchers(HttpMethod.POST, "/opex/v1/referral/codes").hasAuthority(perm(User.REFERRAL_CREATE))
                    .pathMatchers("/opex/v1/referral/**").authenticated()
                    .pathMatchers(HttpMethod.POST, "/opex/v1/support/tickets").hasAuthority(perm(User.TICKET_CREATE))
                    .pathMatchers("/opex/v1/support/**").authenticated()
                    .pathMatchers("/opex/v1/web/config/**").permitAll()
                    .pathMatchers("/opex/v1/app/config/**").permitAll()
                    .pathMatchers("/opex/v1/user-level/config/**").permitAll()
                    .pathMatchers("/opex/v1/page-messages/**").permitAll()
                    .pathMatchers("/opex/v1/user/config/**").authenticated()

                    // Admin endpoints
                    .pathMatchers("/opex/v1/admin/transactions/**").hasAuthority(perm(Admin.TRANSACTION_READ))
                    .pathMatchers("/opex/v1/admin/wallet/**").hasAuthority(perm(Admin.WALLET_READ))
                    .pathMatchers("/opex/v1/admin/stats/**").hasAuthority(perm(Admin.STATS_READ))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/access").hasAuthority(perm(Admin.USER_ACCESS_READ))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/admin/access/invalidate-tokens").hasAuthority(perm(Admin.ROLE_WRITE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/user/*/access").hasAuthority(perm(Admin.USER_ACCESS_READ))
                    .pathMatchers("/opex/v1/admin/user/*/access/permissions").hasAuthority(perm(Admin.USER_ACCESS_WRITE))
                    .pathMatchers("/opex/v1/admin/user/*/access/roles/**").hasAuthority(perm(Admin.ROLE_WRITE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/user/*/security", "/opex/v1/admin/user/*/otp-settings").hasAuthority(perm(Admin.USER_READ))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/admin/user/natural-account/*/approve").hasAuthority(perm(Admin.KYC_APPROVE))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/admin/user/natural-account").hasAuthority(perm(Admin.USER_CREATE))
                    .pathMatchers("/opex/v1/admin/user/**").hasAuthority(perm(Admin.USER_WRITE))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/admin/profile/approval-requests").hasAuthority(perm(Admin.KYC_READ))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/profile/approval-request/**").hasAuthority(perm(Admin.KYC_READ))
                    .pathMatchers(HttpMethod.PUT, "/opex/v1/admin/profile/approval-request").hasAuthority(perm(Admin.KYC_APPROVE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/profile/**").hasAuthority(perm(Admin.USER_READ))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/admin/profile").hasAuthority(perm(Admin.USER_READ))
                    .pathMatchers("/opex/v1/admin/inquiry/**").hasAuthority(perm(Admin.INQUIRY_EXECUTE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/company/**").hasAuthority(perm(Admin.COMPANY_READ))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/admin/company/search").hasAuthority(perm(Admin.COMPANY_READ))
                    .pathMatchers("/opex/v1/admin/company/**").hasAuthority(perm(Admin.COMPANY_WRITE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/bank-account/**").hasAuthority(perm(Admin.BANK_ACCOUNT_READ))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/admin/bank-account/approval-requests").hasAuthority(perm(Admin.BANK_ACCOUNT_READ))
                    .pathMatchers(HttpMethod.PUT, "/opex/v1/admin/bank-account/approval-request").hasAuthority(perm(Admin.BANK_ACCOUNT_APPROVE))
                    .pathMatchers("/opex/v1/admin/bank-account/**").hasAuthority(perm(Admin.BANK_ACCOUNT_WRITE))
                    .pathMatchers("/opex/v1/admin/withdraw/manually/**", "/opex/v1/admin/withdraw/impersonate")
                    .hasAuthority(perm(Admin.MANUAL_WITHDRAW_WRITE))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/admin/withdraw/*/accept", "/opex/v1/admin/withdraw/*/reject")
                    .hasAuthority(perm(Admin.WITHDRAW_APPROVE))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/admin/withdraw/*/done").hasAuthority(perm(Admin.WITHDRAW_SETTLE))
                    .pathMatchers("/opex/v1/admin/deposit/manually/**").hasAuthority(perm(Admin.MANUAL_DEPOSIT_WRITE))
                    .pathMatchers("/opex/v1/admin/swap/**").hasAuthority(perm(Admin.TRANSFER_WRITE))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/admin/address/assignments/search", "/opex/v1/admin/address/reserved/search")
                    .hasAuthority(perm(Admin.ADDRESS_READ))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/address/**").hasAuthority(perm(Admin.ADDRESS_READ))
                    .pathMatchers("/opex/v1/admin/address/**").hasAuthority(perm(Admin.ADDRESS_WRITE))
                    .pathMatchers("/opex/v1/admin/currency/**").hasAuthority(perm(Admin.CURRENCY_WRITE))
                    .pathMatchers("/opex/v1/admin/terminal/**").hasAuthority(perm(Admin.GATEWAY_WRITE))
                    .pathMatchers("/opex/v1/admin/gateway/**").hasAuthority(perm(Admin.GATEWAY_WRITE))
                    .pathMatchers("/opex/v1/admin/*/gateway", "/opex/v1/admin/*/gateway/**").hasAuthority(perm(Admin.GATEWAY_WRITE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/price-management/**").hasAuthority(perm(Admin.PRICE_READ))
                    .pathMatchers("/opex/v1/admin/price-management/**").hasAuthority(perm(Admin.PRICE_WRITE))
                    .pathMatchers("/opex/v1/admin/user-level/**").hasAuthority(perm(Admin.LEVEL_CONFIG_WRITE))
                    .pathMatchers("/opex/v1/admin/app/config", "/opex/v1/admin/web/config").hasAuthority(perm(Admin.APP_CONFIG_WRITE))
                    .pathMatchers("/opex/v1/admin/page-messages/**").hasAuthority(perm(Admin.PAGE_MESSAGE_WRITE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/storage/**").hasAuthority(perm(Admin.STORAGE_READ))
                    .pathMatchers("/opex/v1/admin/storage/**").hasAuthority(perm(Admin.STORAGE_WRITE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/support/**").hasAuthority(perm(Admin.TICKET_READ))
                    .pathMatchers("/opex/v1/admin/support/**").hasAuthority(perm(Admin.TICKET_WRITE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/referral/**").hasAuthority(perm(Admin.REFERRAL_READ))
                    .pathMatchers("/opex/v1/admin/referral/**").hasAuthority(perm(Admin.REFERRAL_WRITE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/fiat-scanner/**").hasAuthority(perm(Admin.FIAT_SCANNER_READ))
                    .pathMatchers("/opex/v1/admin/fiat-scanner/**").hasAuthority(perm(Admin.FIAT_SCANNER_WRITE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/accounting-report/external-operations/**")
                    .hasAuthority(perm(Admin.EXTERNAL_OPERATION_READ))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/admin/accounting-report/external-operations")
                    .hasAuthority(perm(Admin.EXTERNAL_OPERATION_WRITE))
                    .pathMatchers(
                        HttpMethod.POST,
                        "/opex/v1/admin/accounting-report/external-operations/*/approve",
                        "/opex/v1/admin/accounting-report/external-operations/*/reverse"
                    ).hasAuthority(perm(Admin.EXTERNAL_OPERATION_APPROVE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/admin/accounting-report/**").hasAuthority(perm(Admin.ACCOUNTING_REPORT_READ))
                    // Admin endpoints without a mapping above are super-admin only
                    .pathMatchers("/opex/v1/admin/**").hasAuthority(perm(Permissions.ALL))

                    // User endpoints
                    .pathMatchers("/opex/v1/deposit/**").hasAnyAuthority(*perms(User.DEPOSIT_CRYPTO, User.DEPOSIT_FIAT))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/wallet/deposit/address").hasAuthority(perm(User.DEPOSIT_CRYPTO))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/order").hasAuthority(perm(User.ORDER_CREATE))
                    // cancel
                    .pathMatchers(HttpMethod.PUT, "/opex/v1/order").hasAuthority(perm(User.ORDER_CREATE))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/swap/**").hasAuthority(perm(User.SWAP_CREATE))
                    // crypto vs fiat is decided by the gateway, so wallet checks the exact permission
                    .pathMatchers(HttpMethod.GET, "/opex/v1/withdraw/recipient/*")
                    .hasAnyAuthority(*perms(User.WITHDRAW_CRYPTO, User.WITHDRAW_FIAT))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/withdraw/internal-address").hasAuthority(perm(User.WITHDRAW_CRYPTO))
                    .pathMatchers(HttpMethod.POST, "/opex/v1/withdraw", "/opex/v1/withdraw/*/otp/**")
                    .hasAnyAuthority(*perms(User.WITHDRAW_CRYPTO, User.WITHDRAW_FIAT))
                    .pathMatchers(HttpMethod.PUT, "/opex/v1/withdraw/*/cancel")
                    .hasAnyAuthority(*perms(User.WITHDRAW_CRYPTO, User.WITHDRAW_FIAT))
                    .pathMatchers("/opex/v1/voucher/**").hasAuthority(perm(User.VOUCHER_REDEEM))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/address-book/**").authenticated()
                    .pathMatchers("/opex/v1/address-book/**").hasAuthority(perm(User.ADDRESS_BOOK_WRITE))
                    .pathMatchers("/opex/v1/market/**").permitAll()
                    .pathMatchers("/opex/v1/analytics/users-detail-assets").permitAll()
                    .pathMatchers(HttpMethod.POST, "/v1/api-key").hasAuthority(perm(User.API_KEY_MANAGE))
                    .pathMatchers(HttpMethod.GET, "/v1/api-key", "/v1/api-key/*").hasAuthority(perm(Admin.API_KEY_READ))
                    .pathMatchers("/v1/api-key/**").hasAuthority(perm(Admin.API_KEY_WRITE))
                    .pathMatchers(HttpMethod.PUT, "/opex/v1/otc/rate")
                    .hasAnyAuthority(*perms(Admin.OTC_WRITE, Service.OTC_RATE_WRITE))
                    .pathMatchers(HttpMethod.GET, "/opex/v1/otc/**").permitAll()
                    .pathMatchers("/opex/v1/otc/**").hasAuthority(perm(Admin.OTC_WRITE))
                    .pathMatchers("/opex/v1/company").authenticated()
                    .pathMatchers(HttpMethod.GET, "/opex/v1/bank-account/**").authenticated()
                    .pathMatchers("/opex/v1/bank-account/**").hasAuthority(perm(User.BANK_ACCOUNT_WRITE))
                    .anyExchange().authenticated()
            }
            .addFilterBefore(apiKeyFilter as WebFilter, SecurityWebFiltersOrder.AUTHENTICATION)
            .oauth2ResourceServer { it.jwt { jwt -> jwt.jwtAuthenticationConverter(ReactiveCustomJwtConverter()) } }
            .addFilterBefore(StaleTokenWebFilter(tokenVersionStore), SecurityWebFiltersOrder.AUTHORIZATION)
            .opexErrorResponses()
            .build()
    }

    @Bean
    @Throws(Exception::class)
    @Primary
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

    @Bean("changePasswordJwtDecoder")
    @Throws(Exception::class)
    fun changePasswordJwtDecoder(): ReactiveJwtDecoder {
        val decoder = NimbusReactiveJwtDecoder.withJwkSetUri(certUrl)
            .webClient(webClient)
            .build()
        decoder.setJwtValidator(
            DelegatingOAuth2TokenValidator(
                JwtValidators.createDefaultWithIssuer(issUrl),
                AudienceValidator(
                    setOf(
                        "ios-app",
                        "web-app",
                        "android-app",
                        "opex-api-key",
                        "pre-auth-client",
                    )
                )
            )
        )
        return decoder
    }

    @Bean("preAuthJwtDecoder")
    @Throws(Exception::class)
    fun preAuthJwtDecoder(): ReactiveJwtDecoder? {
        val decoder = NimbusReactiveJwtDecoder.withJwkSetUri(certUrl)
            .webClient(webClient)
            .build()
        val issuerValidator = JwtValidators.createDefaultWithIssuer(issUrl)
        val audienceValidator = AudienceValidator(
            setOf(
                "pre-auth-client",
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

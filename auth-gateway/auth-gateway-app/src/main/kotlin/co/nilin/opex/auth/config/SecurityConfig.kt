package co.nilin.opex.auth.config

import co.nilin.opex.common.security.opexErrorResponses
import co.nilin.opex.auth.utils.AudienceValidator
import co.nilin.opex.common.security.Permissions
import co.nilin.opex.common.security.ReactiveCustomJwtConverter
import co.nilin.opex.common.security.StaleTokenWebFilter
import co.nilin.opex.common.security.TokenVersionStore
import co.nilin.opex.common.security.perm
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import org.springframework.core.annotation.Order
import org.springframework.http.HttpMethod
import org.springframework.security.config.Customizer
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

@EnableWebFluxSecurity
@Configuration
class SecurityConfig(
    @Qualifier("keycloakWebClient") private val webClient: WebClient,
    private val keycloakConfig: KeycloakConfig,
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
            .oauth2ResourceServer { it.jwt(Customizer.withDefaults()) }
            .opexErrorResponses()
            .build()
    }

    @Bean
    @Order(1)
    fun preAuthSecurityChain(http: ServerHttpSecurity): SecurityWebFilterChain {
        return http
            .securityMatcher(
                ServerWebExchangeMatchers.pathMatchers(
                    "/v1/oauth/protocol/openid-connect/token/resend-otp"
                )
            )
            .csrf { it.disable() }
            .authorizeExchange { it.anyExchange().authenticated() }
            .oauth2ResourceServer { it.jwt { jwt -> jwt.jwtDecoder(preAuthJwtDecoder()) } }
            .opexErrorResponses()
            .build()
    }

    @Bean
    @Order(2)
    fun changePasswordSecurityChain(http: ServerHttpSecurity): SecurityWebFilterChain {
        return http
            .securityMatcher(ServerWebExchangeMatchers.pathMatchers("/v1/user/password/change/**"))
            .csrf { it.disable() }
            .authorizeExchange { it.anyExchange().authenticated() }
            .oauth2ResourceServer { it.jwt { jwt -> jwt.jwtDecoder(changePasswordJwtDecoder()) } }
            .addFilterBefore(StaleTokenWebFilter(tokenVersionStore), SecurityWebFiltersOrder.AUTHORIZATION)
            .opexErrorResponses()
            .build()
    }

    @Bean
    @Order(3)
    fun springSecurityFilterChain(http: ServerHttpSecurity): SecurityWebFilterChain {
        return http
            .csrf { it.disable() }
            .authorizeExchange {
                it.pathMatchers("/actuator/**").permitAll()
                    .pathMatchers("/v1/oauth/protocol/openid-connect/token/renew").authenticated()
                    .pathMatchers("/v1/oauth/protocol/openid-connect/**").permitAll()
                    .pathMatchers("/v1/oauth.***").permitAll()
                    .pathMatchers("/v1/user/public/**").permitAll()
                    .pathMatchers(HttpMethod.POST, "/v1/user/password/force-change").permitAll()
                    .pathMatchers("/v1/user/update/**").permitAll()
                    .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                    .pathMatchers(HttpMethod.GET, "/internal/user/*/permissions", "/internal/user/*/roles").permitAll()
                    .pathMatchers(HttpMethod.GET, "/v1/admin/access").hasAuthority(perm(Permissions.Admin.USER_ACCESS_READ))
                    .pathMatchers(HttpMethod.POST, "/v1/admin/access/invalidate-tokens").hasAuthority(perm(Permissions.Admin.ROLE_WRITE))
                    .pathMatchers(HttpMethod.GET, "/v1/admin/user/*/access").hasAuthority(perm(Permissions.Admin.USER_ACCESS_READ))
                    .pathMatchers("/v1/admin/user/*/access/permissions").hasAuthority(perm(Permissions.Admin.USER_ACCESS_WRITE))
                    .pathMatchers("/v1/admin/user/*/access/roles/**").hasAuthority(perm(Permissions.Admin.ROLE_WRITE))
                    .pathMatchers(HttpMethod.GET, "/v1/admin/user/*/security").hasAuthority(perm(Permissions.Admin.USER_READ))
                    // legal representatives are created while registering a company
                    .pathMatchers(HttpMethod.POST, "/v1/admin/user/legal-representative")
                    .hasAnyAuthority(perm(Permissions.Admin.USER_CREATE), perm(Permissions.Admin.COMPANY_WRITE))
                    .pathMatchers(HttpMethod.POST, "/v1/admin/user/natural").hasAuthority(perm(Permissions.Admin.USER_CREATE))
                    // part of the natural/legal account registration flows
                    .pathMatchers(HttpMethod.POST, "/v1/admin/user/*/credentials").hasAnyAuthority(
                        perm(Permissions.Admin.USER_WRITE), perm(Permissions.Admin.USER_CREATE), perm(Permissions.Admin.COMPANY_WRITE)
                    )
                    // also the rollback of a failed natural/legal account registration
                    .pathMatchers(HttpMethod.DELETE, "/v1/admin/user/*").hasAnyAuthority(
                        perm(Permissions.Admin.USER_WRITE), perm(Permissions.Admin.USER_CREATE), perm(Permissions.Admin.COMPANY_WRITE)
                    )
                    .pathMatchers("/v1/admin/user/**").hasAuthority(perm(Permissions.Admin.USER_WRITE))
                    .pathMatchers("/v1/admin/**").hasAuthority(perm(Permissions.ALL))
                    .anyExchange().authenticated()
            }
            .oauth2ResourceServer { it.jwt { jwt -> jwt.jwtAuthenticationConverter(ReactiveCustomJwtConverter()) } }
            .addFilterBefore(StaleTokenWebFilter(tokenVersionStore), SecurityWebFiltersOrder.AUTHORIZATION)
            .opexErrorResponses()
            .build()
    }

    @Bean
    @Throws(Exception::class)
    @Primary
    fun reactiveJwtDecoder(): ReactiveJwtDecoder? {
        val decoder = NimbusReactiveJwtDecoder.withJwkSetUri(keycloakConfig.certUrl)
            .webClient(webClient)
            .build()
        val issuerValidator = JwtValidators.createDefaultWithIssuer(keycloakConfig.issUrl)
        val audienceValidator = AudienceValidator(
            setOf(
                "ios-app",
                "web-app",
                "android-app",
                "opex-api-key",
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

    @Bean("preAuthJwtDecoder")
    @Throws(Exception::class)
    fun preAuthJwtDecoder(): ReactiveJwtDecoder? {
        val decoder = NimbusReactiveJwtDecoder.withJwkSetUri(keycloakConfig.certUrl)
            .webClient(webClient)
            .build()
        val issuerValidator = JwtValidators.createDefaultWithIssuer(keycloakConfig.issUrl)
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

    @Bean("changePasswordJwtDecoder")
    @Throws(Exception::class)
    fun changePasswordJwtDecoder(): ReactiveJwtDecoder {
        val decoder = NimbusReactiveJwtDecoder.withJwkSetUri(keycloakConfig.certUrl)
            .webClient(webClient)
            .build()
        decoder.setJwtValidator(
            DelegatingOAuth2TokenValidator(
                JwtValidators.createDefaultWithIssuer(keycloakConfig.issUrl),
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
}

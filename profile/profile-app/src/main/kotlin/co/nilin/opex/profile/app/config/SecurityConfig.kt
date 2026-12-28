package co.nilin.opex.profile.app.config

import co.nilin.opex.common.security.opexErrorResponses
import co.nilin.opex.common.security.Permissions
import co.nilin.opex.common.security.Permissions.Admin
import co.nilin.opex.common.security.Permissions.User
import co.nilin.opex.common.security.ReactiveCustomJwtConverter
import co.nilin.opex.common.security.perm
import co.nilin.opex.profile.app.utils.AudienceValidator
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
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
class SecurityConfig {

    @Value("\${app.auth.cert-url}")
    private lateinit var certUrl: String
    @Value("\${app.auth.iss-url}")
    private lateinit var issUrl: String

    @Bean
    fun springSecurityFilterChain(http: ServerHttpSecurity): SecurityWebFilterChain? {
        return http.csrf { it.disable() }
            .authorizeExchange() {
                it.pathMatchers("/internal/otp-settings/**").permitAll()
                    .pathMatchers(HttpMethod.GET, "/internal/action-limits/*/*").permitAll() // block in nginx
                    .pathMatchers(HttpMethod.GET, "/admin/action-limits/**").hasAuthority(perm(Admin.USER_ACCESS_READ))
                    .pathMatchers("/admin/action-limits/**").hasAuthority(perm(Admin.USER_ACCESS_WRITE))
                    .pathMatchers("/admin/profile/users/resolve").permitAll() // block in nginx
                    .pathMatchers(HttpMethod.GET,"/bank-account/owner").permitAll()// block in nginx
                    .pathMatchers(HttpMethod.POST, "/admin/profile/approval-requests").hasAuthority(perm(Admin.KYC_READ))
                    .pathMatchers(HttpMethod.GET, "/admin/profile/approval-request/**").hasAuthority(perm(Admin.KYC_READ))
                    .pathMatchers(HttpMethod.PUT, "/admin/profile/approval-request").hasAuthority(perm(Admin.KYC_APPROVE))
                    .pathMatchers(HttpMethod.POST, "/admin/profile/natural-account/*/approve").hasAuthority(perm(Admin.KYC_APPROVE))
                    .pathMatchers("/admin/profile/natural-account/**").hasAuthority(perm(Admin.USER_CREATE))
                    .pathMatchers(HttpMethod.GET, "/admin/profile/limitation/**").hasAuthority(perm(Admin.USER_ACCESS_READ))
                    .pathMatchers("/admin/profile/limitation/**").hasAuthority(perm(Admin.USER_ACCESS_WRITE))
                    .pathMatchers(HttpMethod.PUT, "/admin/profile/*/otp-settings/withdraw").hasAuthority(perm(Admin.USER_WRITE))
                    .pathMatchers(HttpMethod.GET, "/admin/profile/**").hasAuthority(perm(Admin.USER_READ))
                    .pathMatchers(HttpMethod.POST, "/admin/profile").hasAuthority(perm(Admin.USER_READ))
                    .pathMatchers("/admin/inquiry/**").hasAuthority(perm(Admin.INQUIRY_EXECUTE))
                    .pathMatchers(HttpMethod.GET, "/admin/company/**").hasAuthority(perm(Admin.COMPANY_READ))
                    .pathMatchers(HttpMethod.POST, "/admin/company/search", "/admin/company/legal-account/availability")
                    .hasAuthority(perm(Admin.COMPANY_READ))
                    .pathMatchers("/admin/company/**").hasAuthority(perm(Admin.COMPANY_WRITE))
                    .pathMatchers(HttpMethod.GET, "/admin/bank-account/**").hasAuthority(perm(Admin.BANK_ACCOUNT_READ))
                    .pathMatchers(HttpMethod.POST, "/admin/bank-account/approval-requests").hasAuthority(perm(Admin.BANK_ACCOUNT_READ))
                    .pathMatchers(HttpMethod.PUT, "/admin/bank-account/approval-request").hasAuthority(perm(Admin.BANK_ACCOUNT_APPROVE))
                    .pathMatchers("/admin/bank-account/**").hasAuthority(perm(Admin.BANK_ACCOUNT_WRITE))
                    // admin endpoints without a mapping above are super-admin only
                    .pathMatchers("/admin/**").hasAuthority(perm(Permissions.ALL))
                    .pathMatchers(HttpMethod.GET,"/bank-account").permitAll()
                    .pathMatchers(HttpMethod.GET, "/bank-account/**").authenticated()
                    .pathMatchers("/bank-account/**").hasAuthority(perm(User.BANK_ACCOUNT_WRITE))
                    .pathMatchers("/actuator/**").permitAll()
                    .anyExchange().authenticated()
            }
            .oauth2ResourceServer { it.jwt { jwt -> jwt.jwtAuthenticationConverter(ReactiveCustomJwtConverter()) } }
            .opexErrorResponses()
            .build()
    }


    @Bean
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

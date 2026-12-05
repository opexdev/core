package co.nilin.opex.common.security

import org.springframework.core.convert.converter.Converter
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import reactor.core.publisher.Mono

/**
 * Builds authorities from the token:
 * - `permissions` claim -> `PERM_<permission>`; the `all` wildcard expands to every admin permission
 * - `roles` claim -> `ROLE_<role>` (kept for information only; authorization must use permissions)
 */
object JwtAuthorities {

    fun extract(source: Jwt): List<GrantedAuthority> {
        val permissions = source.getClaimAsStringList("permissions")?.toMutableSet() ?: mutableSetOf()
        if (Permissions.ALL in permissions)
            permissions.addAll(Permissions.Admin.all)

        val roles = source.getClaimAsStringList("roles") ?: emptyList()

        return roles.map { SimpleGrantedAuthority("ROLE_$it") } +
                permissions.map { SimpleGrantedAuthority(perm(it)) }
    }
}

class ReactiveCustomJwtConverter : Converter<Jwt, Mono<AbstractAuthenticationToken>> {

    override fun convert(source: Jwt): Mono<AbstractAuthenticationToken> {
        return Mono.just(JwtAuthenticationToken(source, JwtAuthorities.extract(source)))
    }
}

class CustomJwtConverter : Converter<Jwt, AbstractAuthenticationToken> {

    override fun convert(source: Jwt): AbstractAuthenticationToken {
        return JwtAuthenticationToken(source, JwtAuthorities.extract(source))
    }
}

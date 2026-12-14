package co.nilin.opex.auth.service

import co.nilin.opex.auth.model.Attributes
import co.nilin.opex.auth.model.OTPType
import co.nilin.opex.auth.proxy.ProfileOtpProxy
import kotlinx.coroutines.runBlocking
import org.keycloak.admin.client.resource.RealmResource
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

/** Keep the realm attribute declared until every user has been migrated. */
@Component
@ConditionalOnProperty(name = ["app.migrate-keycloak-otp"], havingValue = "true")
class KeycloakOtpMigration(
    private val realm: RealmResource,
    private val profile: ProfileOtpProxy
) : ApplicationRunner {
    private val logger = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) = runBlocking {
        val users = realm.users()
        var offset = 0
        var inserted = 0
        var missing = 0
        var removed = 0
        while (true) {
            val page = users.list(offset, 100)
            if (page.isEmpty()) break
            for (user in page) {
                val resource = users.get(user.id)
                val account = resource.toRepresentation()
                val values = account.attributes?.get(Attributes.OTP)
                if (values.isNullOrEmpty()) missing++
                val login = legacyLogin(user.id, values)
                if (profile.initialize(user.id, login, legacy = true)) inserted++
                if (values == null) continue

                // A user may already have changed the imported login method in Profile.
                val stored = profile.get(user.id)
                check(stored.login == login || stored.version > 0) {
                    "Conflicting initial login OTP settings for user ${user.id}"
                }
                account.attributes = account.attributes + (Attributes.OTP to emptyList<String>())
                resource.update(account)
                check(resource.toRepresentation().attributes?.get(Attributes.OTP).isNullOrEmpty()) {
                    "Keycloak did not remove otpConfig for user ${user.id}"
                }
                removed++
            }
            offset += page.size
            logger.info("OTP migration scanned={}, inserted={}, existing={}, missingAttribute={}",
                offset, inserted, offset - inserted, missing)
        }
        val userProfile = users.userProfile()
        val config = userProfile.configuration
        if (config.removeAttribute(Attributes.OTP)) userProfile.update(config)
        logger.info("OTP migration complete. Scanned {} users, inserted {} settings, removed {} attributes",
            offset, inserted, removed)
    }
}

// A missing attribute meant NONE in the legacy login flow. Never downgrade ambiguous or unknown data.
internal fun legacyLogin(userId: String, values: List<String>?): OTPType {
    if (values.isNullOrEmpty()) return OTPType.NONE
    val value = values.singleOrNull()
    return OTPType.entries.singleOrNull { it.name == value }
        ?: error("Invalid Keycloak otpConfig for user $userId")
}

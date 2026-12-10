package co.nilin.opex.auth.proxy

import co.nilin.opex.auth.config.KeycloakConfig
import co.nilin.opex.auth.data.UserRole
import co.nilin.opex.auth.model.*
import co.nilin.opex.auth.utils.generateRandomID
import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.LoggerDelegate
import jakarta.ws.rs.NotFoundException
import kotlinx.coroutines.reactive.awaitFirstOrElse
import kotlinx.coroutines.reactive.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.keycloak.admin.client.resource.RealmResource
import org.keycloak.admin.client.resource.UserResource
import org.keycloak.representations.idm.RoleRepresentation
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.awaitBodilessEntity
import org.springframework.web.reactive.function.client.awaitBody
import org.springframework.web.reactive.function.client.bodyToMono

@Service
class KeycloakProxy(
    @Qualifier("keycloakWebClient")
    private val keycloakClient: WebClient,
    private val keycloakConfig: KeycloakConfig,
    private val opexRealm: RealmResource
) {

    private val adminClient = keycloakConfig.adminClient
    private val logger by LoggerDelegate()

    private companion object {
        /** Role attribute the Keycloak role-attributes-mapper turns into the `permissions` claim. */
        const val PERMISSIONS_ATTRIBUTE = "permissions"
    }

    suspend fun getAdminAccessToken(): String {
        val tokenUrl = "${keycloakConfig.url}/realms/${keycloakConfig.realm}/protocol/openid-connect/token"
        val response = keycloakClient.post()
            .uri(tokenUrl)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .bodyValue("client_id=${adminClient.id}&client_secret=${adminClient.secret}&grant_type=client_credentials")
            .retrieve()
            .awaitBody<Token>() // Assuming the response is a JSON object
        return response.accessToken
    }

    suspend fun getUserToken(
        username: Username,
        password: String?,
        clientId: String,
        clientSecret: String?
    ): Token {
        val users = findUserByAttribute(username.asAttribute())
        if (users.isEmpty())
            throw OpexError.UserNotFound.exception()

        val userTokenUrl = "${keycloakConfig.url}/realms/${keycloakConfig.realm}/protocol/openid-connect/token"
        return keycloakClient.post()
            .uri(userTokenUrl)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .bodyValue("client_id=${clientId}&client_secret=${clientSecret}&grant_type=password&username=${users[0].username}&password=${password}")
            .retrieve()
            .onStatus({ it == HttpStatus.valueOf(401) }) {
                throw OpexError.UsernameOrPasswordIsIncorrect.exception()
            }
            .awaitBody<Token>()
    }

    suspend fun exchangeUserToken(
        token: String,
        clientId: String,
        clientSecret: String?,
        targetClientId: String
    ): Token {
        val userTokenUrl = "${keycloakConfig.url}/realms/${keycloakConfig.realm}/protocol/openid-connect/token"

        return keycloakClient.post()
            .uri(userTokenUrl)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .bodyValue(
                "client_id=${clientId}" +
                        "&client_secret=${clientSecret}" +
                        "&grant_type=urn:ietf:params:oauth:grant-type:token-exchange" +
                        "&subject_token=${token}" +
                        "&audience=${targetClientId}" +
                        "&requested_token_type=urn:ietf:params:oauth:token-type:refresh_token"
            )
            .retrieve()
            .onStatus({ it == HttpStatus.valueOf(401) }) {
                throw OpexError.UsernameOrPasswordIsIncorrect.exception()
            }
            .awaitBody<Token>()
    }


    suspend fun checkUserCredentials(user: KeycloakUser, password: String) {
        keycloakClient.post()
            .uri("${keycloakConfig.url}/realms/${keycloakConfig.realm}/password/validate")
            .header("Content-Type", "application/json")
            .bodyValue(
                object {
                    val userId = user.id
                    val password = password
                }
            ).retrieve()
            .onStatus({ it == HttpStatus.valueOf(401) }) { throw OpexError.UsernameOrPasswordIsIncorrect.exception() }
            .awaitBodilessEntity()
    }

    suspend fun refreshUserToken(
        refreshToken: String,
        clientId: String,
        clientSecret: String?
    ): Token {
        val userTokenUrl = "${keycloakConfig.url}/realms/${keycloakConfig.realm}/protocol/openid-connect/token"
        return keycloakClient.post()
            .uri(userTokenUrl)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .bodyValue("client_id=${clientId}&client_secret=${clientSecret}&grant_type=refresh_token&refresh_token=${refreshToken}")
            .retrieve()
            .awaitBody<Token>()
    }

    suspend fun exchangeGoogleTokenForKeycloakToken(accessToken: String): Token {
        val tokenUrl = "${keycloakConfig.url}/realms/${keycloakConfig.realm}/protocol/openid-connect/token"
        val requestBody =
            "client_id=${adminClient.id}&client_secret=${adminClient.secret}&grant_type=urn:ietf:params:oauth:grant-type:token-exchange&subject_token=$accessToken&subject_token_type=urn:ietf:params:oauth:token-type:access_token&subject_issuer=google"
        return keycloakClient.post()
            .uri(tokenUrl)
            .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_FORM_URLENCODED_VALUE)
            .bodyValue(requestBody)
            .retrieve()
            .bodyToMono<Token>()
            .awaitSingle()
    }

    suspend fun findUserByEmail(email: String): String {
        // Step 1: Build the URL for the Keycloak Admin REST API
        val userSearchUrl = "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/users?email=${email}"

        // Step 2: Make a GET request to Keycloak's Admin REST API
        val users = keycloakClient.get()
            .uri(userSearchUrl)
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${getAdminAccessToken()}")
            .accept(MediaType.APPLICATION_JSON)
            .retrieve()
            .bodyToMono<List<KeycloakUser>>()
            .awaitSingle()

        // Step 3: Check if a user was found
        if (users.isEmpty()) {
            throw IllegalArgumentException("No user found with email: $email")
        }

        // Step 4: Return the username of the first user in the list
        return users[0].id
    }

    suspend fun findUserByUuid(uuid: String): KeycloakUser? {
        return try {
            opexRealm.users()
                .get(uuid)
                .toRepresentation()
                .let { representation ->
                    KeycloakUser(
                        id = representation.id,
                        username = representation.username,
                        email = representation.email,
                        firstName = representation.firstName,
                        lastName = representation.lastName,
                        emailVerified = representation.isEmailVerified,
                        enabled = representation.isEnabled,
                        attributes = representation.attributes
                    )
                }
        } catch (e: Exception) {
            null
        }
    }

    suspend fun findUserByUsername(username: Username): KeycloakUser? {
        val users = findUserByAttribute(username.asAttribute())
        return if (users.isEmpty()) null else users[0]
    }

    private suspend fun findUserByAttribute(attr: Attribute): List<KeycloakUser> {
        val uri = "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/users?q=${attr.key}:${attr.value}"

        return keycloakClient.get()
            .uri(uri)
            .withAdminToken()
            .retrieve()
            .bodyToMono<List<KeycloakUser>>()
            .awaitFirstOrElse { emptyList() }
    }

    private suspend fun findUser(uuid: String): UserResource? {
        return opexRealm.users().get(uuid)
    }

    suspend fun createUser(
        username: Username,
        enabled: Boolean
    ) {
        val keycloakUrl = "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/users"
        val token = getAdminAccessToken()
        val internalID = generateRandomInternalID()
        val response = keycloakClient.post()
            .uri(keycloakUrl)
            .header("Content-Type", "application/json")
            .withAdminToken(token)
            .bodyValue(
                hashMapOf(
                    "username" to internalID,
                    "emailVerified" to enabled,
                    "enabled" to enabled,
                    "attributes" to hashMapOf(
                        "kycLevel" to "0"
                    ).apply {
                        if (username.type == UsernameType.MOBILE)
                            put("mobile", username.value)
                        put(Attributes.OTP, OTPType.NONE.name)
                    }
                ).apply { if (username.type == UsernameType.EMAIL) put("email", username.value) }
            )
            .retrieve()
            .onStatus({ it == HttpStatus.valueOf(409) }) {
                throw OpexError.UserAlreadyExists.exception()
            }
            .toBodilessEntity()
            .awaitSingle()
    }

    suspend fun confirmCreateUser(user: KeycloakUser, password: String) {
        val keycloakUrl = "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/users/${user.id}"
        val token = getAdminAccessToken()

        keycloakClient.put()
            .uri(keycloakUrl)
            .header("Content-Type", "application/json")
            .withAdminToken(token)
            .bodyValue(
                hashMapOf(
                    "emailVerified" to true,
                    "enabled" to true,
                    "credentials" to listOf(
                        mapOf(
                            "type" to "password",
                            "value" to password,
                            "temporary" to false
                        )
                    )
                )
            )
            .retrieve()
            .toBodilessEntity()
            .awaitSingle()
    }

    suspend fun assignRole(userId: String, role: UserRole) {
        val roleRepresentation = opexRealm.roles().get(role.keycloakName).toRepresentation()
        val userResource = opexRealm.users().get(userId)
        userResource.roles().realmLevel().add(listOf(roleRepresentation))
    }

    /**
     * Makes [level] the user's only level role: level roles are a composite chain
     * (user-3 -> user-2 -> user-1), so holding a lower one next to it is redundant, and a stale
     * higher one would keep permissions after a downgrade.
     */
    suspend fun setLevel(userId: String, level: UserRole) {
        val userRoles = opexRealm.users().get(userId).roles().realmLevel()
        val levelNames = UserRole.values().map { it.keycloakName }.toSet()
        val stale = userRoles.listAll().filter { it.name in levelNames && it.name != level.keycloakName }
        if (stale.isNotEmpty()) userRoles.remove(stale)
        if (userRoles.listAll().none { it.name == level.keycloakName })
            userRoles.add(listOf(opexRealm.roles().get(level.keycloakName).toRepresentation()))
    }

    /** Roles assigned to the user directly; roles reached through composites are not listed. */
    suspend fun getRealmRoleNames(userId: String): List<String> {
        return opexRealm.users().get(userId).roles().realmLevel().listAll().map { it.name }
    }

    suspend fun addRealmRole(userId: String, roleName: String) {
        val role = try {
            opexRealm.roles().get(roleName).toRepresentation()
        } catch (e: NotFoundException) {
            throw OpexError.NotFound.exception("Role $roleName not found")
        }
        opexRealm.users().get(userId).roles().realmLevel().add(listOf(role))
    }

    suspend fun removeRealmRole(userId: String, roleName: String) {
        val userRoles = opexRealm.users().get(userId).roles().realmLevel()
        val role = userRoles.listAll().find { it.name == roleName } ?: return
        userRoles.remove(listOf(role))
    }

    /** Realm role names, without the attributes. */
    suspend fun listRealmRoleNames(): List<String> {
        return opexRealm.roles().list().mapNotNull { it.name }
    }

    /**
     * The permissions a realm role hands out, read from its `permissions` attribute. The same
     * attribute the Keycloak role-attributes-mapper puts into the token. An unknown role yields
     * an empty list rather than an error, so one stale role cannot break a whole listing.
     */
    suspend fun getRealmRolePermissions(roleName: String): List<String> {
        val role = try {
            opexRealm.roles().get(roleName).toRepresentation()
        } catch (e: NotFoundException) {
            logger.warn("Role $roleName no longer exists in the realm")
            return emptyList()
        }
        return role.permissions()
    }

    /** Permissions of every realm role the user holds, including those reached through composites and groups. */
    suspend fun getEffectiveRolePermissions(userId: String): Set<String> {
        // the brief representation leaves out the attributes
        return opexRealm.users().get(userId).roles().realmLevel().listEffective(false)
            .flatMapTo(mutableSetOf()) { it.permissions() }
    }

    private fun RoleRepresentation.permissions() = attributes?.get(PERMISSIONS_ATTRIBUTE).orEmpty()
        .flatMap { it.split(",") }
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    suspend fun getAttributeValues(userId: String, attribute: String): List<String> {
        val user = findUserByUuid(userId) ?: throw OpexError.UserNotFound.exception()
        return user.attributes?.get(attribute).splitValues()
    }

    suspend fun getAttributeValuesOrNull(userId: String, attributes: Collection<String>): Map<String, List<String>>? {
        val user = try {
            opexRealm.users().get(userId).toRepresentation()
        } catch (e: NotFoundException) {
            return null
        }
        return attributes.associateWith { user.attributes?.get(it).splitValues() }
    }

    private fun List<String>?.splitValues() = orEmpty()
        .flatMap { it.split(",") }
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    suspend fun setAttributeValues(userId: String, values: Map<String, List<String>>) {
        updateUserFields(userId, mapOf("attributes" to values))
    }

    /**
     * Keycloak 24+ silently drops user attributes the realm's declarative user profile does not declare.
     * `--import-realm` skips realms that already exist, so an older realm never receives newly declared
     * attributes; declare the missing ones at runtime.
     */
    suspend fun ensureUserProfileAttributes(names: Collection<String>) {
        val url = "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/users/profile"
        val config = keycloakClient.get()
            .uri(url)
            .withAdminToken()
            .retrieve()
            .bodyToMono<Map<String, Any?>>()
            .awaitSingle()
            .toMutableMap()

        @Suppress("UNCHECKED_CAST")
        val attributes = (config["attributes"] as? List<Map<String, Any?>>).orEmpty().toMutableList()
        val existing = attributes.mapNotNull { it["name"] as? String }.toSet()
        val missing = names.filterNot { it in existing }
        if (missing.isEmpty()) return

        missing.forEach { name ->
            attributes += mapOf(
                "name" to name,
                "displayName" to name,
                "validations" to emptyMap<String, Any>(),
                "annotations" to emptyMap<String, Any>(),
                "permissions" to mapOf("view" to listOf("admin"), "edit" to listOf("admin")),
                "multivalued" to true
            )
        }
        config["attributes"] = attributes

        keycloakClient.put()
            .uri(url)
            .contentType(MediaType.APPLICATION_JSON)
            .withAdminToken()
            .bodyValue(config)
            .retrieve()
            .toBodilessEntity()
            .awaitSingleOrNull()
        logger.info("Declared user profile attributes in realm {}: {}", keycloakConfig.realm, missing)
    }

    suspend fun createExternalIdpUser(email: String, username: Username, password: String): String {
        val userUrl = "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/users"
        val userRequest = mapOf(
            "username" to username.value,
            "email" to email,
            "emailVerified" to true,
            "enabled" to true,
            "credentials" to listOf(
                mapOf(
                    "type" to "password",
                    "value" to password,
                    "temporary" to false
                )
            ),
            "attributes" to hashMapOf(
                "kycLevel" to "0",
                Attributes.OTP to username.type.otpType.name
            )
        )

        val response = keycloakClient.post()
            .uri(userUrl)
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${getAdminAccessToken()}")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(userRequest)
            .retrieve()
            .toBodilessEntity()
            .awaitSingle()

        if (response.statusCode.isError) {
            throw RuntimeException("Failed to create user in Keycloak")
        }

        // Return the user ID (you may need to query Keycloak to get the user ID)
        return findUserByEmail(email)
    }

    suspend fun linkGoogleIdentity(userId: String, email: String, googleUserId: String) {
        val identityUrl =
            "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/users/$userId/federated-identity/google"
        val identityRequest = mapOf(
            "identityProvider" to "google",
            "userId" to googleUserId, // Use the Google user ID from the token
            "userName" to email // Use the Google email as the username
        )

        val response = keycloakClient.post()
            .uri(identityUrl)
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${getAdminAccessToken()}")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(identityRequest)
            .retrieve()
            .toBodilessEntity()
            .awaitSingle()

        if (response.statusCode.isError) {
            throw RuntimeException("Failed to link Google identity to Keycloak user")
        }
    }

    suspend fun logout(userId: String) {
        val url = "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/users/${userId}/logout"
        keycloakClient.post()
            .uri(url)
            .contentType(MediaType.APPLICATION_JSON)
            .withAdminToken()
            .retrieve()
            .toBodilessEntity()
            .awaitSingleOrNull()
    }

    suspend fun setMustChangePassword(userId: String, value: Boolean) {
        updateUserFields(
            userId = userId,
            updates = mapOf(
                "attributes" to mapOf(
                    Attributes.MUST_CHANGE_PASSWORD to value.toString()
                )
            )
        )
    }


    suspend fun createProvisionedUser(
        firstName: String,
        lastName: String,
        email: String?,
        mobile: String?,
        otpConfig: OTPType,
        mustChangePassword: Boolean,
        password: String? = null
    ): String {
        val url = "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/users"
        val internalId = generateRandomInternalID()

        val attributes = buildMap {
            put("kycLevel", "0")
            put(Attributes.OTP, otpConfig.name)
            put(Attributes.MUST_CHANGE_PASSWORD, mustChangePassword.toString())
            mobile?.let { put(Attributes.MOBILE, it) }
        }

        val body = buildMap<String, Any> {
            put("username", internalId)
            put("firstName", firstName)
            put("lastName", lastName)
            put("enabled", true)
            put("attributes", attributes)
            email?.let {
                put("email", it)
                put("emailVerified", true)
            }
            password?.let {
                put("credentials", listOf(mapOf("type" to "password", "value" to it, "temporary" to false)))
            }
        }

        val response = keycloakClient.post()
            .uri(url)
            .contentType(MediaType.APPLICATION_JSON)
            .withAdminToken()
            .bodyValue(body)
            .retrieve()
            .onStatus({ it == HttpStatus.valueOf(409) }) {
                throw OpexError.UserAlreadyExists.exception()
            }
            .toBodilessEntity()
            .awaitSingle()

        return response.headers.location?.path?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: email?.let { findUserByEmail(it) }
            ?: throw OpexError.InternalServerError.exception("Keycloak did not report the id of the new user")
    }

    suspend fun updateSecurityAttributes(userId: String, otpConfig: OTPType?, mustChangePassword: Boolean?) {
        val attributes = buildMap {
            otpConfig?.let { put(Attributes.OTP, it.name) }
            mustChangePassword?.let { put(Attributes.MUST_CHANGE_PASSWORD, it.toString()) }
        }
        if (attributes.isEmpty()) return
        updateUserFields(userId = userId, updates = mapOf("attributes" to attributes))
    }

    suspend fun deleteUser(userId: String) {
        val url = "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/users/${userId}"
        keycloakClient.delete()
            .uri(url)
            .withAdminToken()
            .retrieve()
            .toBodilessEntity()
            .awaitSingleOrNull()
    }

    suspend fun resetPassword(userId: String, newPassword: String) {
        val url = "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/users/${userId}/reset-password"
        val request = object {
            val type = "password"
            val value = newPassword
            val temporary = false
        }
        keycloakClient.put()
            .uri(url)
            .contentType(MediaType.APPLICATION_JSON)
            .withAdminToken()
            .bodyValue(request)
            .retrieve()
            .toBodilessEntity()
            .awaitSingleOrNull()
    }


    suspend fun logoutSession(uuid: String, sessionId: String) {
        val user = findUser(uuid) ?: throw OpexError.BadRequest.exception()
        user.userSessions.find { it.id == sessionId } ?: OpexError.BadRequest.exception()
        callLogout(sessionId)
    }

    suspend fun logoutOthers(uuid: String, currentSessionId: String) {
        val user = findUser(uuid) ?: throw OpexError.BadRequest.exception()
        user.userSessions.forEach {
            if (currentSessionId != it.id)
                callLogout(it.id)
        }
    }

    suspend fun logoutAll(uuid: String) {
        val user = findUser(uuid) ?: throw OpexError.BadRequest.exception()
        //user.userSessions.forEach { opexRealm.deleteSession(it.id, true) }
        user.logout()
    }

    private suspend fun callLogout(sessionId: String) {
        val url = "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/sessions/$sessionId"
        keycloakClient.delete()
            .uri(url)
            .withAdminToken()
            .retrieve()
            .toBodilessEntity()
            .awaitSingleOrNull()
    }

    private suspend fun WebClient.RequestHeadersSpec<*>.withAdminToken(token: String? = null): WebClient.RequestHeadersSpec<*> {
        header(HttpHeaders.AUTHORIZATION, "Bearer ${token ?: getAdminAccessToken()}")
        return this
    }

    private suspend fun WebClient.RequestBodySpec.withAdminToken(token: String? = null): WebClient.RequestBodySpec {
        header(HttpHeaders.AUTHORIZATION, "Bearer ${token ?: getAdminAccessToken()}")
        return this
    }

    suspend fun updateUserInfo(
        userId: String,
        newMobile: String? = null,
        newEmail: String? = null,
        firstName: String? = null,
        lastName: String? = null
    ) {
        val updates = mutableMapOf<String, Any>()

        newEmail?.let {
            updates["email"] = it
            updates["emailVerified"] = true
        }

        newMobile?.let {
            updates["attributes"] = mapOf("mobile" to it)
        }

        firstName?.let { updates["firstName"] = it }
        lastName?.let { updates["lastName"] = it }

        if (updates.isNotEmpty()) {
            updateUserFields(userId, updates)
        }
    }

    suspend fun updateOtpConfig(
        userId: String,
        otpConfig: String
    ) {
        updateUserFields(
            userId = userId,
            updates = mapOf(
                "attributes" to mapOf(
                    Attributes.OTP to otpConfig
                )
            )
        )
    }

    private suspend fun updateUserFields(userId: String, updates: Map<String, Any>) {
        val url = "${keycloakConfig.url}/admin/realms/${keycloakConfig.realm}/users/$userId"

        val existingUser = keycloakClient.get()
            .uri(url)
            .withAdminToken()
            .retrieve()
            .bodyToMono<Map<String, Any>>()
            .awaitSingle()
            .toMutableMap()

        updates.forEach { (key, value) ->
            if (key == "attributes" && value is Map<*, *>) {
                val currentAttributes = (existingUser["attributes"] as? Map<String, Any>)
                    ?.toMutableMap() ?: mutableMapOf()

                value.forEach { (attrKey, attrValue) ->
                    if (attrKey is String && attrValue != null) {
                        currentAttributes[attrKey] = attrValue
                    }
                }

                existingUser["attributes"] = currentAttributes
            } else {
                existingUser[key] = value
            }
        }

        keycloakClient.put()
            .uri(url)
            .contentType(MediaType.APPLICATION_JSON)
            .withAdminToken()
            .bodyValue(existingUser)
            .retrieve()
            .toBodilessEntity()
            .awaitSingleOrNull()
    }


    private suspend fun generateRandomInternalID(): String {
        var internalId: String;
        var attempts = 0
        do {
            if (attempts >= 30) {
                throw OpexError.InternalIdGenerateFailed.exception()
            }
            internalId = generateRandomID()
            attempts++
        } while (findUserByAttribute(Attribute("username", internalId)).isNotEmpty())
        return internalId

    }

    suspend fun getClientBTokenWithBootstrap(
        bootstrapToken: String,
        clientId: String,
        clientSecret: String?,
        rememberMe: Boolean,
        // The new access token expires no later than the bootstrap token (see BootstrapTokenGrantAuthenticator)
        keepExpiry: Boolean = false
    ): Token {
        // There is no way to define a custom grant type in keycloak, so we use a password grant with a custom Bootstrap token field, we defined a custom factory to pars this request
        val tokenUrl = "${keycloakConfig.url}/realms/${keycloakConfig.realm}/protocol/openid-connect/token"
        val keepExpiryParam = if (keepExpiry) "&keep_expiry=true" else ""

        val token = keycloakClient.post()
            .uri(tokenUrl)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .bodyValue(
                "grant_type=password" +
                        "&client_id=$clientId" +
                        "&client_secret=$clientSecret" +
                        "&bootstrap_token=$bootstrapToken" +
                        "&username=bootstrap_user" + // Required dummy field
                        "&password=bootstrap_pass" + // Required dummy field
                        keepExpiryParam
            )
            .retrieve()
            .onStatus({ it == HttpStatus.valueOf(401) }) {
                throw OpexError.UsernameOrPasswordIsIncorrect.exception()
            }
            .awaitBody<Token>()

        if (!rememberMe) token.refreshToken = null
        return token
    }
}
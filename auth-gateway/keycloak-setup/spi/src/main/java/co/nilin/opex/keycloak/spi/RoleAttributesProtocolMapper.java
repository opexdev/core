package co.nilin.opex.keycloak.spi;

import org.keycloak.models.*;
import org.keycloak.models.utils.RoleUtils;
import org.keycloak.protocol.oidc.mappers.AbstractOIDCProtocolMapper;
import org.keycloak.protocol.oidc.mappers.OIDCAccessTokenMapper;
import org.keycloak.protocol.oidc.mappers.OIDCAttributeMapperHelper;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.representations.AccessToken;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Puts the user's effective permissions into the access token:
 *
 * <pre>
 * effective = permissions(all realm roles, composites expanded recursively, incl. group roles)
 *             + user attribute extra_permissions
 *             - user attribute revoked_permissions
 * </pre>
 *
 * Role and user attributes may be multi-valued (one permission per value) or a single
 * comma-separated value; both forms are accepted.
 *
 * If "Admin clients" is configured, admin permissions (prefix {@code admin_} and the {@code all}
 * wildcard) are only put into tokens issued to those clients, and every other permission is left
 * out of them. Left empty, no client filtering is applied.
 */
public class RoleAttributesProtocolMapper extends AbstractOIDCProtocolMapper implements OIDCAccessTokenMapper {

    private static final String PROVIDER_ID = "role-attributes-mapper";
    private static final String ROLE_ATTRIBUTES_CLAIM = "role_attributes";

    public static final String ATTRIBUTE_NAME = "attribute.name";
    public static final String EXTRA_ATTRIBUTE = "user.extra.attribute";
    public static final String REVOKED_ATTRIBUTE = "user.revoked.attribute";
    public static final String ADMIN_CLIENTS = "admin.clients";
    public static final String ADMIN_PREFIX = "admin.prefix";

    private static final String DEFAULT_EXTRA_ATTRIBUTE = "extra_permissions";
    private static final String DEFAULT_REVOKED_ATTRIBUTE = "revoked_permissions";
    private static final String DEFAULT_ADMIN_PREFIX = "admin_";
    private static final String WILDCARD = "all";

    @Override
    public String getId() {
        return PROVIDER_ID;
    }

    @Override
    public String getDisplayCategory() {
        return "Role Attributes";
    }

    @Override
    public String getDisplayType() {
        return "Role Attributes Mapper";
    }

    @Override
    public String getHelpText() {
        return "Adds the user's effective permissions (role attributes + user extra - user revoked) to the token.";
    }

    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        List<ProviderConfigProperty> configProperties = new ArrayList<>();
        OIDCAttributeMapperHelper.addTokenClaimNameConfig(configProperties);
        OIDCAttributeMapperHelper.addJsonTypeConfig(configProperties);

        configProperties.add(property(ATTRIBUTE_NAME, "Attribute Name",
                "The name of the role attribute that holds permissions.", null));
        configProperties.add(property(EXTRA_ATTRIBUTE, "User extra attribute",
                "User attribute with permissions granted to this user on top of their roles.", DEFAULT_EXTRA_ATTRIBUTE));
        configProperties.add(property(REVOKED_ATTRIBUTE, "User revoked attribute",
                "User attribute with permissions removed from this user. Wins over roles and extra.", DEFAULT_REVOKED_ATTRIBUTE));
        configProperties.add(property(ADMIN_CLIENTS, "Admin clients",
                "Comma-separated client IDs of the admin panel. If set, admin permissions only appear in tokens of these clients, and these tokens hold only admin permissions. Empty = no filtering.", ""));
        configProperties.add(property(ADMIN_PREFIX, "Admin permission prefix",
                "Prefix that marks a permission as an admin permission.", DEFAULT_ADMIN_PREFIX));
        return configProperties;
    }

    private static ProviderConfigProperty property(String name, String label, String help, String defaultValue) {
        ProviderConfigProperty p = new ProviderConfigProperty();
        p.setName(name);
        p.setLabel(label);
        p.setType(ProviderConfigProperty.STRING_TYPE);
        p.setHelpText(help);
        p.setDefaultValue(defaultValue);
        return p;
    }

    @Override
    public AccessToken transformAccessToken(AccessToken token, ProtocolMapperModel mappingModel, KeycloakSession session, UserSessionModel userSession, ClientSessionContext clientSessionCtx) {
        Map<String, String> config = mappingModel.getConfig();
        String roleAttribute = config.get(ATTRIBUTE_NAME);
        String claimName = config.get(OIDCAttributeMapperHelper.TOKEN_CLAIM_NAME);
        String extraAttribute = valueOr(config.get(EXTRA_ATTRIBUTE), DEFAULT_EXTRA_ATTRIBUTE);
        String revokedAttribute = valueOr(config.get(REVOKED_ATTRIBUTE), DEFAULT_REVOKED_ATTRIBUTE);
        String adminPrefix = valueOr(config.get(ADMIN_PREFIX), DEFAULT_ADMIN_PREFIX);
        Set<String> adminClients = splitValues(Stream.ofNullable(config.get(ADMIN_CLIENTS)));

        UserModel user = userSession.getUser();

        // All realm roles of the user (direct + through groups), composites expanded recursively
        Set<RoleModel> roles = RoleUtils.getDeepUserRoleMappings(user).stream()
                .filter(r -> !r.isClientRole())
                .collect(Collectors.toSet());

        Set<String> permissions = new LinkedHashSet<>();
        if (roleAttribute != null && !roleAttribute.isBlank()) {
            for (RoleModel role : roles)
                permissions.addAll(splitValues(role.getAttributeStream(roleAttribute)));
        }

        permissions.addAll(splitValues(user.getAttributeStream(extraAttribute)));
        permissions.removeAll(splitValues(user.getAttributeStream(revokedAttribute)));

        if (!adminClients.isEmpty()) {
            String clientId = clientSessionCtx.getClientSession().getClient().getClientId();
            boolean isAdminClient = adminClients.contains(clientId);
            permissions.removeIf(p -> isAdminPermission(p, adminPrefix) != isAdminClient);
        }

        if (!permissions.isEmpty()) {
            token.getOtherClaims().put(
                    claimName != null && !claimName.isEmpty() ? claimName : ROLE_ATTRIBUTES_CLAIM,
                    new ArrayList<>(permissions)
            );
        }

        capExpiry(token, userSession);
        return token;
    }

    /**
     * A renewed token (auth-gateway /token/renew) keeps the expiry of the token it replaces, so renewing
     * never extends a login. Lives here because this mapper already runs on every user access token.
     */
    private static void capExpiry(AccessToken token, UserSessionModel userSession) {
        String maxExp = userSession.getNote(BootstrapTokenGrantAuthenticator.MAX_EXP_NOTE);
        if (maxExp == null) return;
        try {
            long cap = Long.parseLong(maxExp);
            if (token.getExp() == null || token.getExp() > cap)
                token.exp(cap);
        } catch (NumberFormatException ignored) {
        }
    }

    private static boolean isAdminPermission(String permission, String adminPrefix) {
        return permission.equals(WILDCARD) || permission.startsWith(adminPrefix);
    }

    private static Set<String> splitValues(Stream<String> values) {
        return values
                .filter(Objects::nonNull)
                .flatMap(v -> Arrays.stream(v.split(",")))
                .map(String::trim)
                .filter(v -> !v.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static String valueOr(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}

# Permissions

Services never check role names. They check permissions (`PERM_<permission>` authorities), which reach
them through the `permissions` claim of the access token.

```
effective = permissions of the user's realm roles (composites expanded, incl. group roles)
          + user attribute extra_permissions
          - user attribute revoked_permissions
```

The claim is built by `role-attributes-mapper` (`spi/.../RoleAttributesProtocolMapper.java`), attached to the
`role_permission_attribute` client scope. Every permission is defined in
`common/src/main/kotlin/co/nilin/opex/common/security/Permissions.kt`.

| Kind | Prefix | Granted by |
| --- | --- | --- |
| User | none (`order:create`) | level roles `user-1` → `user-2` → `user-3` (composite chain, one level role per user) |
| Admin | `admin_` | `super-admin` (`all` wildcard), `admin-system`, `admin-support`, `admin-readonly` |
| Service | `svc_` | `svc-system`, `svc-rate-bot`, `svc-monitoring` |

`all` expands to every admin permission (`JwtAuthorities` in `common`). Admin endpoints with no explicit
mapping in a `SecurityConfig` require `PERM_all`, so only super-admin reaches them.

## Changing who can do what

Keycloak console → Realm roles → role → Attributes → `permissions`: one permission per value. Takes effect
on the next token refresh. No deploy needed. A new admin role is just a new realm role with this attribute.

Per user: `PUT /opex/v1/admin/user/{uuid}/access/permissions` with `extraPermissions` / `revokedPermissions`
(needs `admin_user_access:write`; admin permissions also need `admin_role:write`). Admin/service roles:
`PUT|DELETE /opex/v1/admin/user/{uuid}/access/roles/{role}` (needs `admin_role:write`).

## Mapper options

| Option | Default | Meaning |
| --- | --- | --- |
| `attribute.name` | | role attribute holding permissions (`permissions`) |
| `user.extra.attribute` | `extra_permissions` | user attribute with granted permissions |
| `user.revoked.attribute` | `revoked_permissions` | user attribute with removed permissions |
| `admin.clients` | empty | client IDs of the admin panel. If set, `admin_*`/`all` only go into their tokens and their tokens get nothing else. Empty = no filtering |
| `admin.prefix` | `admin_` | prefix of admin permissions |

## Existing installs

`--import-realm` never updates a realm that exists, so on running installs the roles, their `permissions`
attributes, the `extra_permissions` / `revoked_permissions` user-profile attributes and the mapper options
from `realms/opex-realm.json` have to be applied once, after deploying the new keycloak image and before
deploying the services.

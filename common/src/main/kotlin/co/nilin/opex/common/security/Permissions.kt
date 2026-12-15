package co.nilin.opex.common.security

/**
 * Single source of truth for every permission in opex.
 *
 * Permissions reach a service through the `permissions` claim of the access token, which the
 * Keycloak `role-attributes-mapper` builds from the `permissions` attribute of the user's realm
 * roles plus the user's `extra_permissions` minus `revoked_permissions`. Which role holds which
 * permission is configured only in Keycloak; code must never check a role name, only a permission.
 *
 * Naming: `<resource>:<action>`.
 * - User permissions have no prefix and are granted through level roles (`user-1`, `user-2`, `user-3`).
 * - Admin permissions start with `admin_` and are granted through admin roles.
 * - Service permissions start with `svc_` and are granted only to service/bot roles.
 */
object Permissions {

    const val AUTHORITY_PREFIX = "PERM_"

    /** Wildcard held by super-admin; expanded by [ReactiveCustomJwtConverter] to every admin permission. */
    const val ALL = "all"

    const val ADMIN_PREFIX = "admin_"
    const val SERVICE_PREFIX = "svc_"

    object User {
        const val DEPOSIT_CRYPTO = "deposit:crypto"
        const val DEPOSIT_FIAT = "deposit:fiat"
        const val ORDER_CREATE = "order:create"
        const val SWAP_CREATE = "swap:create"
        const val TICKET_CREATE = "ticket:create"
        const val WITHDRAW_CRYPTO = "withdraw:crypto"
        const val WITHDRAW_FIAT = "withdraw:fiat"
        const val BANK_ACCOUNT_WRITE = "bank_account:write"
        const val ADDRESS_BOOK_WRITE = "address_book:write"
        const val VOUCHER_REDEEM = "voucher:redeem"
        const val REFERRAL_CREATE = "referral:create"
        const val API_KEY_MANAGE = "api_key:manage"

        val all = setOf(
            DEPOSIT_CRYPTO, DEPOSIT_FIAT, ORDER_CREATE, SWAP_CREATE, TICKET_CREATE, WITHDRAW_CRYPTO,
            WITHDRAW_FIAT, BANK_ACCOUNT_WRITE, ADDRESS_BOOK_WRITE, VOUCHER_REDEEM, REFERRAL_CREATE, API_KEY_MANAGE
        )
    }

    object Admin {
        const val USER_READ = "admin_user:read"
        const val USER_CREATE = "admin_user:create"
        const val USER_WRITE = "admin_user:write"
        const val USER_ACCESS_READ = "admin_user_access:read"
        const val USER_ACCESS_WRITE = "admin_user_access:write"
        const val KYC_READ = "admin_kyc:read"
        const val KYC_APPROVE = "admin_kyc:approve"
        const val INQUIRY_EXECUTE = "admin_inquiry:execute"
        const val COMPANY_READ = "admin_company:read"
        const val COMPANY_WRITE = "admin_company:write"
        const val BANK_ACCOUNT_READ = "admin_bank_account:read"
        const val BANK_ACCOUNT_WRITE = "admin_bank_account:write"
        const val BANK_ACCOUNT_APPROVE = "admin_bank_account:approve"
        const val WALLET_READ = "admin_wallet:read"
        const val TRANSACTION_READ = "admin_transaction:read"
        const val WITHDRAW_READ = "admin_withdraw:read"
        const val WITHDRAW_APPROVE = "admin_withdraw:approve"
        const val WITHDRAW_SETTLE = "admin_withdraw:settle"
        const val DEPOSIT_READ = "admin_deposit:read"
        const val MANUAL_DEPOSIT_WRITE = "admin_manual_deposit:write"
        const val MANUAL_WITHDRAW_WRITE = "admin_manual_withdraw:write"
        const val TRANSFER_WRITE = "admin_transfer:write"
        const val VOUCHER_READ = "admin_voucher:read"
        const val VOUCHER_WRITE = "admin_voucher:write"
        const val CURRENCY_WRITE = "admin_currency:write"
        const val GATEWAY_WRITE = "admin_gateway:write"
        const val ADDRESS_READ = "admin_address:read"
        const val ADDRESS_WRITE = "admin_address:write"
        const val PAIR_WRITE = "admin_pair:write"
        const val OTC_WRITE = "admin_otc:write"
        const val PRICE_READ = "admin_price:read"
        const val PRICE_WRITE = "admin_price:write"
        const val LEVEL_CONFIG_WRITE = "admin_level_config:write"
        const val APP_CONFIG_WRITE = "admin_app_config:write"
        const val PAGE_MESSAGE_WRITE = "admin_page_message:write"
        const val STORAGE_READ = "admin_storage:read"
        const val STORAGE_WRITE = "admin_storage:write"
        const val TICKET_READ = "admin_ticket:read"
        const val TICKET_WRITE = "admin_ticket:write"
        const val REFERRAL_READ = "admin_referral:read"
        const val REFERRAL_WRITE = "admin_referral:write"
        const val FIAT_SCANNER_READ = "admin_fiat_scanner:read"
        const val FIAT_SCANNER_WRITE = "admin_fiat_scanner:write"
        const val API_KEY_READ = "admin_api_key:read"
        const val API_KEY_WRITE = "admin_api_key:write"
        const val STATS_READ = "admin_stats:read"
        const val ROLE_WRITE = "admin_role:write"
        const val ACCOUNTING_REPORT_READ = "admin_accounting_report:read"
        const val EXTERNAL_OPERATION_READ = "admin_external_operation:read"
        const val EXTERNAL_OPERATION_WRITE = "admin_external_operation:write"
        const val EXTERNAL_OPERATION_APPROVE = "admin_external_operation:approve"

        val all = setOf(
            USER_READ, USER_CREATE, USER_WRITE, USER_ACCESS_READ, USER_ACCESS_WRITE, KYC_READ, KYC_APPROVE,
            INQUIRY_EXECUTE, COMPANY_READ, COMPANY_WRITE, BANK_ACCOUNT_READ, BANK_ACCOUNT_WRITE,
            BANK_ACCOUNT_APPROVE, WALLET_READ, TRANSACTION_READ, WITHDRAW_READ, WITHDRAW_APPROVE, WITHDRAW_SETTLE,
            DEPOSIT_READ, MANUAL_DEPOSIT_WRITE, MANUAL_WITHDRAW_WRITE, TRANSFER_WRITE, VOUCHER_READ, VOUCHER_WRITE,
            CURRENCY_WRITE, GATEWAY_WRITE, ADDRESS_READ, ADDRESS_WRITE, PAIR_WRITE, OTC_WRITE, PRICE_READ,
            PRICE_WRITE, LEVEL_CONFIG_WRITE, APP_CONFIG_WRITE, PAGE_MESSAGE_WRITE, STORAGE_READ, STORAGE_WRITE,
            TICKET_READ, TICKET_WRITE, REFERRAL_READ, REFERRAL_WRITE, FIAT_SCANNER_READ, FIAT_SCANNER_WRITE,
            API_KEY_READ, API_KEY_WRITE, STATS_READ, ROLE_WRITE, ACCOUNTING_REPORT_READ, EXTERNAL_OPERATION_READ,
            EXTERNAL_OPERATION_WRITE, EXTERNAL_OPERATION_APPROVE
        )
    }

    object Service {
        const val DEPOSIT_WRITE = "svc_deposit:write"
        const val WALLET_SYNC_WRITE = "svc_wallet_sync:write"
        const val CHAIN_DATA_READ = "svc_chain_data:read"
        const val OTC_RATE_WRITE = "svc_otc_rate:write"

        val all = setOf(DEPOSIT_WRITE, WALLET_SYNC_WRITE, CHAIN_DATA_READ, OTC_RATE_WRITE)
    }

    val all: Set<String> = User.all + Admin.all + Service.all

    fun isUserPermission(permission: String) = permission in User.all
    fun isAdminPermission(permission: String) = permission in Admin.all
}

/** `"admin_user:read"` -> `"PERM_admin_user:read"`, ready for `hasAuthority`. */
fun perm(permission: String): String = Permissions.AUTHORITY_PREFIX + permission

/** Authorities for `hasAnyAuthority`. */
fun perms(vararg permissions: String): Array<String> = permissions.map { perm(it) }.toTypedArray()

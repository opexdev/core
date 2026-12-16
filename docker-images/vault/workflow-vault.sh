#!/bin/sh
set -e

unseal() {
  ## Generate keys
  if [ ! -f /vault/file/generated_keys.txt ]; then
    vault operator init >/vault/file/generated_keys.txt
  fi

  ## Parse unsealed keys
  (grep "Unseal Key " </vault/file/generated_keys.txt | cut -c15-) >/vault/file/keys.txt

  while IFS= read -r line; do
    vault operator unseal $line
  done </vault/file/keys.txt

  ## Get root token
  (grep "Initial Root Token: " </vault/file/generated_keys.txt | cut -c21-) >/vault/file/tokens.txt
  while IFS= read -r line; do
    export VAULT_TOKEN=${line}
  done </vault/file/tokens.txt
}

init_secrets() {
  ## Enable kv
  vault secrets enable -path=secret -version=1 kv

  ## Enable user/pass and add default user
  vault auth enable userpass

  ## Enable panel policies
  vault policy write panel-policy /vault/config/panel-policy.hcl

  ## Set password
  vault write auth/userpass/users/admin password=${PANEL_PASS} policies=panel-policy

  ## Check login user/pass
  vault login -method=userpass username=admin password=${PANEL_PASS}

  ## Enable app-id and add default user-id
  vault auth enable app-id

  ## Enable backend policies
  vault policy write backend-policy /vault/config/backend-policy.hcl

  ## Enable backend apps
  vault write auth/app-id/map/app-id/opex-accountant value=backend-policy display_name=opex-accountant
  vault write auth/app-id/map/app-id/opex-api value=backend-policy display_name=opex-api
  vault write auth/app-id/map/app-id/opex-market value=backend-policy display_name=opex-market
  vault write auth/app-id/map/app-id/opex-bc-gateway value=backend-policy display_name=opex-bc-gateway
  vault write auth/app-id/map/app-id/opex-eventlog value=backend-policy display_name=opex-eventlog
  vault write auth/app-id/map/app-id/opex-auth value=backend-policy display_name=opex-auth
  vault write auth/app-id/map/app-id/opex-wallet value=backend-policy display_name=opex-wallet
  vault write auth/app-id/map/app-id/opex-matching-gateway value=backend-policy display_name=opex-matching-gateway
  vault write auth/app-id/map/app-id/opex-websocket value=backend-policy display_name=opex-websocket
  vault write auth/app-id/map/app-id/opex-payment value=backend-policy display_name=opex-payment
  vault write auth/app-id/map/app-id/opex-admin value=backend-policy display_name=opex-admin
  vault write auth/app-id/map/app-id/bitcoin-scanner value=backend-policy display_name=bitcoin-scanner
  vault write auth/app-id/map/app-id/ethereum-scanner value=backend-policy display_name=ethereum-scanner
  vault write auth/app-id/map/app-id/tron-scanner value=backend-policy display_name=tron-scanner
  vault write auth/app-id/map/app-id/scanner-scheduler value=backend-policy display_name=scanner-scheduler
  vault write auth/app-id/map/app-id/scanner-liaison value=backend-policy display_name=scanner-liaison
  vault write auth/app-id/map/app-id/opex-referral value=backend-policy display_name=opex-referral
  vault write auth/app-id/map/app-id/opex-profile value=backend-policy display_name=opex-profile
  vault write auth/app-id/map/app-id/opex-kyc value=backend-policy display_name=opex-kyc
  vault write auth/app-id/map/app-id/opex-device-management value=backend-policy display_name=opex-device-management
  vault write auth/app-id/map/app-id/opex-price-management value=backend-policy display_name=opex-price-management
  vault write auth/app-id/map/app-id/opex-otp value=backend-policy display_name=opex-otp
  vault write auth/app-id/map/app-id/opex-storage value=backend-policy display_name=opex-storage
  vault write auth/app-id/map/app-id/opex-support value=backend-policy display_name=opex-support
  vault write auth/app-id/map/app-id/opex-accounting-report value=backend-policy display_name=opex-accounting-report


  ## Enable user-id
  vault write auth/app-id/map/user-id/${BACKEND_USER} \
  value=opex-wallet,opex-websocket,opex-eventlog,opex-auth,opex-accountant,opex-matching-gateway,opex-api,opex-market,opex-bc-gateway,opex-payment,opex-admin,bitcoin-scanner,ethereum-scanner,tron-scanner,scanner-scheduler,scanner-liaison,opex-referral,opex-profile,opex-kyc,opex-device-management,opex-price-management,opex-otp,opex-storage,opex-support,opex-accounting-report

  ## Check login app-id
  vault write auth/app-id/login/opex-accountant user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-api user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-market user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-bc-gateway user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-eventlog user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-auth user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-wallet user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-matching-gateway user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-websocket user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-payment user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-admin user_id=${BACKEND_USER}
  vault write auth/app-id/login/bitcoin-scanner user_id=${BACKEND_USER}
  vault write auth/app-id/login/ethereum-scanner user_id=${BACKEND_USER}
  vault write auth/app-id/login/tron-scanner user_id=${BACKEND_USER}
  vault write auth/app-id/login/scanner-scheduler user_id=${BACKEND_USER}
  vault write auth/app-id/login/scanner-liaison user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-referral user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-profile user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-kyc user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-device-management user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-price-management user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-otp user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-storage user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-support user_id=${BACKEND_USER}
  vault write auth/app-id/login/opex-accounting-report user_id=${BACKEND_USER}


  ## Add secret values
  vault kv put secret/opex smtppass=${SMTP_PASS}
  vault kv put secret/opex-accountant dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}
  vault kv put secret/opex-api dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS} api_crypto_key=${API_CRYPTO_KEY}
  vault kv put secret/opex-market dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}
  vault kv put secret/opex-bc-gateway dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS} client_id=${CLIENT_ID}  client_secret=${CLIENT_SECRET}
  vault kv put secret/opex-eventlog dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}
  vault kv put secret/opex-auth dbusername=${DB_USER} dbpassword=${DB_PASS} admin_username=${KEYCLOAK_ADMIN_USERNAME} admin_password=${KEYCLOAK_ADMIN_PASSWORD}
  vault kv put secret/opex-wallet dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}  client_id=${CLIENT_ID}  client_secret=${CLIENT_SECRET}
  vault kv put secret/opex-matching-gateway dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}  client_id=${CLIENT_ID}  client_secret=${CLIENT_SECRET}
  vault kv put secret/opex-websocket dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}
  vault kv put secret/opex-payment dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS} vandar_api_key=${VANDAR_API_KEY}
  vault kv put secret/opex-admin keycloak_client_secret=${OPEX_ADMIN_KEYCLOAK_CLIENT_SECRET}
  vault kv put secret/bitcoin-scanner dbusername=${DB_USER} dbpassword=${DB_PASS}  client_id=${CLIENT_ID}  client_secret=${CLIENT_SECRET}
  vault kv put secret/ethereum-scanner dbusername=${DB_USER} dbpassword=${DB_PASS}   client_id=${CLIENT_ID}  client_secret=${CLIENT_SECRET}
  vault kv put secret/tron-scanner dbusername=${DB_USER} dbpassword=${DB_PASS}   client_id=${CLIENT_ID}  client_secret=${CLIENT_SECRET}
  vault kv put secret/scanner-scheduler dbusername=${DB_USER} dbpassword=${DB_PASS}  client_id=${CLIENT_ID}  client_secret=${CLIENT_SECRET}
  vault kv put secret/scanner-liaison dbusername=${DB_USER} dbpassword=${DB_PASS}   client_id=${CLIENT_ID}  client_secret=${CLIENT_SECRET}
  vault kv put secret/opex-referral dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}
  vault kv put secret/opex-profile dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}
  vault kv put secret/opex-kyc dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}
  vault kv put secret/opex-device-management dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}
  vault kv put secret/opex-price-management dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}
  vault kv put secret/opex-otp dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}
  vault kv put secret/opex-storage dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}
  vault kv put secret/opex-support dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}
  vault kv put secret/opex-accounting-report dbusername=${DB_USER} dbpassword=${DB_PASS} db_read_only_username=${DB_READ_ONLY_USER} db_read_only_pass=${DB_READ_ONLY_PASS}

}

run() {
  unseal
  if [ ! -f /vault/file/INITED ]; then
    init_secrets
    touch /vault/file/INITED
  fi
}

(sleep 10 && run) &

## Run vault as pid 1
exec vault server -config /vault/config/vault.json -tls-skip-verify -non-interactive

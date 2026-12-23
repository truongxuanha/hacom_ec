#!/usr/bin/env bash
# Smoke test of the identity flow against a running backend (spec 15, criterion 2).
#
# Usage: ./scripts/smoke-identity.sh <base-url> <email> <initial-password> <new-password>
#   e.g. ./scripts/smoke-identity.sh http://localhost:8080 owner@example.com 'initial-password-123' 'changed-password-456'
#
# Steps, each printed as OK or FAIL (the script stops at the first FAIL with exit code 1):
#   1. GET  /api/v1/auth/csrf                      -> 200 with a token
#   2. POST /api/v1/auth/login (initial password)  -> 200, passwordChangeRequired is true
#   3. GET  /api/v1/auth/me                        -> 200, passwordChangeRequired is true
#   4. POST /api/v1/auth/password                  -> 204
#   5. GET  /api/v1/auth/me                        -> 200, passwordChangeRequired is false
#   6. POST /api/v1/auth/logout                    -> 204
#   7. GET  /api/v1/auth/me                        -> 401
#   8. POST /api/v1/auth/login, wrong password x5 -> 401 each
#   9. POST /api/v1/auth/login, right password     -> 429 with Retry-After (the account is locked)
#
# Side effects, on purpose:
#   - The first administrator ends with the new password, so the script can run once per database. Run it again only after
#     the database was recreated (docker compose down -v, then up -d --wait).
#   - Step 8 and 9 lock the address from this machine for 30 minutes (oks.identity.login.window). To unlock earlier, delete
#     the keys oks:login:fail:* from Valkey (see the runbook in README.md).
#
# Needs only bash and curl. Passwords go to curl through stdin, never through its arguments.
set -u -o pipefail

if [ "$#" -ne 4 ]; then
  echo "Usage: $0 <base-url> <email> <initial-password> <new-password>" >&2
  exit 2
fi

base_url="${1%/}"
email="$2"
initial_password="$3"
new_password="$4"

work_dir="$(mktemp -d)"
cookie_jar="${work_dir}/cookies.txt"
body_file="${work_dir}/body.json"
header_file="${work_dir}/headers.txt"
trap 'rm -rf "${work_dir}"' EXIT

status=""

# Escapes the two characters that would break a JSON string; enough for the values this script sends.
json_string() {
  local value="${1//\\/\\\\}"
  value="${value//\"/\\\"}"
  printf '"%s"' "${value}"
}

# send <METHOD> <path> [json-body]: sets $status; the body and the headers are in the work directory.
send() {
  local method="$1" path="$2" payload="${3-}"
  local args=(-sS --max-time 20 -X "${method}" -b "${cookie_jar}" -c "${cookie_jar}"
    -o "${body_file}" -D "${header_file}" -w '%{http_code}')
  if [ -n "${payload}" ]; then
    args+=(-H 'Content-Type: application/json' --data-binary @-)
  fi
  if [ "${method}" != "GET" ]; then
    # Like the single-page app: ask for the token first, then send it in the header (the cookie goes along by itself).
    args+=(-H "X-XSRF-TOKEN: $(csrf_token)")
  fi
  if [ -n "${payload}" ]; then
    status="$(printf '%s' "${payload}" | curl "${args[@]}" "${base_url}${path}")" || status="000"
  else
    status="$(curl "${args[@]}" "${base_url}${path}" </dev/null)" || status="000"
  fi
}

# The token of the XSRF-TOKEN cookie, fetched with its own request (the body of the caller's request is not touched).
csrf_token() {
  curl -sS --max-time 20 -b "${cookie_jar}" -c "${cookie_jar}" "${base_url}/api/v1/auth/csrf" </dev/null \
    | sed -n 's/.*"token":"\([^"]*\)".*/\1/p'
}

pass() {
  printf 'OK    %s\n' "$1"
}

fail() {
  printf 'FAIL  %s\n' "$1" >&2
  [ -n "${status}" ] && printf '      HTTP %s\n' "${status}" >&2
  [ -s "${body_file}" ] && printf '      %s\n' "$(head -c 600 "${body_file}")" >&2
  exit 1
}

body_has() {
  grep -q -- "$1" "${body_file}"
}

# --- 1. CSRF token -------------------------------------------------------------------------------------------------
status="$(curl -sS --max-time 20 -b "${cookie_jar}" -c "${cookie_jar}" -o "${body_file}" -D "${header_file}" \
  -w '%{http_code}' "${base_url}/api/v1/auth/csrf" </dev/null)" || status="000"
if [ "${status}" = "200" ] && body_has '"token":"[^"]\+"' && grep -q 'XSRF-TOKEN' "${cookie_jar}"; then
  pass "GET /auth/csrf gives a token and the XSRF-TOKEN cookie"
else
  fail "GET /auth/csrf should answer 200 with a token and set the XSRF-TOKEN cookie"
fi

# --- 2. Sign in with the initial password ------------------------------------------------------------------------
send POST /api/v1/auth/login "{\"email\":$(json_string "${email}"),\"password\":$(json_string "${initial_password}")}"
if [ "${status}" = "200" ] && body_has '"passwordChangeRequired":true'; then
  pass "login with the initial password answers 200 and passwordChangeRequired is true"
elif [ "${status}" = "200" ]; then
  fail "login answered 200 but passwordChangeRequired is not true (was this account used before? recreate the database)"
else
  fail "login with the initial password should answer 200 (a 401 or 429 means the account was used before: recreate the database)"
fi

# --- 3. me: the password change is still due -------------------------------------------------------------------
send GET /api/v1/auth/me
if [ "${status}" = "200" ] && body_has '"passwordChangeRequired":true'; then
  pass "GET /auth/me answers 200 and passwordChangeRequired is true"
else
  fail "GET /auth/me after login should answer 200 with passwordChangeRequired true"
fi

# --- 4. Change the password ---------------------------------------------------------------------------------------
send POST /api/v1/auth/password \
  "{\"currentPassword\":$(json_string "${initial_password}"),\"newPassword\":$(json_string "${new_password}")}"
if [ "${status}" = "204" ]; then
  pass "POST /auth/password answers 204"
else
  fail "POST /auth/password should answer 204 (the new password may be rejected by the policy or equal the old one)"
fi

# --- 5. me: the flag is gone ----------------------------------------------------------------------------------------
send GET /api/v1/auth/me
if [ "${status}" = "200" ] && body_has '"passwordChangeRequired":false'; then
  pass "GET /auth/me answers 200 and passwordChangeRequired is false"
else
  fail "GET /auth/me after the password change should answer 200 with passwordChangeRequired false"
fi

# --- 6. Sign out -------------------------------------------------------------------------------------------------
send POST /api/v1/auth/logout
if [ "${status}" = "204" ]; then
  pass "POST /auth/logout answers 204"
else
  fail "POST /auth/logout should answer 204"
fi

# --- 7. me: no session any more ---------------------------------------------------------------------------------
send GET /api/v1/auth/me
if [ "${status}" = "401" ]; then
  pass "GET /auth/me after logout answers 401"
else
  fail "GET /auth/me after logout should answer 401"
fi

# --- 8. Five wrong passwords -------------------------------------------------------------------------------------
wrong_body="{\"email\":$(json_string "${email}"),\"password\":$(json_string "${new_password}-wrong")}"
for attempt in 1 2 3 4 5; do
  send POST /api/v1/auth/login "${wrong_body}"
  if [ "${status}" = "401" ]; then
    pass "wrong password, attempt ${attempt} of 5 answers 401"
  else
    fail "wrong password, attempt ${attempt} of 5 should answer 401"
  fi
done

# --- 9. The right password is refused too -------------------------------------------------------------------------
send POST /api/v1/auth/login "{\"email\":$(json_string "${email}"),\"password\":$(json_string "${new_password}")}"
if [ "${status}" = "429" ] && grep -qi '^Retry-After:' "${header_file}"; then
  pass "right password after 5 failures answers 429 with Retry-After ($(grep -i '^Retry-After:' "${header_file}" | tr -d '\r'))"
else
  fail "right password after 5 failures should answer 429 with a Retry-After header"
fi

echo "All steps passed."

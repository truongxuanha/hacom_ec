#!/usr/bin/env bash
# Runs the browser tests of the storefront on machines that use pnpm-docker.sh.
# Usage: ./scripts/playwright-docker.sh [playwright test args...]
#        ./scripts/playwright-docker.sh check:bundle|check:lighthouse [args of the check...]
#
# The browser runs in the official Playwright image, because it needs glibc. Tests, build and server run in the
# container of pnpm-docker.sh and reach the browser on localhost.
set -euo pipefail

storefront=/workspace/apps/storefront
case "${1:-}" in
  check:*)
    script="$1"
    shift
    endpoint_name=CHROMIUM_ENDPOINT
    browser_command=("${storefront}/scripts/browser.mjs")
    ;;
  *)
    script=test:e2e
    endpoint_name=PW_TEST_CONNECT_WS_ENDPOINT
    browser_command=("${storefront}/node_modules/@playwright/test/cli.js" run-server --host 127.0.0.1 --port 0)
    ;;
esac

repo_root="$(git rev-parse --show-toplevel)"
version="$(sed -n 's/.*"@playwright\/test": *"\([0-9.]*\)".*/\1/p' "${repo_root}/apps/storefront/package.json")"
if [ -z "${version}" ]; then
  echo "No version of @playwright/test in apps/storefront/package.json" >&2
  exit 1
fi

# Not --rm: what the container printed must outlive it.
browser="$(docker run --detach --init --ipc=host --network host \
  --user "$(id -u):$(id -g)" -e HOME=/tmp \
  -v "${repo_root}:/workspace:ro" \
  "mcr.microsoft.com/playwright:v${version}-noble" \
  node "${browser_command[@]}")"
trap 'docker rm --force "${browser}" >/dev/null' EXIT

endpoint=""
for _ in $(seq 50); do
  running="$(docker inspect --format '{{.State.Running}}' "${browser}")"
  if [[ "$(docker logs "${browser}" 2>&1)" =~ (ws|http)://[^[:space:]]+ ]]; then
    endpoint="${BASH_REMATCH[0]}"
    break
  fi
  [ "${running}" = true ] || break
  sleep 0.2
done
if [ -z "${endpoint}" ]; then
  echo "The browser server did not start:" >&2
  docker logs "${browser}" >&2
  exit 1
fi

export "${endpoint_name}=${endpoint}"
"${repo_root}/scripts/pnpm-docker.sh" -F @oks/storefront "${script}" "$@"

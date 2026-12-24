#!/usr/bin/env bash
# Runs the browser tests of the storefront on machines that use pnpm-docker.sh.
# Usage: ./scripts/playwright-docker.sh [playwright test args...]
#
# The browser runs in the official Playwright image, because it needs glibc. Tests, build and server run in the
# container of pnpm-docker.sh and reach the browser through a WebSocket on localhost.
set -euo pipefail

repo_root="$(git rev-parse --show-toplevel)"
version="$(sed -n 's/.*"@playwright\/test": *"\([0-9.]*\)".*/\1/p' "${repo_root}/apps/storefront/package.json")"
if [ -z "${version}" ]; then
  echo "No version of @playwright/test in apps/storefront/package.json" >&2
  exit 1
fi

browser="$(docker run --detach --rm --init --ipc=host --network host \
  --user "$(id -u):$(id -g)" -e HOME=/tmp \
  -v "${repo_root}:/workspace:ro" \
  "mcr.microsoft.com/playwright:v${version}-noble" \
  node /workspace/apps/storefront/node_modules/@playwright/test/cli.js run-server --host 127.0.0.1 --port 0)"
trap 'docker stop --time 2 "${browser}" >/dev/null' EXIT

endpoint=""
for _ in $(seq 50); do
  endpoint="$(docker logs "${browser}" 2>&1 | sed -n 's/.*\(ws:\/\/[^ ]*\).*/\1/p' | head -n 1)"
  [ -n "${endpoint}" ] && break
  sleep 0.2
done
if [ -z "${endpoint}" ]; then
  echo "The browser server did not start:" >&2
  docker logs "${browser}" >&2
  exit 1
fi

PW_TEST_CONNECT_WS_ENDPOINT="${endpoint}" "${repo_root}/scripts/pnpm-docker.sh" -F @oks/storefront test:e2e "$@"

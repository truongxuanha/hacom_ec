#!/usr/bin/env bash
# Runs pnpm on Node 26 inside a container, for machines without Node 26 (.nvmrc).
# Usage: ./scripts/pnpm-docker.sh <pnpm args...>   (from anywhere in the repository; pnpm runs in the current directory)
#
# - The container runs as the host user, so node_modules, .next and the lockfile are not root-owned.
# - It shares the network of the host: a server started in it answers on localhost, and it reaches one that runs there.
# - pnpm itself (the version of "packageManager" in package.json) and its store live in ~/.cache/oks-pnpm, not in the
#   repository.
# - The image is Alpine (musl): node_modules installed here works only in here, native packages of a glibc host are not
#   in it. Run every pnpm command through this script, or none.
# - The image has no git and no browser: "pnpm -F @oks/api-client check" needs the first, Playwright the second, which
#   playwright-docker.sh brings.
set -euo pipefail

repo_root="$(git rev-parse --show-toplevel)"
work_dir="/workspace/$(git rev-parse --show-prefix)"
container_home="/home/pnpm"
cache_dir="${XDG_CACHE_HOME:-${HOME}/.cache}/oks-pnpm"

pnpm_package="$(sed -n 's/.*"packageManager": *"\(pnpm@[0-9.]*\)".*/\1/p' "${repo_root}/package.json")"
if [ -z "${pnpm_package}" ]; then
  echo "No pnpm version in the packageManager field of ${repo_root}/package.json" >&2
  exit 1
fi

# Must exist before it is mounted (otherwise Docker creates it as root).
mkdir -p "${cache_dir}"

tty_flags=()
if [ -t 0 ] && [ -t 1 ]; then
  tty_flags=(-it)
fi

# Settings of the storefront reach it when they are set in the calling shell; an unset one stays unset.
exec docker run --rm --init ${tty_flags[@]+"${tty_flags[@]}"} \
  --network host \
  --user "$(id -u):$(id -g)" \
  -e HOME="${container_home}" \
  -e pnpm_config_store_dir="${container_home}/store" \
  -e NEXT_TELEMETRY_DISABLED=1 \
  -e npm_config_update_notifier=false \
  -e CI \
  -e PW_TEST_CONNECT_WS_ENDPOINT -e CHROMIUM_ENDPOINT \
  -e OKS_API_BASE_URL -e OKS_INTERNAL_KEY -e OKS_REVALIDATE_KEY -e SITE_URL -e SITE_ENV \
  -v "${repo_root}:/workspace" \
  -v "${cache_dir}:${container_home}" \
  -w "${work_dir%/}" \
  node:26-alpine \
  npx --yes "${pnpm_package}" "$@"

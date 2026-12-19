#!/usr/bin/env bash
# Runs the Maven wrapper inside a JDK 25 container, for machines without JDK 25.
# Usage: ./scripts/mvnw-docker.sh <maven args...>   (run it from apps/backend)
#
# - The container runs as the host user, so files written to target/ and ~/.m2 are not root-owned.
# - The Docker socket is mounted so Testcontainers can start sibling containers.
# - The container home is a writable tmpfs (tools that write under ~ would otherwise fail); only ~/.m2 persists.
#   It is mounted with exec: JNA unpacks its native library under ~/.cache (the jOOQ codegen plugin starts a Testcontainers
#   container from the Maven JVM itself), and a default noexec tmpfs makes that fail with "failed to map segment".
set -euo pipefail

repo_root="$(git rev-parse --show-toplevel)"
docker_sock="/var/run/docker.sock"
container_home="/home/mvn"

# The Maven repository cache must exist on the host before it is mounted (otherwise Docker creates it as root).
mkdir -p "${HOME}/.m2"

tty_flags=()
if [ -t 0 ] && [ -t 1 ]; then
  tty_flags=(-it)
fi

exec docker run --rm ${tty_flags[@]+"${tty_flags[@]}"} \
  --network host \
  --user "$(id -u):$(id -g)" \
  --group-add "$(stat -c %g "${docker_sock}")" \
  -e HOME="${container_home}" \
  -e MAVEN_USER_HOME="${container_home}/.m2" \
  -e MAVEN_OPTS="-Duser.home=${container_home}" \
  -e TESTCONTAINERS_HOST_OVERRIDE=localhost \
  -v "${docker_sock}:${docker_sock}" \
  -v "${repo_root}:/workspace" \
  --tmpfs "${container_home}:mode=1777,exec" \
  -v "${HOME}/.m2:${container_home}/.m2" \
  -w /workspace/apps/backend \
  eclipse-temurin:25-jdk \
  ./mvnw "$@"

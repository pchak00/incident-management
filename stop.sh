#!/usr/bin/env bash
set -euo pipefail
root=$(cd -P -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
source "$root/scripts/local-compose.sh"

if (( $# != 0 )); then
    printf '%s\n' 'Usage: ./stop.sh' >&2
    exit 2
fi
configure_installation
if [[ ! -d $VOID_SECRETS_DIR ]]; then
    printf 'No local void. installation found for %s.\n' "$project"
    exit
fi
require_docker
lock_secrets
compose -f "$root/compose.demo.yaml" stop
printf 'Stopped %s. Its database volume and secrets are preserved.\n' "$project"

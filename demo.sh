#!/usr/bin/env bash
set -euo pipefail
root=$(cd -P -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
source "$root/scripts/local-compose.sh"

if (( $# != 1 )); then
    printf '%s\n' 'Usage: ./demo.sh enable|outage|recover' >&2
    exit 2
fi
case $1 in
    enable) exec "$root/start.sh" --demo ;;
    outage) command=(touch) ;;
    recover) command=(rm -f) ;;
    *) fail 'Choose enable, outage, or recover.' ;;
esac

configure_installation
require_docker
lock_secrets
overlays=(-f "$root/compose.demo.yaml")
demo_container=$(compose "${overlays[@]}" ps --status running --quiet demo)
[[ -n $demo_container ]] || fail 'The demo is stopped. Run ./demo.sh enable first.'
compose "${overlays[@]}" exec -T demo "${command[@]}" /tmp/void-demo-outage
printf 'Demo service: %s requested. Watch the service health in the dashboard.\n' "$1"

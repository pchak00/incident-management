#!/usr/bin/env bash
set -euo pipefail
umask 077
root=$(cd -P -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
source "$root/scripts/local-compose.sh"

usage() {
    printf '%s\n' 'Usage: ./start.sh [--build | --demo | --password]' \
        '  VOID_PORT, VOID_ADMIN_EMAIL and VOID_SECRETS_DIR override installation defaults.'
}

case ${1:-} in
    --help|-h) usage; exit ;;
    ''|--build|--demo|--password) (( $# <= 1 )) || { usage >&2; exit 2; } ;;
    *) usage >&2; exit 2 ;;
esac

configure_installation
admin_password="$VOID_SECRETS_DIR/administrator-password"
if [[ ${1:-} == --password ]]; then
    lock_secrets
    protected_file "$admin_password"
    cat -- "$admin_password"
    exit
fi

require_docker
compose_help=$(docker compose up --help)
[[ $compose_help == *--wait-timeout* ]] || fail 'Upgrade Docker Compose to a version with up --wait-timeout.'
[[ -d $VOID_SECRETS_DIR ]] || mkdir -p -m 700 -- "$VOID_SECRETS_DIR"
lock_secrets

create_protected_file() {
    local destination=$1 temporary
    shift
    temporary=$(mktemp "$VOID_SECRETS_DIR/.new.XXXXXXXX")
    # Link a complete file atomically without replacing an existing name.
    if ! "$@" >"$temporary" || ! ln -T -- "$temporary" "$destination"; then
        rm -f -- "$temporary"
        fail "Could not create $destination."
    fi
    rm -f -- "$temporary"
}

generate_password() {
    if ! command -v openssl >/dev/null; then
        printf '%s\n' 'Install OpenSSL to generate first-run credentials.' >&2
        return 1
    fi
    openssl rand -hex "$1"
}

database_password="$VOID_SECRETS_DIR/database-password"
if [[ ! -e $database_password && ! -L $database_password ]]; then
    volumes=$(docker volume ls --format '{{.Name}}')
    volume="${project}_void_release_pgdata"
    [[ $'\n'$volumes$'\n' != *$'\n'"$volume"$'\n'* ]] ||
        fail "Database volume $volume already exists. Restore its original database-password file before starting."
    create_protected_file "$database_password" generate_password 32
fi
protected_file "$database_password"

# The existing role and database are accessed through the container's local socket.
# Only placement and bootstrap state are read, never password hashes or user data.
bootstrap_status() {
    local tables
    tables=$(compose exec -T postgres psql -XAtq -U void -d void -v ON_ERROR_STOP=1 -c "
        SELECT (to_regclass('public.authentication_state') IS NOT NULL)::int
             + (to_regclass('public.authentication_accounts') IS NOT NULL)::int") || return
    case $tables in
        0) printf 'pending\n' ;;
        2) compose exec -T postgres psql -XAtq -U void -d void -v ON_ERROR_STOP=1 -c "
            SELECT CASE
                WHEN bootstrap_completed AND EXISTS (SELECT 1 FROM public.authentication_accounts)
                    THEN 'complete'
                WHEN NOT bootstrap_completed AND NOT EXISTS (SELECT 1 FROM public.authentication_accounts)
                    THEN 'pending'
                ELSE 'invalid'
            END FROM public.authentication_state WHERE id = 1" ;;
        *) printf 'invalid\n' ;;
    esac
}

build=()
if [[ ${1:-} == --build ]]; then
    build=(--build)
fi
up=(up -d --wait --wait-timeout 120 --pull never)
compose "${up[@]}" "${build[@]}" postgres ||
    fail 'PostgreSQL did not become healthy. Check the Docker Compose output; your data and secrets were kept.'

admin_email_file="$VOID_SECRETS_DIR/administrator-email"
if [[ -e $admin_email_file || -L $admin_email_file ]]; then
    protected_file "$admin_email_file"
    admin_email=$(<"$admin_email_file")
    if [[ -n ${VOID_ADMIN_EMAIL:-} && ${VOID_ADMIN_EMAIL,,} != "$admin_email" ]]; then
        fail 'This installation already has an administrator email. Use the same email when rerunning setup.'
    fi
else
    admin_email=${VOID_ADMIN_EMAIL:-admin@void.local}
    admin_email=${admin_email,,}
fi

status=$(bootstrap_status) || fail 'Could not verify administrator setup in PostgreSQL. No bootstrap was attempted.'
case $status in
    pending)
        [[ ${#admin_email} -le 255 && $admin_email =~ ^[^[:space:]@]+@[^[:space:]@]+\.[^[:space:]@]+$ ]] ||
            fail 'VOID_ADMIN_EMAIL must be a valid email address of at most 255 characters.'
        if [[ ! -e $admin_email_file ]]; then
            create_protected_file "$admin_email_file" printf '%s\n' "$admin_email"
        fi
        if [[ ! -e $admin_password && ! -L $admin_password ]]; then
            create_protected_file "$admin_password" generate_password 24
        fi
        protected_file "$admin_password"

        export VOID_ADMIN_EMAIL="$admin_email"
        if compose -f "$root/compose.bootstrap.yaml" "${up[@]}" "${build[@]}" --no-deps app; then
            # Check the durable state even if HTTP health becomes ready before the runner commits.
            for ((attempt = 0; attempt < 30; attempt++)); do
                [[ $(bootstrap_status) == complete ]] && break
                sleep 1
            done
        fi
        # A previous interrupted run may have completed bootstrap while this invocation was starting.
        [[ $(bootstrap_status) == complete ]] ||
            fail "Administrator setup did not finish. If port $VOID_PORT is occupied, retry with VOID_PORT set to a free port. Existing secrets were kept."
        build=()
        ;;
    complete) ;;
    *) fail 'Administrator setup could not be classified safely. Check the operator guide before retrying.' ;;
esac

overlays=()
services=(app)
demo_container=$(compose -f "$root/compose.demo.yaml" ps --all --quiet demo)
if [[ ${1:-} == --demo || -n $demo_container ]]; then
    overlays=(-f "$root/compose.demo.yaml")
    services+=(demo)
fi
compose "${overlays[@]}" "${up[@]}" "${build[@]}" --no-deps "${services[@]}" ||
    fail "void. did not become healthy at http://127.0.0.1:$VOID_PORT. Check the Compose output or retry with a free VOID_PORT."
printf '\nvoid. is running at http://127.0.0.1:%s\n' "$VOID_PORT"
if [[ -f $admin_email_file ]]; then
    printf 'Administrator email: %s\n' "$admin_email"
else
    printf '%s\n' 'Use the administrator email configured when this database was initialized.'
fi
if [[ -f $admin_password ]]; then
    printf '%s\n' 'Retrieve the initial administrator password with ./start.sh --password'
fi

# Shared settings for the root deployment scripts (Bash on Linux).

fail() {
    printf 'void.: %s\n' "$*" >&2
    exit 1
}

configure_installation() {
    project=${VOID_PROJECT_NAME:-void-install}
    [[ $project =~ ^void-install(-[a-z0-9][a-z0-9-]*)?$ ]] ||
        fail 'VOID_PROJECT_NAME must be void-install or begin with void-install-.'

    local requested=${VOID_SECRETS_DIR:-${XDG_CONFIG_HOME:-$HOME/.config}/$project}
    [[ $requested == /* && ! -L $requested ]] ||
        fail 'Use an absolute secrets directory path that is not a symlink.'
    VOID_SECRETS_DIR=$(realpath -m -- "$requested")
    [[ $VOID_SECRETS_DIR != "$root" && $VOID_SECRETS_DIR != "$root/"* ]] ||
        fail 'Keep the secrets directory outside the checkout.'

    VOID_PORT=${VOID_PORT:-8081}
    [[ $VOID_PORT =~ ^[1-9][0-9]{0,4}$ ]] && (( VOID_PORT <= 65535 )) ||
        fail 'VOID_PORT must be a port number from 1 to 65535.'
    VOID_UID=$(id -u)
    VOID_GID=$(id -g)
    (( VOID_UID != 0 )) || fail 'Run as a non-root user with Docker access.'
    export VOID_SECRETS_DIR VOID_PORT VOID_UID VOID_GID
}

require_docker() {
    command -v docker >/dev/null || fail 'Install Docker Engine and the Docker Compose plugin.'
    docker compose version >/dev/null 2>&1 || fail 'Install the Docker Compose plugin (docker compose).'
    local engine
    engine=$(docker version --format '{{.Server.Version}}' 2>/dev/null) ||
        fail 'Cannot connect to Docker. Start the daemon and check your Docker permissions.'
    [[ $engine =~ ^([0-9]+)\. ]] && (( BASH_REMATCH[1] >= 28 )) ||
        fail 'Docker Engine 28 or newer is required for loopback publishing.'
}

lock_secrets() {
    [[ -d $VOID_SECRETS_DIR && ! -L $VOID_SECRETS_DIR &&
        $(stat -c '%u:%a' -- "$VOID_SECRETS_DIR") == "$VOID_UID:700" ]] ||
        fail 'The secrets directory must be owned by your user and have mode 0700.'
    command -v flock >/dev/null || fail 'Install flock (util-linux).'
    exec 9<"$VOID_SECRETS_DIR"
    flock -n 9 || fail 'Another void. command is using this installation. Try again when it finishes.'
}

protected_file() {
    [[ -f $1 && ! -L $1 && -s $1 ]] ||
        fail "Missing or invalid protected file: $1."
    local permissions
    permissions=$(stat -c '%u:%a' -- "$1")
    [[ $permissions == "$VOID_UID:600" || $permissions == "$VOID_UID:400" ]] ||
        fail "Set the owner-only permissions on $1 to 0600 or 0400."
}

compose() {
    # Starting PostgreSQL alone must preserve a previously enabled demo container.
    COMPOSE_REMOVE_ORPHANS=false COMPOSE_IGNORE_ORPHANS=true \
        docker compose --project-directory "$root" --env-file /dev/null -p "$project" \
        -f "$root/compose.release.yaml" "$@"
}

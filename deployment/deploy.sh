#!/usr/bin/env bash
#
# deployment/deploy.sh: keep ArchLens (C4) on the latest main.
#
# Every C4_DEPLOY_POLL_SECONDS it asks GitHub whether main has moved. If it has, it
# fast-forwards this checkout and restarts only the units the change needs:
#   backend/**                          -> c4-backend (the unit rebuilds the jar on start)
#   frontend/package.json, package-lock -> c4-frontend (npm ci on start)
#   other frontend/**                   -> nothing: the Vite dev server reloads by itself
#   docker-compose.yml                  -> c4-db, then c4-backend
#   deployment/c4*.service, c4.target   -> copied to ~/.config/systemd/user, daemon-reload,
#                                          that unit restarted
#   deployment/deploy.sh                -> this script restarts as the new version
# If a unit fails to start on the new commit (e.g. the build breaks), the checkout goes
# back to the previous commit, the units are restarted on it, and that commit is not
# retried until main moves again.
#
# Runs in the foreground; c4-deploy.service keeps it running. See deployment/README.md.

# Everything lives in main() so bash has read the whole file before running any of it:
# the script may be replaced on disk by the very pull it performs.
main() {
    set -uo pipefail
    exec </dev/null

    REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
    SELF="$REPO_DIR/deployment/deploy.sh"
    REMOTE="${C4_DEPLOY_REMOTE:-origin}"
    BRANCH="${C4_DEPLOY_BRANCH:-main}"
    POLL_SECONDS="${C4_DEPLOY_POLL_SECONDS:-60}"
    UNIT_DIR="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user"

    cd "$REPO_DIR" || exit 1
    preflight
    trap 'log "stopping"; exit 0' INT TERM
    log "watching $REMOTE/$BRANCH every ${POLL_SECONDS}s from $(git rev-parse --short HEAD)"

    local skipped=""   # a commit that could not be deployed; not retried until main moves
    while true; do
        if fetch; then
            local target previous
            target="$(git rev-parse "$REMOTE/$BRANCH")"
            previous="$(git rev-parse HEAD)"
            if [ "$target" != "$previous" ] && [ "$target" != "$skipped" ]; then
                deploy "$previous" "$target" || skipped="$target"
            fi
        fi
        sleep "$POLL_SECONDS" &
        wait $!   # interruptible, so the trap runs at once
    done
}

log() { printf '%s [c4-deploy] %s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$*"; }
die() { log "ERROR: $*"; exit 1; }

preflight() {
    command -v git >/dev/null || die "git is not installed"
    command -v systemctl >/dev/null || die "systemctl is not available"
    local current
    current="$(git rev-parse --abbrev-ref HEAD)"
    [ "$current" = "$BRANCH" ] || die "this checkout is on '$current', not '$BRANCH': git checkout $BRANCH"
}

# A failed fetch (GitHub or the network down) just means "nothing new right now".
fetch() {
    git fetch --quiet "$REMOTE" "+refs/heads/$BRANCH:refs/remotes/$REMOTE/$BRANCH" 2>/dev/null ||
        { log "fetch failed, will retry"; return 1; }
}

# deploy <previous> <target>: fast-forward, restart what changed, roll back on failure.
deploy() {
    local previous="$1" target="$2"
    log "new commit on $BRANCH: $(git log -1 --format='%h %s' "$target")"
    if ! git merge-base --is-ancestor "$previous" "$target"; then
        log "NOT deployed: this checkout has commits that $REMOTE/$BRANCH doesn't"
        return 1
    fi
    local changed
    changed="$(git diff --name-only "$previous" "$target")"
    if ! git merge --quiet --ff-only "$target"; then
        log "NOT deployed: could not fast-forward (local changes in the way? see git status)"
        return 1
    fi

    local units
    units="$(units_for "$changed")"
    install_units "$changed"
    if restart $units; then
        log "deployed $(git rev-parse --short HEAD)${units:+, restarted:$units}"
        if grep -qx 'deployment/deploy.sh' <<<"$changed"; then
            log "deploy.sh changed, restarting as the new version"
            exec "$SELF"
        fi
        return 0
    fi

    log "NOT deployed: a unit failed on $(git rev-parse --short "$target"), going back to $(git rev-parse --short "$previous")"
    git reset --quiet --keep "$previous" || die "could not go back to $previous: fix the checkout by hand"
    install_units "$changed"
    restart $units || log "WARNING: units still failing on $(git rev-parse --short "$previous"): systemctl --user status 'c4*'"
    return 1
}

# Which units a change needs restarted, in start order.
units_for() {
    local changed="$1" db="" backend="" frontend=""
    grep -qx 'docker-compose.yml' <<<"$changed" && { db=1; backend=1; }
    grep -q '^backend/' <<<"$changed" && backend=1
    grep -qE '^frontend/package(-lock)?\.json$' <<<"$changed" && frontend=1
    grep -qx 'deployment/c4-db.service' <<<"$changed" && db=1
    grep -qx 'deployment/c4-backend.service' <<<"$changed" && backend=1
    grep -qx 'deployment/c4-frontend.service' <<<"$changed" && frontend=1
    printf '%s' "${db:+ c4-db}${backend:+ c4-backend}${frontend:+ c4-frontend}"
}

# Copy changed unit files into place and reload systemd.
install_units() {
    local files
    files="$(grep -E '^deployment/(c4[^/]*\.service|c4\.target)$' <<<"$1")" || return 0
    local f
    for f in $files; do
        [ -f "$f" ] && cp "$f" "$UNIT_DIR/" && log "installed $(basename "$f")"
    done
    systemctl --user daemon-reload
}

# Restart units one by one; systemctl waits for each start (builds included) and
# fails if it fails.
restart() {
    local unit
    for unit in "$@"; do
        log "restarting $unit"
        systemctl --user restart "$unit" || { log "$unit failed to start: journalctl --user -u $unit -n 50"; return 1; }
    done
}

main "$@"

#!/usr/bin/env bash
# Linux helper for a dedicated relay host running its own Caddy instance.
set -euo pipefail
cd "$(dirname "$0")"
umask 077
case "${1:-}" in
  setup)
    npm ci
    npm test
    npm run site
    if [[ ! -e cert.pem && ! -e key.pem ]]; then
      openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes \
        -subj /CN=acloud-relay -days 365 -keyout key.pem -out cert.pem
    fi
    [[ -s key.pem && -s cert.pem ]] || { echo 'Missing relay certificate or key' >&2; exit 1; }
    ;;
  add)
    user=${2:-}
    [[ $user =~ ^[a-z0-9_-]{1,48}$ ]] || { echo 'Use 1-48 lowercase letters, digits, hyphens or underscores.' >&2; exit 1; }
    touch accounts.caddy
    if grep -qE "^$user[[:space:]]" accounts.caddy; then
      echo 'That account already exists.' >&2
      exit 1
    fi
    read -rsp "New password for $user: " password
    echo
    bytes=$(printf '%s' "$password" | wc -c)
    (( bytes >= 12 && bytes <= 72 )) || { echo 'Use a password of 12-72 bytes.' >&2; exit 1; }
    hash=$(printf '%s' "$password" | caddy hash-password)
    unset password
    printf '%s %s\n' "$user" "$hash" >>accounts.caddy
    echo "Added $user. Reload Caddy if already running."
    ;;
  run|reload)
    [[ -s accounts.caddy && -s site/index.html && -s cert.pem && -s key.pem ]] ||
      { echo 'Run setup and add at least one account first.' >&2; exit 1; }
    export WEB_HOST=${2:?Specify the web hostname}
    export WEB_ROOT="$PWD/site"
    export ORIGIN="https://$WEB_HOST"
    export PLAYER_DOMAIN=${3:?Specify the player DNS suffix}
    [[ $WEB_HOST =~ ^[a-z0-9.-]+$ && $PLAYER_DOMAIN =~ ^[a-z0-9.-]+$ ]] ||
      { echo 'Use lowercase DNS names without https:// or *.' >&2; exit 1; }
    unset PUBLIC_HOST
    args=(--config Caddyfile.platform --adapter caddyfile)
    if [[ $1 == reload ]]; then
      exec caddy reload "${args[@]}"
    fi
    caddy validate "${args[@]}"
    node server.js &
    relay=$!
    caddy run "${args[@]}" &
    proxy=$!
    trap 'kill "$relay" "$proxy" 2>/dev/null || true; wait || true' EXIT
    trap 'exit 0' INT TERM
    wait -n "$relay" "$proxy"
    ;;
  *)
    echo "Usage: bash platform.sh setup | add USER | run WEB_HOST PLAYER_DOMAIN | reload WEB_HOST PLAYER_DOMAIN" >&2
    exit 1
    ;;
esac

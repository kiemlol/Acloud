#!/usr/bin/env bash
# Update only application files on a VPS created by install-ubuntu.sh.
set -euo pipefail
umask 077
revision=be324b7912bea243f4e8c572a50c0bd7ea7ef3a6
root=/opt/acloud-relay
relay="$root/tools/web-relay"
node="$root/bin/node"
[[ $EUID == 0 && -x $node && -s $relay/accounts.caddy && -s $relay/site/index.html ]] ||
  { echo 'Run as root on a VPS with Acloud already installed.' >&2; exit 1; }
exec 9>"$root/.update.lock"
flock -n 9 || { echo 'Another update is running.' >&2; exit 1; }
systemctl is-active --quiet acloud-relay || { echo 'The relay must be running before this update.' >&2; exit 1; }
work=$(mktemp -d "$root/.upgrade.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
curl -fsSL --proto '=https' --retry 3 --connect-timeout 15 --max-time 300 \
  "https://codeload.github.com/kiemlol/Acloud/tar.gz/$revision" -o "$work/src.tar.gz"
tar -xzf "$work/src.tar.gz" -C "$work" --strip-components=1 \
  "Acloud-$revision/tools/web-relay" "Acloud-$revision/web"
cd "$work/tools/web-relay"
cmp package-lock.json "$relay/package-lock.json"
ln -s "$relay/node_modules" node_modules
"$node" --test relay.test.js
"$node" site.js
cmp site/soulshale-web.wasm "$relay/site/soulshale-web.wasm"
files=(names.js relay.js server.js relay.test.js site/app.js site/index.html site/style.css site/runtime.js)
backup=$(mktemp -d "$root/backup.XXXXXXXX")
mkdir "$backup/site"
for file in "${files[@]}"; do
  if [[ -e $relay/$file ]]; then cp -a "$relay/$file" "$backup/$file"; fi
  chown root:acloud-relay "$file"
  chmod 0640 "$file"
done
echo "Backup: $backup"
rollback() {
  trap - ERR INT TERM
  echo 'Restoring previous application files.' >&2
  for file in "${files[@]}"; do
    if [[ -f $backup/$file ]]; then cp -a "$backup/$file" "$relay/$file"; fi
  done
  systemctl restart acloud-relay
  exit 1
}
trap rollback ERR INT TERM
for file in "${files[@]}"; do mv -f "$file" "$relay/$file"; done
systemctl restart acloud-relay
for attempt in {1..25}; do
  if systemctl is-active --quiet acloud-relay &&
    [[ $(curl -s --noproxy '*' --max-time 2 -o /dev/null -w '%{http_code}' http://127.0.0.1:25581/relay/config) == 403 ]] &&
    ss -Hltn 'sport = :25565' | grep -q 25565; then
    trap - ERR INT TERM
    echo 'Acloud updated. Reload the dashboard and start your server.'
    exit 0
  fi
  sleep 1
done
rollback

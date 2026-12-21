#!/usr/bin/env bash
# Update only application files on a VPS created by install-ubuntu.sh.
set -euo pipefail
umask 077
revision=7ad8d59a7e2ee9f24c8de95834bf42128bc9c797
root=/opt/acloud-relay
relay="$root/tools/web-relay"
node="$root/bin/node"
[[ $EUID == 0 && -x $node && -s $relay/accounts.caddy && -s $relay/site/index.html ]] ||
  { echo 'Run as root on a VPS with Acloud already installed.' >&2; exit 1; }
# Optional public IPv4 for an existing installation moving to WASM Bedrock.
ip=${1:-}
if [[ -n $ip ]]; then
  "$node" -e "if(!require('node:net').isIPv4(process.argv[1]) || process.argv[1]==='0.0.0.0') process.exit(1)" -- "$ip"
fi
if grep -q '^CROSSPLAY_SECRET_FILE=' "$root/relay.env" && [[ -z $ip ]]; then
  echo 'For the migration run bash update.sh YOUR_PUBLIC_IPV4.' >&2
  exit 1
fi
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
# The original VPS image includes the Node runtime but not npm. Install
# only the locked JS packages without running any package lifecycle scripts.
for package in ws bcryptjs; do
  read -r url integrity < <("$node" -e '
    const dep = require("./package-lock.json").packages["node_modules/" + process.argv[1]];
    console.log(dep.resolved,dep.integrity)' "$package")
  curl -fsSL --proto '=https' --retry 3 --max-time 90 "$url" -o "$work/$package.tgz"
  [[ "sha512-$(openssl dgst -sha512 -binary "$work/$package.tgz" | openssl base64 -A)" == "$integrity" ]]
  mkdir -p "node_modules/$package"
  tar -xzf "$work/$package.tgz" --no-same-owner --strip-components=1 -C "node_modules/$package"
done
"$node" --test
"$node" site.js
cmp site/soulshale-web.wasm "$relay/site/soulshale-web.wasm"
echo 'fc34ed94c81a0d7ebca8675f5fca324057ab824ff917aeae2f55a327486c54cf  site/acloud-web.wasm' | sha256sum -c -
echo 'de3b2be5ab2cd3d9d19ec0d299540dec8ddfb4b480a81d27b263d57cf16818d2  site/welcome.wasm' | sha256sum -c -
cp -p "$relay"/{accounts.caddy,key.pem,cert.pem} .
"$node" --input-type=module -e 'import {openAccounts} from "./accounts.js"; openAccounts(":memory:", "accounts.caddy").close()'
host=$(sed -n 's/^WEB_HOST=//p' "$root/relay.env")
[[ $host =~ ^[a-z0-9.-]+$ ]]
WEB_HOST=$host WEB_ROOT="$relay/site" "$root/bin/caddy" validate --config Caddyfile.platform --adapter caddyfile
chown -R root:acloud-relay .
chmod -R u=rwX,g=rX,o= .
helper=/usr/local/sbin/acloud-passwd
backup=$(mktemp -d "$root/backup.XXXXXXXX")
if [[ -e $helper ]]; then cp -a "$helper" "$backup/previous-passwd"; fi
cp -p "$root/relay.env" "$backup/relay.env"
echo "Backup: $backup"
rollback() {
  trap - ERR INT TERM HUP
  echo 'Restoring previous relay.' >&2
  if [[ -d $backup/web-relay ]]; then
    if [[ -d $relay ]]; then mv "$relay" "$backup/failed"; fi
    mv "$backup/web-relay" "$relay"
  fi
  if [[ -f $backup/previous-passwd ]]; then
    cp -a "$backup/previous-passwd" "$helper"
  else
    rm -f "$helper"
  fi
  cp -p "$backup/relay.env" "$root/relay.env"
  systemctl restart acloud-relay
  exit 1
}
trap rollback ERR INT TERM HUP
if [[ -n $ip ]]; then
  sed -i '/^CROSSPLAY_SECRET_FILE=/d; /^BEDROCK_IP=/d' "$root/relay.env"
  printf '\nBEDROCK_IP=%s\n' "$ip" >>"$root/relay.env"
fi
mv "$relay" "$backup/web-relay"
mv "$work/tools/web-relay" "$relay"
cd "$root"
install -m 0700 "$relay/acloud-passwd" "$helper"
systemctl restart acloud-relay
check() {
  curl -sS --noproxy '*' --max-time 3 --resolve "$host:443:127.0.0.1" -o /dev/null -w '%{http_code}' "https://$host/$1" 2>/dev/null
}
for attempt in {1..25}; do
  if systemctl is-active --quiet acloud-relay &&
    [[ $(check '') == 302 && $(check 'login.html') == 200 && $(check 'relay/config') == 401 ]] &&
    ss -Hltn 'sport = :25565' | grep -q 25565; then
    trap - ERR INT TERM HUP
    if grep -q '^CROSSPLAY_SECRET_FILE=' "$backup/relay.env" && systemctl cat acloud-crossplay.service >/dev/null 2>&1; then
      # Only retire the former shared Java gateway after a healthy upgrade.
      systemctl disable --now acloud-crossplay.service
    fi
    echo "Acloud updated. Sign in at https://$host/"
    exit 0
  fi
  sleep 1
done
rollback

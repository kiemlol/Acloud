#!/usr/bin/env bash
# Install a fresh Acloud web relay on Ubuntu 24.04 x86_64.
# Usage: bash tools/web-relay/install-ubuntu.sh example.org 203.0.113.10
# Use --check to verify dependencies and build the site without installing.
set -euo pipefail
umask 077
export LC_ALL=C
fail() { echo "$*" >&2; exit 1; }
[[ $(uname -sm) == 'Linux x86_64' ]] || fail "Requires Linux x86_64"
target=/opt/acloud-relay
unit=/etc/systemd/system/acloud-relay.service
domain=${1:-}
ip=${2:-}
if [[ $domain != --check ]]; then
  [[ $EUID == 0 && -d /run/systemd/system ]] || fail "Run as root on Ubuntu with systemd."
  if [[ -e $target || -e $unit ]] || id acloud-relay >/dev/null 2>&1 || getent group acloud-relay >/dev/null; then
    fail "Existing installation or service account found. No changes made."
  fi
  domain=${domain,,}
  label='[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?'
  [[ $domain =~ ^($label\.)+[a-z]{2,63}$ && ${#domain} -le 221 && $ip =~ ^([0-9]{1,3}\.){3}[0-9]{1,3}$ ]] || fail 'Usage: install-ubuntu.sh example.org 203.0.113.10'
  ports=$(ss -Hltn 'sport = :80 or sport = :443 or sport = :25565 or sport = :25581 or sport = :2019')
  [[ -z $ports ]] || fail "These ports are in use. No services stopped. $ports"
  for name in "panel.$domain" "test-$(openssl rand -hex 5).play.$domain"; do
    ips=$(getent ahostsv4 "$name" | awk '{print $1}' | sort -u) || true
    [[ $ips == "$ip" ]] || fail "Check DNS A records panel.$domain and *.play.$domain -> $ip (DNS only), then retry."
  done
fi
src=$(cd "$(dirname "$0")/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
cd "$work"
mkdir -p bin tools/web-relay web
cp "$src"/tools/web-relay/{bedrock.js,server.js,accounts.js,accounts.test.js,recover.js,acloud-passwd,relay.js,relay.test.js,names.js,routing.js,site.js,package.json,package-lock.json,Caddyfile.platform,platform.sh,acloud-relay.service} tools/web-relay/
cp "$src"/web/{*.js,*.css,acloud-web.wasm,welcome.wasm,index.html,login.html,LICENSE,NOTICE,THIRD-PARTY-LICENSES} web/
cp "$src"/{LICENSE,NOTICE} .
fetch() { curl -fsSL --retry 3 --connect-timeout 15 --max-time 300 --proto '=https' "$1" -o "$2"; }
if [[ -s $src/web/soulshale-web.wasm ]]; then
  cp "$src/web/soulshale-web.wasm" web/
else
  fetch https://raw.githubusercontent.com/kiemlol/Acloud/d22d082e66868df24000cc5bb91852a2619737bb/web/soulshale-web.wasm web/soulshale-web.wasm
fi
echo 'bf332af252d425466420e5930afcd5af4d4aeafe57ea1f5b79a0d86d8959725d  web/soulshale-web.wasm' | sha256sum -c -
echo 'e908cdf28d37a2219eb0471585395f9624181a384c75ef0cc85df5e8a8493325  web/acloud-web.wasm' | sha256sum -c -
echo 'de3b2be5ab2cd3d9d19ec0d299540dec8ddfb4b480a81d27b263d57cf16818d2  web/welcome.wasm' | sha256sum -c -
fetch https://nodejs.org/dist/v24.24.0/node-v24.24.0-linux-x64.tar.xz node.tar.xz
echo 'e18f625c59096773a08eabc889e41a9b44a265478ca3ad36441b66f8216dde17  node.tar.xz' | sha256sum -c -
fetch https://github.com/caddyserver/caddy/releases/download/v2.11.9/caddy_2.11.9_linux_amd64.tar.gz caddy.tar.gz
echo '0e85544340290a16ce4bfb76fe7d65e9de1bf3a6e67f5ccfff30b30d27ea4c73e078077b7bf3e58ae60b6b12e44327705287059c775bca5782e8ee85ea7edd75  caddy.tar.gz' | sha512sum -c -
tar -xJf node.tar.xz
cp node-v*/bin/node bin/
cp node-v*/LICENSE bin/NODE-LICENSE
tar -xzf caddy.tar.gz -C bin caddy LICENSE
mv bin/LICENSE bin/CADDY-LICENSE
export PATH="$work/bin:/usr/sbin:/usr/bin:/sbin:/bin"
export HOME="$work"
npm_cli=("$work/bin/node" "$work"/node-v*/lib/node_modules/npm/bin/npm-cli.js)
cd tools/web-relay
"${npm_cli[@]}" ci --ignore-scripts --no-audit --no-fund
node --test
node site.js
test -s site/soulshale-web.wasm
if [[ $domain == --check ]]; then
  domain=example.org
  user=demo
  openssl rand -hex 18 | bash platform.sh add "$user"
else
  read -rp 'First username (a-z, 0-9, _ or -): ' user
  bash platform.sh add "$user"
fi
openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -subj /CN=acloud-relay -days 365 -keyout key.pem -out cert.pem
export WEB_HOST=panel.$domain WEB_ROOT="$PWD/site"
caddy validate --config Caddyfile.platform --adapter caddyfile
if [[ ${1:-} == --check ]]; then
  echo 'Build and tests passed. No installation made.'
  exit 0
fi
printf 'WEB_HOST=panel.%s\nPLAYER_DOMAIN=play.%s\nBEDROCK_IP=%s\n' "$domain" "$domain" "$ip" > "$work/relay.env"
useradd --system --user-group --home-dir /var/lib/acloud-relay --shell /usr/sbin/nologin acloud-relay
install -d -m 0750 -g acloud-relay "$target"
cp -a "$work/bin" "$work/tools" "$work/relay.env" "$work/LICENSE" "$work/NOTICE" "$target/"
chown -R root:acloud-relay "$target"
chmod -R u=rwX,g=rX,o= "$target"
chmod 0750 "$target"/bin/{node,caddy}
install -m 0700 acloud-passwd /usr/local/sbin/acloud-passwd
install -m 0644 acloud-relay.service "$unit"
systemctl daemon-reload
systemctl enable --now acloud-relay.service
for attempt in {1..40}; do
  if systemctl is-active --quiet acloud-relay && ss -Hltn 'sport = :25565' | grep -q '25565' &&
    [[ $(curl -s -o /dev/null -w '%{http_code}' --max-time 3 --resolve "$WEB_HOST:443:127.0.0.1" "https://$WEB_HOST/relay/config" || true) == 401 ]]; then
    echo "HTTPS ready. Sign in at https://$WEB_HOST as $user"
    exit 0
  fi
  sleep 2
done
fail 'Installed, but HTTPS or Minecraft is pending. Check journalctl -u acloud-relay -n 50'

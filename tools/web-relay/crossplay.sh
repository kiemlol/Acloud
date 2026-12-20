#!/usr/bin/env bash
# Optional shared gateway for the multi-user Acloud relay on Ubuntu amd64.
set -euo pipefail
umask 077
root=/opt/acloud-relay
app=/opt/acloud-crossplay
state=/var/lib/acloud-crossplay
user=acloud-crossplay
ip=${1:?Specify the public IPv4 address}
[[ $EUID == 0 && $(uname -m) == x86_64 && -f $root/relay.env ]]
python3 -c 'import ipaddress,sys; ipaddress.IPv4Address(sys.argv[1])' "$ip"
exec 9>"$root/.update.lock"
flock -n 9 || { echo 'Another update is running.' >&2; exit 1; }
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
cd "$tmp"
download() {
  curl -fsSL --proto '=https' --proto-redir '=https' --retry 3 --connect-timeout 15 --max-time 300 "$2" -o "$1"
  echo "$3  $1" | sha256sum -c -
}
download jre.tgz https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/OpenJDK25U-jre_x64_linux_hotspot_25.0.5.1_2.tar.gz 2edef9e4f81ec5ee426d023336d4cfbd7b4644e99884e7a73a6a867b70b17acf
download velocity.jar https://fill-data.papermc.io/v1/objects/b42e65870c967e066c4ec464fcebfa115658facb676e0cce6077116b094e0b78/velocity-4.4.1-1.jar b42e65870c967e066c4ec464fcebfa115658facb676e0cce6077116b094e0b78
download ViaBackwards.jar https://github.com/ViaVersion/ViaBackwards/releases/download/5.13.2/ViaBackwards-5.13.2.jar 5fa205c1fc9d2c87553bae9ef6f97a1519f4c17c71b5438ae58a46ac0e600dc0
download ViaVersion.jar https://github.com/ViaVersion/ViaVersion/releases/download/5.13.2/ViaVersion-5.13.2.jar 89272f936bc2248a0329a35962f1d8ef56ce0fb4f1bab203ecb6145502f4dc00
download floodgate.jar https://download.geysermc.org/v2/projects/floodgate/versions/2.2.5/builds/143/downloads/velocity 6f07bb5e0c7ba31c91cc24e7bbf83b1b6b48105fd23ac54f7b5190edd7720113
download geyser.jar https://download.geysermc.org/v2/projects/geyser/versions/2.12.2/builds/1345/downloads/velocity bb661b203e97658619885898e1c8ca243a159a9adeb6cd9605b1e15a810d75d2
mkdir jre
tar -xzf jre.tgz --strip-components=1 --no-same-owner -C jre
if ! id "$user" >/dev/null 2>&1; then
  useradd --system --user-group --home-dir "$state" --shell /usr/sbin/nologin "$user"
fi
if systemctl is-active --quiet acloud-crossplay; then systemctl stop acloud-crossplay; fi
install -d -m 0750 -o root -g "$user" "$app"
# Keep immutable binaries and the forwarding key out of the plugin data directory.
install -m 0640 -g "$user" velocity.jar "$app"
chmod -R u=rwX,go=rX jre
if [[ -d $app/jre ]]; then mv "$app/jre" "$tmp/old"; fi
mv jre "$app/"
if [[ ! -e $root/crossplay.secret ]]; then
  openssl rand -hex 32 | tr -d '\n' >forwarding.secret
  install -m 0640 -g acloud-relay forwarding.secret "$root/crossplay.secret"
fi
[[ $(wc -c <"$root/crossplay.secret") == 64 ]]
grep -qxE '[a-f0-9]{64}' "$root/crossplay.secret"
install -m 0640 -g "$user" "$root/crossplay.secret" "$app/forwarding.secret"
# Stage managed configuration under root. Avoid writing through service-owned symlinks.
mkdir -p managed/plugins/{Geyser-Velocity,viaversion,bStats,floodgate}
cp Via*.jar geyser.jar floodgate.jar managed/plugins/
cat >managed/velocity.toml <<'CONF'
config-version = "2.9"
bind = "0.0.0.0:25566"
motd = "<#69e3bf>Acloud | Java + Bedrock"
online-mode = true
force-key-authentication = true
player-info-forwarding-mode = "BUNGEEGUARD"
forwarding-secret-file = "/opt/acloud-crossplay/forwarding.secret"
enable-player-address-logging = false
sample-players-in-ping = false
[servers]
lobby = "127.0.0.1:25579"
try = ["lobby"]
[forced-hosts]
[advanced]
bungee-plugin-message-channel = false
failover-on-unexpected-server-disconnect = false
announce-proxy-commands = false
log-player-connections = false
[query]
enabled = false
CONF
cat >managed/plugins/viaversion/config.yml <<'CONF'
check-for-updates: false
velocity-ping-interval: -1
velocity-ping-save: false
velocity-servers:
  default: 777
  lobby: 777
CONF
cat >managed/plugins/Geyser-Velocity/config.yml <<CONF
bedrock:
  address: 0.0.0.0
  port: 19132
  webrtc-port: 19133
  transport: both
  signaling:
    mode: builtin
    advertise-addresses: ["$ip"]
    stun-discovery: false
java:
  auth-type: floodgate
motd:
  primary-motd: Acloud
  secondary-motd: Java + Bedrock
  passthrough-motd: false
  passthrough-player-counts: false
gameplay:
  server-name: Acloud
log-player-ip-addresses: false
advanced:
  bedrock:
    validate-bedrock-login: true
config-version: 12
CONF
cat >managed/plugins/floodgate/config.yml <<'CONF'
key-file-name: key.pem
username-prefix: "."
replace-spaces: true
send-floodgate-data: false
player-link:
  enabled: false
metrics:
  enabled: false
config-version: 3
CONF
echo 'enabled=false' >managed/plugins/bStats/config.txt
install -d -m 0750 -o "$user" -g "$user" "$state"
chown -R "$user:$user" managed
# Copy as the service account, preserving key.pem and generated plugin state across updates.
chmod 0711 "$tmp"
runuser -u "$user" -- cp -R managed/. "$state/"
cat >/etc/systemd/system/acloud-crossplay.service <<'UNIT'
[Unit]
Description=Acloud shared Java and Bedrock gateway
After=network-online.target
Wants=network-online.target
[Service]
User=acloud-crossplay
Group=acloud-crossplay
StateDirectory=acloud-crossplay
StateDirectoryMode=0750
WorkingDirectory=/var/lib/acloud-crossplay
ExecStart=/opt/acloud-crossplay/jre/bin/java -Xms128M -Xmx768M -XX:ActiveProcessorCount=2 -Djava.net.preferIPv4Stack=true -jar /opt/acloud-crossplay/velocity.jar
Restart=on-failure
RestartSec=10
MemoryMax=1500M
NoNewPrivileges=true
PrivateTmp=true
ProtectSystem=strict
ProtectHome=true
UMask=0077
[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable --now acloud-crossplay
for attempt in {1..60}; do
  if ss -Hltn 'sport = :25566' | grep -q 25566 &&
     ss -Hlun 'sport = :19132' | grep -q 19132 &&
     systemctl is-active --quiet acloud-crossplay; then
    sed -i '/^CROSSPLAY_SECRET_FILE=/d' "$root/relay.env"
    echo "CROSSPLAY_SECRET_FILE=$root/crossplay.secret" >>"$root/relay.env"
    echo 'Gateway ready. Restart or update acloud-relay to enable browser connections.'
    exit 0
  fi
  sleep 1
done
echo 'Gateway did not start. Check journalctl -u acloud-crossplay.' >&2
exit 1

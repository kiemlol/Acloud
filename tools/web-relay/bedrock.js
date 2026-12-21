// Bedrock datagrams do not identify a DNS name. Give each authenticated
// tunnel identity a stable port pair. All game protocols run in WASM.
import { createSocket } from 'node:dgram';
import { createServer, isIPv4 } from 'node:net';
import { existsSync, readFileSync, renameSync, writeFileSync } from 'node:fs';

const HELLO = 0, UDP = 1, OPEN = 2, DATA = 3, CLOSE = 4;
const MAX_CHUNK = 16384, MAX_QUEUE = 2 << 20;
const bytesOf = ip => ip.split('.').map(Number);
const endpoint = (ip, port) => ip + ':' + port;

export function bedrockPorts({ ip, file, first = 19132, last = 19999 }) {
  if (!isIPv4(ip) || ip === '0.0.0.0' || !Number.isInteger(first) || !Number.isInteger(last) ||
      first < 1024 || first > last || last > 65535) throw Error('Invalid Bedrock endpoint');
  const assigned = new Map(), used = new Set();
  if (file && existsSync(file)) {
    for (const [key,port] of JSON.parse(readFileSync(file,'utf8'))) {
      if (!/^s-[a-f0-9]{20}$/.test(key) || !Number.isInteger(port) || port < first || port > last ||
          used.has(port) || assigned.has(key)) throw Error('Invalid Bedrock registry');
      assigned.set(key,port);
      used.add(port);
    }
  }
  function reserve(id) {
    if (assigned.has(id)) return assigned.get(id);
    let port = first;
    while (used.has(port)) port++;
    if (port > last) throw Error('No free Bedrock ports');
    if (file) {
      writeFileSync(file+'.tmp',JSON.stringify([...assigned,[id,port]]),{mode:0o600,flush:true});
      renameSync(file+'.tmp',file);
    }
    assigned.set(id,port);
    used.add(port);
    return port;
  }
  return (route,ws,maxPlayers) => {
    if (route.bedrock || route.socket.destroyed) return ws.terminate();
    let port;
    try { port = reserve(route.id); } catch (e) {
      console.error('Bedrock allocation failed',e.message);
      return ws.close(1013,'Bedrock port unavailable');
    }
    route.bedrock = ws;
    bridge(route,ws,ip,port,maxPlayers);
  };
}

function bridge(route,ws,ip,port,players) {
  const bindAddress = ip.startsWith('127.') ? '127.0.0.1' : '0.0.0.0';
  const udp = createSocket('udp4');
  const clients = new Map(), peers = new Map();
  let closed = false, ready = false, buffer = Buffer.alloc(0);
  const maxPeers = Math.min(512,players*4+16);
  let packets = 0, replies = 0;
  const tick = setInterval(() => {
    packets = replies = 0;
    const now = Date.now();
    for (const [key,p] of peers) if (p.expiry < now) peers.delete(key);
  },1000).unref();

  function post(kind,address,remotePort,data = Buffer.alloc(0)) {
    if (closed || ws.readyState !== 1 || ws.bufferedAmount > MAX_QUEUE) return false;
    const frame = Buffer.allocUnsafe(9+data.length);
    frame.writeUInt16BE(data.length);
    frame[2] = kind;
    frame.set(bytesOf(address),3);
    frame.writeUInt16BE(remotePort,7);
    data.copy(frame,9);
    ws.send(frame);
    return true;
  }

  // TCP is used for short NetherNet signaling requests only. Rust parses
  // the HTTP and SDP, verifies identities and handles the WebRTC session.
  const tcp = createServer(socket => {
    const { remoteAddress:address, remotePort } = socket;
    const id = endpoint(address,remotePort);
    if (!ready || closed || clients.size >= 24 || clients.has(id) || !post(OPEN,address,remotePort)) {
      return socket.destroy();
    }
    clients.set(id,socket);
    const timeout = setTimeout(()=>socket.destroy(),15000).unref();
    let received = 0;
    socket.on('data',chunk => {
      received += chunk.length;
      if (received > 65536) return socket.destroy();
      for (let i=0; i<chunk.length; i+=MAX_CHUNK) {
        if (!post(DATA,address,remotePort,chunk.subarray(i,i+MAX_CHUNK))) return socket.destroy();
      }
    });
    socket.on('error',()=>socket.destroy());
    socket.once('close',()=>{
      clearTimeout(timeout);
      clients.delete(id);
      post(CLOSE,address,remotePort);
    });
  });
  tcp.maxConnections = 24;
  udp.on('message',(data,{address,port:source})=>{
    if (!ready || !data.length || data.length>4096 || !source || ++packets>12000) return;
    // Never loop a public datagram back into the relay or a local service.
    if (bindAddress !== '127.0.0.1' && (address === ip || address.startsWith('127.'))) return;
    const id = endpoint(address,source);
    if (!peers.has(id) && peers.size >= maxPeers) return;
    const now = Date.now();
    let p = peers.get(id);
    if (!p || p.expiry<now) p={credit:0, expiry:0, count:0};
    p.expiry = now + 20000;
    // Bound amplification for unsolicited probes and cap per-peer bursts.
    p.credit = Math.min(512*1024,p.credit + (p.count++<4 ? Math.max(256,data.length*3) : data.length*96));
    peers.set(id,p);
    post(UDP,address,source,data);
  });

  function stop() {
    if (closed) return;
    closed = true;
    clearInterval(tick);
    if (route.bedrock === ws) delete route.bedrock;
    route.socket.off('close',stop);
    for (const s of clients.values()) s.destroy();
    if (tcp.listening) tcp.close();
    try { udp.close(); } catch { /* bind failed */ }
    ws.terminate();
  }
  route.socket.once('close',stop);
  ws.once('close',stop);
  ws.on('error',stop);
  udp.on('error',stop);
  tcp.on('error',stop);
  udp.bind(port,bindAddress,()=>{
    if (closed) return;
    tcp.listen(port,bindAddress,()=>{
      if (closed) return tcp.close();
      ready = post(HELLO,ip,port);
    });
  });

  // Byte-stream framing is independent of WebSocket fragmentation. Never
  // send to an endpoint unless that exact peer contacted this world first.
  ws.on('message',(chunk,binary)=>{
    if (!binary || !ready || chunk.length>MAX_QUEUE) return stop();
    buffer = buffer.length ? Buffer.concat([buffer,chunk]) : chunk;
    while (buffer.length>=9) {
      const length = buffer.readUInt16BE();
      if (length>MAX_CHUNK || ++replies>20000) return stop();
      if (buffer.length<9+length) break;
      const kind=buffer[2], address=buffer.subarray(3,7).join('.'), remotePort=buffer.readUInt16BE(7);
      const data = buffer.subarray(9,9+length);
      buffer=buffer.subarray(9+length);
      const id=endpoint(address,remotePort);
      if (kind===UDP) {
        const peer=peers.get(id);
        if (!peer || peer.expiry<Date.now() || length>4096 || !length || peer.credit<length) continue;
        peer.credit-=length;
        udp.send(data,remotePort,address,()=>{});
      } else if (kind===DATA || kind===CLOSE) {
        const socket=clients.get(id);
        if (!socket || socket.destroyed || socket.writableEnded) continue;
        if (kind===CLOSE) socket.end();
        else if (socket.writableLength>65536) socket.destroy();
        else socket.write(data);
      } else return stop();
    }
  });
}

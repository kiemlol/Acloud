//! A browser has no UDP sockets. One authenticated relay stream carries
//! datagrams and the short TCP signaling connections for a single world.
//! The relay chooses the public endpoint and only accepts replies to peers.
use std::io;
use std::net::{Ipv4Addr, SocketAddr};
use std::sync::{Arc, RwLock};
use std::time::Duration;

use tokio::io::{AsyncReadExt, AsyncWriteExt, DuplexStream};
use tokio::sync::{Mutex, mpsc};

use crate::net::blocking;

type Datagram = (SocketAddr, Vec<u8>);
type Signal = (DuplexStream, SocketAddr);

/// A WASI application can only obtain this socket through the browser host.
#[derive(Debug)]
pub struct UdpSocket {
    local: Arc<RwLock<SocketAddr>>,
    incoming: Mutex<mpsc::Receiver<Datagram>>,
    outgoing: mpsc::Sender<Vec<u8>>,
    signals: Mutex<mpsc::Receiver<Signal>>,
}

const HELLO: u8 = 0;
const UDP: u8 = 1;
const OPEN: u8 = 2;
const DATA: u8 = 3;
const CLOSE: u8 = 4;
const LIMIT: usize = 16384;

// u16 payload size, u8 kind, IPv4, u16 port, then the payload. All big endian.
fn frame(kind: u8, addr: SocketAddr, data: &[u8]) -> io::Result<Vec<u8>> {
    let SocketAddr::V4(addr) = addr else {
        return Err(io::ErrorKind::InvalidInput.into());
    };
    let n = u16::try_from(data.len()).map_err(|_| io::ErrorKind::InvalidInput)?;
    if data.len() > LIMIT {
        return Err(io::ErrorKind::InvalidInput.into());
    }
    let mut out = Vec::with_capacity(data.len() + 9);
    out.extend(n.to_be_bytes());
    out.push(kind);
    out.extend(addr.ip().octets());
    out.extend(addr.port().to_be_bytes());
    out.extend_from_slice(data);
    Ok(out)
}

impl UdpSocket {
    /// A browser never inherits a native descriptor.
    pub fn from_std(_: blocking::UdpSocket) -> io::Result<Self> {
        Err(io::ErrorKind::Unsupported.into())
    }

    pub(super) fn bind(addr: SocketAddr) -> io::Result<Self> {
        if !cfg!(feature = "browser")
            || addr.port() != 19132
            || crate::env::var("ACLOUD_BEDROCK").as_deref() != Ok("1")
        {
            return Err(io::ErrorKind::Unsupported.into());
        }
        let (receive, incoming) = mpsc::channel(256);
        let (outgoing, mut send) = mpsc::channel(256);
        let (accept, signals) = mpsc::channel(16);
        let local = Arc::new(RwLock::new(addr));
        let endpoint = Arc::clone(&local);
        let replies = outgoing.clone();
        // Start asynchronously. The Java tunnel must be registered before the
        // relay can grant a port. Reconnect without restarting the world.
        tokio::spawn(async move {
            let mut delay = 1;
            while !receive.is_closed() {
                // Replies from the old transport cannot be replayed after reconnect.
                while send.try_recv().is_ok() {}
                if let Ok(stream) = bedrock_stream() {
                    delay = 1;
                    let _ = pump(stream, &endpoint, &receive, &mut send, &accept, &replies).await;
                    crate::embed::host_event(r#"{"event":"bedrock","port":0}"#);
                }
                tokio::time::sleep(Duration::from_secs(delay)).await;
                delay = (delay * 2).min(8);
            }
        });
        Ok(Self {
            local,
            incoming: Mutex::new(incoming),
            outgoing,
            signals: Mutex::new(signals),
        })
    }

    /// Endpoint advertised by the relay, including the allocated game port.
    pub fn local_addr(&self) -> io::Result<SocketAddr> {
        self.local
            .read()
            .map(|v| *v)
            .map_err(|_| io::ErrorKind::Other.into())
    }

    /// One short-lived signaling stream.
    pub async fn accept_signal(&self) -> io::Result<Signal> {
        self.signals
            .lock()
            .await
            .recv()
            .await
            .ok_or_else(|| io::ErrorKind::BrokenPipe.into())
    }

    /// Cancel safe. Frame assembly is owned by the pump.
    pub async fn recv_from(&self, buf: &mut [u8]) -> io::Result<(usize, SocketAddr)> {
        let (peer, data) = self
            .incoming
            .lock()
            .await
            .recv()
            .await
            .ok_or(io::ErrorKind::BrokenPipe)?;
        let n = buf.len().min(data.len());
        buf[..n].copy_from_slice(&data[..n]);
        Ok((n, peer))
    }

    /// Queues one datagram with backpressure.
    pub async fn send_to(&self, data: &[u8], peer: SocketAddr) -> io::Result<usize> {
        self.outgoing
            .send(frame(UDP, peer, data)?)
            .await
            .map_err(|_| io::ErrorKind::BrokenPipe)?;
        Ok(data.len())
    }

    /// A full queue drops a datagram instead of blocking a game tick.
    pub fn try_send_to(&self, data: &[u8], peer: SocketAddr) -> io::Result<usize> {
        self.outgoing
            .try_send(frame(UDP, peer, data)?)
            .map_err(|_| io::ErrorKind::WouldBlock)?;
        Ok(data.len())
    }
}

fn bedrock_stream() -> io::Result<tokio::net::TcpStream> {
    #[cfg(feature = "browser")]
    {
        super::browser::bedrock()
    }
    #[cfg(not(feature = "browser"))]
    {
        Err(io::ErrorKind::Unsupported.into())
    }
}

async fn pump(
    stream: tokio::net::TcpStream,
    endpoint: &RwLock<SocketAddr>,
    receive: &mpsc::Sender<Datagram>,
    send: &mut mpsc::Receiver<Vec<u8>>,
    accept: &mpsc::Sender<Signal>,
    replies: &mpsc::Sender<Vec<u8>>,
) -> io::Result<()> {
    let (mut reader, mut writer) = stream.into_split();
    let incoming = async {
        let mut clients =
            std::collections::HashMap::<SocketAddr, tokio::io::WriteHalf<DuplexStream>>::new();
        let mut ready = false;
        loop {
            let n = usize::from(reader.read_u16().await?);
            let kind = reader.read_u8().await?;
            let ip = Ipv4Addr::from(reader.read_u32().await?);
            let port = reader.read_u16().await?;
            if n > LIMIT || port == 0 || (!ready && kind != HELLO) {
                return Err(io::ErrorKind::InvalidData.into());
            }
            let peer = SocketAddr::from((ip, port));
            let mut data = vec![0; n];
            reader.read_exact(&mut data).await?;
            match kind {
                HELLO if !ready && n == 0 => {
                    *endpoint.write().map_err(|_| io::ErrorKind::Other)? = peer;
                    ready = true;
                    crate::embed::host_event(&format!(r#"{{"event":"bedrock","port":{port}}}"#));
                }
                UDP => {
                    let _ = receive.try_send((peer, data));
                }
                OPEN if clients.len() < 32 && n == 0 => {
                    let (app, wire) = tokio::io::duplex(65536);
                    let (mut read, write) = tokio::io::split(wire);
                    if accept.try_send((app, peer)).is_err() {
                        continue;
                    }
                    clients.insert(peer, write);
                    let output = replies.clone();
                    tokio::spawn(async move {
                        let mut buf = vec![0; LIMIT];
                        loop {
                            let len = read.read(&mut buf).await.unwrap_or(0);
                            let Ok(chunk) =
                                frame(if len == 0 { CLOSE } else { DATA }, peer, &buf[..len])
                            else {
                                break;
                            };
                            if output.send(chunk).await.is_err() || len == 0 {
                                break;
                            }
                        }
                    });
                }
                DATA => {
                    if let Some(stream) = clients.get_mut(&peer)
                        && stream.write_all(&data).await.is_err()
                    {
                        clients.remove(&peer);
                    }
                }
                CLOSE => {
                    clients.remove(&peer);
                }
                _ => return Err(io::ErrorKind::InvalidData.into()),
            }
        }
    };
    let outgoing = async {
        while let Some(data) = send.recv().await {
            writer.write_all(&data).await?;
        }
        Ok(())
    };
    tokio::select! {result=incoming=>result,result=outgoing=>result}
}

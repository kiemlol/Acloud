package online.j2mc.acloud;

import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import okhttp3.*;
import okio.ByteString;
import okio.Okio;
import okio.Pipe;
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters;
import org.bouncycastle.crypto.signers.Ed25519Signer;
import org.bouncycastle.tls.*;
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Binary-compatible client of tools/web-relay. The outer socket uses Android's
 * HTTPS verification. The inner TLS peer is pinned by authenticated relay/config. */
final class Tunnel implements Closeable {
    private final OkHttpClient client;
    private final Request request;
    private final String fingerprint, label;
    private final int port;
    private final Ed25519PrivateKeyParameters key;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private final Set<Link> links=ConcurrentHashMap.newKeySet();
    private volatile boolean stopped;

    Tunnel(OkHttpClient client, Request request, String pin, String label, int port, File identity) throws IOException {
        this.client=client;
        this.request=request;
        this.fingerprint=pin;
        this.label=label;
        this.port=port;
        if (!identity.exists()) {
            byte[] seed=new Ed25519PrivateKeyParameters(new SecureRandom()).getEncoded();
            FilesHelper.write(identity,seed);
        }
        try (DataInputStream in=new DataInputStream(new FileInputStream(identity))) {
            key=new Ed25519PrivateKeyParameters(in);
        }
    }

    private final class Peer extends DefaultTlsClient {
        byte[] exporter;
        Peer() { super(new BcTlsCrypto(new SecureRandom())); }
        protected Vector<ProtocolName> getProtocolNames() {
            Vector<ProtocolName> names=new Vector<>();
            names.add(ProtocolName.asUtf8Encoding("soulshale-relay/1"));
            return names;
        }
        protected ProtocolVersion[] getSupportedVersions() { return ProtocolVersion.TLSv13.only(); }
        public TlsAuthentication getAuthentication() {
            return new TlsAuthentication() {
                public void notifyServerCertificate(TlsServerCertificate chain) throws IOException {
                    byte[] cert=chain.getCertificate().getCertificateAt(0).getEncoded();
                    try {
                        if (!Installer.hex(MessageDigest.getInstance("SHA-256").digest(cert)).equals(fingerprint))
                            throw new IOException("Sai chứng chỉ relay.");
                    } catch (NoSuchAlgorithmException e) { throw new IOException(e); }
                }
                public TlsCredentials getClientCredentials(CertificateRequest ignored) { return null; }
            };
        }
        public void notifyHandshakeComplete() throws IOException {
            super.notifyHandshakeComplete();
            exporter=context.exportKeyingMaterial("EXPORTER-soulshale-relay-auth",null,32);
        }
    }

    private final class Link extends WebSocketListener implements Closeable {
        final Pipe pipe=new Pipe(512*1024);
        final InputStream input=Okio.buffer(pipe.source()).inputStream();
        final OutputStream incoming=Okio.buffer(pipe.sink()).outputStream();
        final WebSocket ws;
        final Socket game=new Socket();
        final OutputStream output=new OutputStream(){
            public void write(int b) throws IOException { write(new byte[]{(byte)b},0,1); }
            public void write(byte[] b,int off,int n) throws IOException {
                if (n==0) return;
                while (!closed && ws.queueSize()>2*1024*1024) {
                    try { Thread.sleep(10); } catch (InterruptedException e) { throw new InterruptedIOException(); }
                }
                if (closed || !ws.send(ByteString.of(b,off,n))) throw new EOFException();
            }
        };
        volatile boolean closed;
        Link(boolean control) throws IOException {
            if (stopped) throw new EOFException();
            if (control) pipe.source().timeout().timeout(40,TimeUnit.SECONDS);
            pipe.sink().timeout().timeout(30,TimeUnit.SECONDS);
            ws=client.newWebSocket(request,this);
            links.add(this);
            if (stopped || closed) { close(); throw new EOFException(); }
        }
        public void onMessage(WebSocket socket,ByteString bytes) {
            try { bytes.write(incoming); incoming.flush(); } catch(IOException ex) { close(); }
        }
        public void onFailure(WebSocket socket,Throwable t,Response response) { close(); }
        public void onClosing(WebSocket socket,int code,String reason) { close(); }
        public void close() {
            closed=true;
            links.remove(this);
            if (ws!=null) ws.cancel();
            try { game.close(); } catch (IOException ignored) {}
            try { input.close(); } catch (IOException ignored) {}
            try { pipe.sink().close(); } catch (IOException ignored) {}
        }
    }

    private static void pump(InputStream from,OutputStream to) throws IOException {
        byte[] buf=new byte[32768];
        for (int n;(n=from.read(buf))!=-1;) to.write(buf,0,n);
    }
    private void player(byte[] token) {
        try (Link stream=new Link(false)) {
            stream.game.connect(new InetSocketAddress("127.0.0.1",port),3000);
            stream.game.setTcpNoDelay(true);
            byte[] greeting=Arrays.copyOf("SSRSTRM1".getBytes(UTF_8),24);
            System.arraycopy(token,0,greeting,8,16);
            stream.output.write(greeting);
            // Paper in ordinary online mode expects a Minecraft handshake, not PROXY v2.
            byte[] header=new byte[28];
            new DataInputStream(stream.input).readFully(header);
            if (!ByteString.of(header,0,16).hex().equals("0d0a0d0a000d0a515549540a2111000c")) return;
            new Thread(()->{
                try { pump(stream.game.getInputStream(),stream.output); }
                catch (IOException ignored) {} finally { stream.close(); }
            },"player-out").start();
            pump(stream.input,stream.game.getOutputStream());
        } catch (IOException ignored) { /* player disconnected */ }
    }
    private static synchronized void frame(OutputStream out,int type,byte[] body) throws IOException {
        DataOutputStream msg=new DataOutputStream(out);
        msg.writeShort(body.length+1); msg.writeByte(type); msg.write(body); msg.flush();
    }
    private static byte[] receive(DataInputStream in,int type) throws IOException {
        int n=in.readUnsignedShort();
        if (n<1 || n>1024) throw new IOException("Khung relay không hợp lệ.");
        int kind=in.readUnsignedByte();
        byte[] body=new byte[n-1]; in.readFully(body);
        if (kind==131 && body.length>=2) throw new IOException(new String(body,2,body.length-2,UTF_8));
        if (kind!=type) throw new IOException("Sai giao thức relay.");
        return body;
    }
    void serve(Consumer<String> ready) throws IOException {
        try (Link control=new Link(true)) {
            TlsClientProtocol tls=new TlsClientProtocol(control.input,control.output);
            Peer peer=new Peer();
            tls.connect(peer);
            DataInputStream in=new DataInputStream(tls.getInputStream());
            OutputStream out=tls.getOutputStream();
            ByteArrayOutputStream hello=new ByteArrayOutputStream();
            hello.write(new byte[]{0,2});
            hello.write(key.generatePublicKey().getEncoded());
            hello.write(label.length()); hello.write(label.getBytes(UTF_8)); hello.write(0);
            frame(out,1,hello.toByteArray());
            byte[] nonce=receive(in,129);
            if (nonce.length!=32) throw new IOException("Sai phản hồi xác thực.");
            Ed25519Signer signer=new Ed25519Signer();
            signer.init(true,key);
            for (byte[] part:new byte[][]{"soulshale-relay auth v1\0".getBytes(UTF_8),nonce,peer.exporter})
                signer.update(part,0,part.length);
            frame(out,2,signer.generateSignature());
            DataInputStream registration=new DataInputStream(new ByteArrayInputStream(receive(in,130)));
            registration.skipBytes(registration.readUnsignedByte());
            byte[] address=new byte[registration.readUnsignedByte()];
            registration.readFully(address);
            ready.accept(new String(address,UTF_8));
            ScheduledFuture<?> ping=timer.scheduleWithFixedDelay(()->{
                try { frame(out,3,new byte[8]); } catch (Exception e) { control.close(); }
            },12,12,TimeUnit.SECONDS);
            try {
                while (!stopped) {
                    int size=in.readUnsignedShort(), kind=in.readUnsignedByte();
                    if (size==9 && kind==134) { in.readLong(); continue; }
                    if (kind!=132 || size!=17) throw new IOException("Relay đã đóng.");
                    byte[] token=new byte[16]; in.readFully(token);
                    if (links.size()<=64) new Thread(()->player(token),"player-in").start();
                }
            } finally { ping.cancel(false); }
        } finally {
            for (Link link:links) link.close();
        }
    }
    public void close() {
        stopped=true;
        timer.shutdownNow();
        for (Link link:links) link.close();
    }
}

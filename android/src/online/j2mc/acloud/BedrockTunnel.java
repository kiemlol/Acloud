package online.j2mc.acloud;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntConsumer;
import okhttp3.*;
import okio.ByteString;

/** A dedicated relay connection for one signed Java route. Remote peers are
 * identifiers only. Every local socket connects to the same loopback frontend. */
final class BedrockTunnel implements Closeable {
    private static final int HELLO=0, UDP=1, OPEN=2, DATA=3, CLOSE=4;
    private final OkHttpClient client;
    private final Request request;
    private final InetSocketAddress target;
    private final IntConsumer notify;
    private final Thread worker;
    private volatile boolean stopped;

    BedrockTunnel(OkHttpClient client,Request control,String address,int port,IntConsumer notify) {
        this.client=client;
        this.notify=notify;
        String host=address.split(":",2)[0];
        request=control.newBuilder().url(control.url().newBuilder().encodedPath("/relay/bedrock")
            .addQueryParameter("host",host).build()).build();
        target=new InetSocketAddress("127.0.0.1",port);
        worker=new Thread(this::run,"bedrock-relay");
    }
    void start() { worker.start(); }
    @Override public void close() {
        stopped=true;
        worker.interrupt();
        try { worker.join(1500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
    private void run() {
        int delay=2;
        while (!stopped) {
            try (Selector selector=Selector.open()) {
                Connection connection=new Connection(selector);
                try { connection.pump(); }
                finally {
                    connection.finish();
                    if (connection.endpoint!=null) delay=2;
                }
            } catch (IOException | RuntimeException ignored) { /* reconnect independently of Java */ }
            if (stopped) return;
            notify.accept(0);
            try { Thread.sleep(delay*1000L); } catch (InterruptedException e) { return; }
            delay=Math.min(30,delay*2);
        }
    }

    private final class Connection extends WebSocketListener {
        final Selector selector;
        final Map<Long,Peer> udp=new HashMap<>(),tcp=new HashMap<>();
        final ArrayBlockingQueue<ByteString> inbox=new ArrayBlockingQueue<>(512);
        final ByteBuffer scratch=ByteBuffer.allocate(16384);
        volatile boolean ended;
        WebSocket ws;
        String endpoint;
        int publicPort;
        Connection(Selector selector) { this.selector=selector; }
        void end() { ended=true; selector.wakeup(); }
        @Override public void onFailure(WebSocket w,Throwable t,Response response) { end(); }
        @Override public void onClosing(WebSocket w,int code,String reason) { end(); }
        @Override public void onMessage(WebSocket w,String text) { end(); }
        @Override public void onMessage(WebSocket w,ByteString data) {
            // bedrock.js emits exactly one record per WebSocket message.
            if (data.size()<9 || data.size()>16393 || !inbox.offer(data)) end();
            else selector.wakeup();
        }
        void finish() {
            if (ws!=null) ws.cancel();
            for (SelectionKey key:selector.keys()) {
                try { key.channel().close(); } catch (IOException ignored) {}
            }
        }
        // Legacy clients may use the advertised ports when joining from the server list.
        void publicPong(ByteBuffer data) {
            if (data.remaining()<40 || data.get(0)!=28 || (data.getShort(33)&65535)!=data.limit()-35) return;
            String text=new String(data.array(),35,data.limit()-35,StandardCharsets.UTF_8);
            if (!text.startsWith("MCPE;")) return;
            String[] fields=text.split(";",-1);
            if (fields.length<13) return;
            fields[10]=fields[11]=Integer.toString(publicPort);
            byte[] updated=String.join(";",fields).getBytes(StandardCharsets.UTF_8);
            if (updated.length>4096-35) return;
            data.clear(); data.position(33); data.putShort((short)updated.length).put(updated); data.flip();
        }
        void send(int kind,long peer,ByteBuffer data) {
            int n=data==null?0:data.remaining();
            if (ws.queueSize()>2*1024*1024) { if (kind!=UDP) end(); return; }
            ByteBuffer out=ByteBuffer.allocate(n+9);
            out.putShort((short)n).put((byte)kind).putInt((int)(peer>>>16)).putShort((short)peer);
            if (n>0) out.put(data);
            if (!ws.send(ByteString.of(out.array()))) end();
        }
        void accept(ByteString bytes) throws IOException {
            ByteBuffer b=bytes.asByteBuffer();
            int n=b.getShort()&65535,kind=b.get()&255;
            byte[] ip=new byte[4]; b.get(ip);
            int port=b.getShort()&65535;
            if (port==0 || n!=b.remaining()) throw new IOException("Invalid frame");
            if (endpoint==null) {
                if (kind!=HELLO || n!=0) throw new IOException("Expected Bedrock endpoint");
                publicPort=port;
                endpoint=InetAddress.getByAddress(ip).getHostAddress()+":"+port;
                if (!stopped) notify.accept(port);
                return;
            }
            long id=((ByteBuffer.wrap(ip).getInt()&0xffffffffL)<<16)|port;
            boolean stream=kind!=UDP;
            Map<Long,Peer> group=stream?tcp:udp;
            Peer peer=group.get(id);
            if (kind==CLOSE) { if (peer!=null) peer.remove(false); return; }
            if (kind==OPEN || kind==UDP) {
                if (peer==null) {
                    if (group.size()>=(stream?24:144)) { if (stream) send(CLOSE,id,null); return; }
                    peer=new Peer(id,stream);
                    group.put(id,peer);
                }
                if (stream) return;
            } else if (kind!=DATA || peer==null) return;
            try { peer.input(b); } catch (IOException e) { peer.remove(true); }
        }
        void pump() throws IOException {
            ws=client.newWebSocket(request,this);
            long start=System.nanoTime(),sweep=start;
            while (!ended && !stopped) {
                for (int i=0;i<128;i++) {
                    ByteString next=inbox.poll();
                    if (next==null) break;
                    accept(next);
                }
                if (inbox.isEmpty()) selector.select(500); else selector.selectNow();
                Iterator<SelectionKey> keys=selector.selectedKeys().iterator();
                while (keys.hasNext()) {
                    SelectionKey k=keys.next(); keys.remove();
                    if (!k.isValid()) continue;
                    Peer p=(Peer)k.attachment();
                    try { p.ready(k); } catch (IOException e) { p.remove(true); }
                }
                long now=System.nanoTime();
                if (endpoint==null && now-start>15000000000L) return;
                if (now-sweep>1000000000L) {
                    sweep=now;
                    for (Map<Long,Peer> map:Arrays.asList(udp,tcp))
                        for (Peer p:new ArrayList<>(map.values())) if (now>p.until) p.remove(true);
                }
            }
        }

        final class Peer {
            final long id;
            final DatagramChannel datagram;
            final SocketChannel stream;
            final SelectionKey key;
            final ByteArrayOutputStream head;
            final Deque<ByteBuffer> writes=new ArrayDeque<>();
            boolean header=true;
            int received;
            long until=System.nanoTime()+15000000000L;
            Peer(long id,boolean tcp) throws IOException {
                this.id=id;
                head=tcp?new ByteArrayOutputStream():null;
                datagram=tcp?null:DatagramChannel.open();
                stream=tcp?SocketChannel.open():null;
                SelectableChannel channel=tcp?stream:datagram;
                try {
                    channel.configureBlocking(false);
                    if (!tcp) datagram.connect(target);
                    boolean pending=tcp && !stream.connect(target);
                    key=channel.register(selector,pending?SelectionKey.OP_CONNECT:SelectionKey.OP_READ,this);
                } catch (IOException e) { channel.close(); throw e; }
            }
            void input(ByteBuffer data) throws IOException {
                if (datagram!=null) {
                    if (data.remaining()>4096 || !data.hasRemaining()) return;
                    until=System.nanoTime()+20000000000L;
                    datagram.write(data);
                    return;
                }
                received+=data.remaining();
                if (received>65536 || writes.size()>=128) throw new IOException("Oversized signaling request");
                if (header) {
                    byte[] part=new byte[data.remaining()]; data.get(part); head.write(part);
                    byte[] raw=head.toByteArray();
                    String text=new String(raw,StandardCharsets.ISO_8859_1);
                    int end=text.indexOf("\r\n\r\n");
                    if (end<0) { if (raw.length>16384) throw new IOException("Invalid header"); return; }
                    // Use the relay HELLO for the public ICE candidate, never a client-supplied host.
                    String[] lines=text.substring(0,end).split("\r\n");
                    StringBuilder out=new StringBuilder(lines[0]).append("\r\n");
                    for (int i=1;i<lines.length;i++)
                        if (!lines[i].regionMatches(true,0,"Host:",0,5)) out.append(lines[i]).append("\r\n");
                    out.append("Host: ").append(endpoint).append("\r\n\r\n");
                    writes.add(ByteBuffer.wrap(out.toString().getBytes(StandardCharsets.ISO_8859_1)));
                    header=false;
                    data=ByteBuffer.wrap(raw,end+4,raw.length-end-4);
                }
                if (data.hasRemaining()) writes.add(data);
                if (stream.isConnected()) flush();
            }
            void flush() throws IOException {
                while (!writes.isEmpty()) {
                    ByteBuffer chunk=writes.peek();
                    stream.write(chunk);
                    if (chunk.hasRemaining()) break;
                    writes.remove();
                }
                key.interestOps(SelectionKey.OP_READ|(writes.isEmpty()?0:SelectionKey.OP_WRITE));
            }
            void ready(SelectionKey k) throws IOException {
                if (k.isConnectable() && stream.finishConnect()) flush();
                if (k.isWritable()) flush();
                if (!k.isReadable()) return;
                scratch.clear();
                int n=stream==null?datagram.read(scratch):stream.read(scratch);
                if (n<0) { remove(true); return; }
                if (n>0 && (stream!=null || n<=4096)) {
                    scratch.flip();
                    if (stream==null) publicPong(scratch);
                    send(stream==null?UDP:DATA,id,scratch);
                }
            }
            void remove(boolean remote) {
                (stream==null?udp:tcp).remove(id);
                try { key.channel().close(); } catch (IOException ignored) {}
                if (stream!=null && remote) send(CLOSE,id,null);
            }
        }
    }
}

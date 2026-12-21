package online.j2mc.acloud;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.*;
import okhttp3.*;

/** Exercise real authenticated routes with both Bedrock transports. */
public class BedrockTest {
    private static byte[] ping() throws Exception {
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(buffer);
        out.writeByte(1);
        out.writeLong(123456);
        out.writeLong(0x00ffff00fefefefeL);
        out.writeLong(0xfdfdfdfd12345678L);
        out.writeLong(1);
        return buffer.toByteArray();
    }
    static void run(OkHttpClient http, Request control, String address) throws Exception {
        boolean nativeTest=System.getenv("ACLOUD_NATIVE_TEST")!=null;
        InetAddress loop=InetAddress.getByName("127.0.0.1");
        try (ServerSocket listener=new ServerSocket(0,4,loop);
             DatagramSocket socket=new DatagramSocket(listener.getLocalPort(),loop)) {
            int local=nativeTest?19132:listener.getLocalPort();
            listener.setSoTimeout(5000); socket.setSoTimeout(5000);
            for (int pass=0;pass<2;pass++) {
                CompletableFuture<Integer> ready=new CompletableFuture<>();
                try (BedrockTunnel bridge=new BedrockTunnel(http,control,address,local,p->{if(p!=0)ready.complete(p);})) {
                    bridge.start();
                    int port=ready.get(9,TimeUnit.SECONDS);
                    if (port!=19195) throw new AssertionError("wrong port");
                    try (DatagramSocket a=new DatagramSocket(0,loop); DatagramSocket b=new DatagramSocket(0,loop)) {
                        byte[] ping=ping();
                        for (DatagramSocket player:new DatagramSocket[]{a,b}) {
                            player.setSoTimeout(5000);
                            player.send(new DatagramPacket(ping,ping.length,loop,port));
                            if (!nativeTest) {
                                DatagramPacket packet=new DatagramPacket(new byte[2048],2048);
                                socket.receive(packet);
                                if (!Arrays.equals(ping,Arrays.copyOf(packet.getData(),packet.getLength())))
                                    throw new AssertionError("UDP payload");
                                packet.setData(new byte[]{28,(byte)(player==a?1:2)});
                                socket.send(packet);
                            }
                            DatagramPacket reply=new DatagramPacket(new byte[4096],4096);
                            player.receive(reply);
                            if (nativeTest && !new String(reply.getData(),0,reply.getLength(),StandardCharsets.UTF_8)
                                    .contains(";"+port+";"+port+";")) throw new AssertionError("private port advertised");
                            if (reply.getData()[0]!=28 || reply.getPort()!=port ||
                                (!nativeTest && reply.getData()[1]!=(player==a?1:2))) throw new AssertionError("wrong UDP peer");
                        }
                    }
                    try (Socket player=new Socket(loop,port)) {
                        player.setSoTimeout(5000);
                        OutputStream out=player.getOutputStream();
                        out.write("GET /v1/join HTTP/1.1\r\nHo".getBytes(StandardCharsets.US_ASCII));
                        out.flush(); Thread.sleep(50);
                        out.write("st: example.org\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                        if (!nativeTest) try (Socket received=listener.accept()) {
                            received.setSoTimeout(5000);
                            BufferedReader reader=new BufferedReader(new InputStreamReader(received.getInputStream()));
                            if (!reader.readLine().equals("GET /v1/join HTTP/1.1") ||
                                !reader.readLine().equals("Host: 127.0.0.1:"+port) || !reader.readLine().isEmpty())
                                throw new AssertionError("incorrect public ICE endpoint");
                            received.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                        }
                        String line=new BufferedReader(new InputStreamReader(player.getInputStream())).readLine();
                        if (line==null || !line.contains(" 200 ")) throw new AssertionError("signaling: "+line);
                    }
                    System.out.println("Bedrock "+(nativeTest?"ARM64":"loopback")+" UDP peers and TCP signaling OK on "+port);
                }
                Thread.sleep(200);
            }
        }
    }
}

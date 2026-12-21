package online.j2mc.acloud;
import okhttp3.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;
public class TunnelTest {
    public static void main(String[] args) throws Exception {
        OkHttpClient http=new OkHttpClient();
        try (ServerSocket game=new ServerSocket(0,4,InetAddress.getByName("127.0.0.1"))) {
            Request request=new Request.Builder().url(args[0]).header("Origin","https://test.example.org").build();
            try (Tunnel tunnel=new Tunnel(http,request,args[1],"smile",game.getLocalPort(),new File(args[2]))) {
                CompletableFuture<String> address=new CompletableFuture<>();
                Thread t=new Thread(()->{
                    try { tunnel.serve(address::complete); }
                    catch(Exception e) { address.completeExceptionally(e); }
                });
                t.start();
                String host=address.get(15,TimeUnit.SECONDS);
                if (!host.startsWith("smile.play.example.org:")) throw new AssertionError(host);
                System.out.println(host);
                BedrockTest.run(http,request,host);
                game.setSoTimeout(6000);
                try (Socket player=new Socket("127.0.0.1",Integer.parseInt(host.split(":")[1]))) {
                    player.setSoTimeout(6000);
                    byte[] name=host.split(":")[0].getBytes("UTF-8");
                    ByteArrayOutputStream hello=new ByteArrayOutputStream();
                    hello.write(new byte[]{(byte)(name.length+7),0,(byte)0x81,6,(byte)name.length});
                    hello.write(name); hello.write(new byte[]{99,(byte)221,1});
                    player.getOutputStream().write(hello.toByteArray());
                    try (Socket server=game.accept()) {
                        server.setSoTimeout(6000);
                        byte[] received=new byte[hello.size()];
                        new DataInputStream(server.getInputStream()).readFully(received);
                        if (!java.util.Arrays.equals(received,hello.toByteArray())) throw new AssertionError();
                        server.getOutputStream().write(42);
                        if (player.getInputStream().read()!=42) throw new AssertionError();
                        System.out.println("PROXY stripped and bidirectional Minecraft stream OK");
                    }
                }
            }
        } finally { http.dispatcher().executorService().shutdownNow(); http.connectionPool().evictAll(); }
    }
}

package online.j2mc.dashboard;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.concurrent.CountDownLatch;

public final class StartupWatchTest {
    public static void main(String[] args) throws Exception {
        StartupWatch watch = new StartupWatch();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream pipe = new PrintStream(output);
        CountDownLatch gate = new CountDownLatch(1);
        Thread server = new Thread(() -> {
            try { gate.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }, "private-server-name");
        server.start();
        try {
            watch.report(pipe, server, 20);
            String text = output.toString("UTF-8");
            if (!text.contains("[Acloud]") || !text.contains("20 ") || text.contains("private-server-name"))
                throw new AssertionError(text);
            watch.finish();
            watch.report(pipe, server, 60);
            if (!text.equals(output.toString("UTF-8"))) throw new AssertionError("late startup report");
        } finally {
            gate.countDown();
            server.join();
        }
        System.out.println("Startup diagnostics and cancellation OK");
    }
}

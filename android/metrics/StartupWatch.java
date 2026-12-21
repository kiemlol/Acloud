package online.j2mc.dashboard;

import java.io.PrintStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The scheduler itself can be blocked during startup. Never query Bukkit off-thread. */
final class StartupWatch {
    private final CountDownLatch finished = new CountDownLatch(1);

    void start(PrintStream pipe) {
        Thread server = Thread.currentThread();
        Thread.ofPlatform().daemon().name("Acloud startup diagnostics").start(() -> {
            try {
                if (finished.await(20, TimeUnit.SECONDS)) return;
                report(pipe, server, 20);
                if (!finished.await(40, TimeUnit.SECONDS)) report(pipe, server, 60);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
    }

    void finish() {
        finished.countDown();
    }

    void report(PrintStream pipe, Thread server, int seconds) {
        Thread.State state = server.getState();
        StackTraceElement[] frames = server.getStackTrace();
        if (finished.getCount() == 0 || !server.isAlive()) return;
        // Avoid paths, command arguments and player data in console screenshots.
        pipe.println("[Acloud] Chờ tick đầu tiên của Paper " + seconds + " giây · " + state);
        for (int i = 0; i < Math.min(frames.length, 10); i++) {
            StackTraceElement frame = frames[i];
            pipe.println("  " + frame.getClassName() + "." + frame.getMethodName() + ":" + frame.getLineNumber());
        }
    }
}

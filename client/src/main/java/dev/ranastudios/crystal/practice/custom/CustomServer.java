package dev.ranastudios.crystal.practice.custom;

import com.mojang.logging.LogUtils;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * One Custom world's Paper server (D-59): started with the game's own Java, {@code -Xmx} from
 * Crystal Options, {@code --nogui}, the world folder as its working directory. Its output is read
 * on its own thread; it is ready when Paper says "Done" and its port answers. Stopping sends
 * {@code stop}, then kills it after 10 s. While it runs, {@code server.pid} in the world folder
 * lets the next launch clean it up if the game crashed.
 */
public final class CustomServer {
    private static final Logger LOGGER = LogUtils.getLogger();

    public enum State { STARTING, READY, STOPPING, STOPPED, FAILED }

    private final Path dir;
    private final int port;
    private volatile State state = State.STARTING;
    private volatile @Nullable String error;
    private final ArrayDeque<String> log = new ArrayDeque<>();
    private @Nullable Process process;
    private @Nullable Writer stdin;

    private CustomServer(Path dir, int port) {
        this.dir = dir;
        this.port = port;
    }

    public Path dir() {
        return dir;
    }

    public int port() {
        return port;
    }

    public State state() {
        return state;
    }

    public @Nullable String error() {
        return error;
    }

    /** The server's last 400 output lines (the self test reads which plugins it enabled). */
    public synchronized List<String> log() {
        return List.copyOf(log);
    }

    public @Nullable Process process() {
        return process;
    }

    /** A free port on this computer. */
    public static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            s.setReuseAddress(true);
            return s.getLocalPort();
        }
    }

    /** Starts Paper in {@code dir} (server.properties already written with {@code port}). */
    public static CustomServer start(Path dir, Path paperJar, int port, int ramMb) throws IOException {
        CustomServer s = new CustomServer(dir, port);
        Path javaExe = Path.of(System.getProperty("java.home"), "bin", System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java");
        // Paper unpacks and patches Minecraft once, into a folder every Custom world shares
        Path shared = paperJar.toAbsolutePath().getParent().resolve("paper-cache");
        ProcessBuilder pb = new ProcessBuilder(javaExe.toString(), "-Xmx" + ramMb + "M", "-Xms" + Math.min(ramMb, 512) + "M",
            "-DbundlerRepoDir=" + shared, "-jar", paperJar.toAbsolutePath().toString(), "--nogui").directory(dir.toFile()).redirectErrorStream(true);
        Process p = pb.start();
        s.process = p;
        s.stdin = new OutputStreamWriter(p.getOutputStream(), StandardCharsets.UTF_8);
        long started = p.info().startInstant().map(java.time.Instant::toEpochMilli).orElse(0L);
        Files.writeString(dir.resolve("server.pid"), p.pid() + " " + started);
        Thread reader = new Thread(() -> s.read(p), "Crystal custom server " + dir.getFileName());
        reader.setDaemon(true);
        reader.start();
        return s;
    }

    private void read(Process p) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                synchronized (this) {
                    log.addLast(line);
                    while (log.size() > 400) {
                        log.removeFirst();
                    }
                }
                if (state == State.STARTING && line.contains("Done (") && answers()) {
                    state = State.READY;
                    LOGGER.info("Crystal custom: server {} ready on port {}", dir.getFileName(), port);
                }
                if (line.contains("FAILED TO BIND TO PORT") || line.contains("You need to agree to the EULA")) {
                    error = line.trim();
                }
            }
        } catch (IOException ignored) {
            // The process went away
        }
        try {
            int code = p.waitFor();
            if (state == State.STARTING) {
                state = State.FAILED;
                if (error == null) {
                    error = "the server stopped while starting (exit " + code + ")";
                }
            } else if (state != State.FAILED) {
                state = State.STOPPED;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        cleanPid();
        LOGGER.info("Crystal custom: server {} {}", dir.getFileName(), state == State.FAILED ? "failed: " + error : "stopped");
    }

    private boolean answers() {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 1000);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Saves and stops it: {@code stop} on its console, killed after 10 s. Blocks up to that long. */
    public void stop() {
        Process p = process;
        if (p == null || !p.isAlive()) {
            state = state == State.FAILED ? State.FAILED : State.STOPPED;
            cleanPid();
            return;
        }
        state = State.STOPPING;
        try {
            Writer w = stdin;
            if (w != null) {
                w.write("stop\n");
                w.flush();
            }
        } catch (IOException ignored) {
            // Its console is gone: it will be killed below
        }
        try {
            if (!p.waitFor(10, TimeUnit.SECONDS)) {
                LOGGER.warn("Crystal custom: server {} didn't stop in 10 s, killing it", dir.getFileName());
                p.destroyForcibly();
                p.waitFor(5, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
        }
        state = State.STOPPED;
        cleanPid();
    }

    private void cleanPid() {
        try {
            Files.deleteIfExists(dir.resolve("server.pid"));
        } catch (IOException ignored) {
            // Cleaned up on the next launch instead
        }
    }

    /**
     * After a crash: a server.pid in {@code dir} whose process is still a Java process running from
     * this folder is killed, and the file removed. True if one was killed.
     */
    public static boolean cleanUpAfterCrash(Path dir) {
        Path pidFile = dir.resolve("server.pid");
        if (!Files.isRegularFile(pidFile)) {
            return false;
        }
        boolean killed = false;
        try {
            // "pid start-time": the same number and the same start time is our server, not a program that reused the number
            String[] parts = Files.readString(pidFile).trim().split("\\s+");
            long pid = Long.parseLong(parts[0]);
            long started = parts.length > 1 ? Long.parseLong(parts[1]) : -1L;
            var handle = ProcessHandle.of(pid);
            if (handle.isPresent() && handle.get().isAlive()) {
                long now = handle.get().info().startInstant().map(java.time.Instant::toEpochMilli).orElse(-2L);
                if (started > 0 && Math.abs(now - started) < 1000) {
                    handle.get().destroyForcibly();
                    killed = true;
                    LOGGER.info("Crystal custom: killed server {} left running by a crash (pid {})", dir.getFileName(), pid);
                }
            }
        } catch (IOException | NumberFormatException ignored) {
            // A broken pid file: just remove it
        }
        try {
            Files.deleteIfExists(pidFile);
        } catch (IOException ignored) {
            // Next time
        }
        return killed;
    }
}

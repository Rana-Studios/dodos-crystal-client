package dev.ranastudios.crystal.boot;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * The helper {@link FileSwap} starts as the game exits, with one argument: a file of tab-separated
 * steps, run in order:
 * <pre>
 * wait   &lt;pid&gt;                     until that process is gone (60 s at most)
 * swap   &lt;old&gt; &lt;next&gt; &lt;final&gt;    delete old, rename next to final (a pack update)
 * move   &lt;from&gt; &lt;to&gt;              rename (a mod turned off on the Mods screen)
 * clear  &lt;file&gt;                    delete it if every step so far worked
 * launch &lt;java&gt; &lt;argfile&gt;          start the game again (Restart now)
 * </pre>
 * Runs outside the game with only CC's jar on its classpath, so it uses JDK classes only.
 */
public final class FileSwapHelper {
    private FileSwapHelper() {}

    public static void main(String[] args) throws Exception {
        Path opsFile = Path.of(args[0]);
        List<String> ops = Files.readAllLines(opsFile, StandardCharsets.UTF_8);
        Files.deleteIfExists(opsFile);
        boolean ok = true;
        boolean moved = true;
        for (String line : ops) {
            String[] a = line.split("\t");
            switch (a[0]) {
                case "wait" -> {
                    long pid = Long.parseLong(a[1]);
                    long until = System.currentTimeMillis() + 60_000;
                    while (ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false) && System.currentTimeMillis() < until) {
                        Thread.sleep(200);
                    }
                }
                case "swap" -> ok &= retry(() -> {
                    Files.deleteIfExists(Path.of(a[1]));
                    Files.move(Path.of(a[2]), Path.of(a[3]), StandardCopyOption.REPLACE_EXISTING);
                });
                // In order, stopping at the first that fails: a mod going on may replace one that
                // couldn't be turned off (the next launch tries the rest, ModToggles.leftovers)
                case "move" -> {
                    moved &= moved && (!Files.exists(Path.of(a[1])) || retry(() -> Files.move(Path.of(a[1]), Path.of(a[2]))));
                    ok &= moved;
                }
                case "clear" -> {
                    if (ok) {
                        Files.deleteIfExists(Path.of(a[1]));
                    }
                }
                case "launch" -> {
                    ProcessBuilder pb = new ProcessBuilder(a[1], "@" + a[2])
                        .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
                    // A fresh game, not a fast-restart child: nobody waits for it, and it deletes the argfile
                    pb.environment().remove(FastRestart.ENV_CHILD);
                    pb.environment().remove(FastRestart.ENV_T0);
                    pb.environment().put(FastRestart.ENV_ARGFILE, a[2]);
                    Process game = pb.start();
                    // The argfile holds the session token: the game deletes it as it starts; if the
                    // game dies before that (Fabric refusing a mod), it goes here
                    Path argfile = Path.of(a[2]);
                    long until = System.currentTimeMillis() + 120_000;
                    while (game.isAlive() && Files.exists(argfile) && System.currentTimeMillis() < until) {
                        Thread.sleep(250);
                    }
                    if (!game.isAlive()) {
                        Files.deleteIfExists(argfile);
                    }
                }
                default -> { }
            }
        }
    }

    private interface Step {
        void run() throws Exception;
    }

    private static boolean retry(Step s) throws InterruptedException {
        for (int tries = 0; tries < 50; tries++) {
            try {
                s.run();
                return true;
            } catch (Exception e) {
                Thread.sleep(200); // the game may still be letting go of the file
            }
        }
        return false;
    }
}

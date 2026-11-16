package dev.ranastudios.crystal.practice;

import net.minecraft.util.Util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Moves a folder to the system Recycle Bin / Trash. Minecraft runs headless,
 * so java.awt.Desktop can't do it; this asks the OS shell instead. The path
 * goes through an environment variable, never into the command text.
 */
public final class Trash {
    private Trash() {}

    /** Blocking; call off the render thread. Works for a folder or a file; throws if it is still there afterwards. */
    public static void move(Path dir) throws IOException {
        Path abs = dir.toAbsolutePath().normalize();
        List<String> cmd = switch (Util.getPlatform()) {
            case WINDOWS -> List.of("powershell", "-NoProfile", "-NonInteractive", "-Command",
                "Add-Type -AssemblyName Microsoft.VisualBasic; "
                    + "[Microsoft.VisualBasic.FileIO.FileSystem]::" + (Files.isDirectory(abs) ? "DeleteDirectory" : "DeleteFile")
                    + "($env:CRYSTAL_TRASH, 'OnlyErrorDialogs', 'SendToRecycleBin')");
            case OSX -> List.of("osascript", "-e", "tell application \"Finder\" to delete POSIX file (system attribute \"CRYSTAL_TRASH\")");
            default -> List.of("gio", "trash", "--", abs.toString());
        };
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        pb.environment().put("CRYSTAL_TRASH", abs.toString());
        Process p = pb.start();
        p.getInputStream().transferTo(java.io.OutputStream.nullOutputStream());
        try {
            if (!p.waitFor(30, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IOException("Recycle Bin timed out");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
        if (Files.exists(abs)) {
            throw new IOException("could not move to the Recycle Bin (exit " + p.exitValue() + ")");
        }
    }
}

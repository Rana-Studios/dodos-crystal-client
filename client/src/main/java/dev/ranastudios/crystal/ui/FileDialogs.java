package dev.ranastudios.crystal.ui;

import com.mojang.logging.LogUtils;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Native open/save dialogs (tinyfd, bundled with Minecraft's LWJGL). Each runs
 * on its own thread so the game keeps rendering behind it; the callback runs on
 * that thread too, so it can do file work before handing back to the client.
 */
public final class FileDialogs {
    private static final Logger LOGGER = LogUtils.getLogger();

    private FileDialogs() {}

    public static void saveZip(String title, String suggested, Consumer<Path> then) {
        start(() -> {
            String chosen;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer filter = stack.mallocPointer(1);
                filter.put(stack.UTF8("*.zip")).flip();
                chosen = TinyFileDialogs.tinyfd_saveFileDialog(title, suggested, filter, "Zip");
            }
            if (chosen != null) {
                Path p = Path.of(chosen);
                then.accept(p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".zip") ? p : Path.of(chosen + ".zip"));
            }
        });
    }

    public static void openZip(String title, Consumer<Path> then) {
        start(() -> {
            String chosen;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer filter = stack.mallocPointer(1);
                filter.put(stack.UTF8("*.zip")).flip();
                chosen = TinyFileDialogs.tinyfd_openFileDialog(title, null, filter, "Zip", false);
            }
            if (chosen != null) {
                then.accept(Path.of(chosen));
            }
        });
    }

    private static void start(Runnable dialog) {
        Thread t = new Thread(() -> {
            try {
                dialog.run();
            } catch (RuntimeException e) {
                LOGGER.warn("Crystal: file dialog failed", e);
            }
        }, "crystal-file-dialog");
        t.setDaemon(true);
        t.start();
    }
}

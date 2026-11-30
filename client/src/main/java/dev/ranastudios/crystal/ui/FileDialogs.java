package dev.ranastudios.crystal.ui;

import com.mojang.logging.LogUtils;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Native open/save dialogs for zip files. The game keeps rendering behind them, and the callback runs on a thread of
 * its own, so it can do file work before handing back to the client. 1.21.x uses tinyfd (bundled with Minecraft's
 * LWJGL); 26.1 moved Minecraft to SDL3, which has its own dialogs (M10, D-68).
 */
public final class FileDialogs {
    private static final Logger LOGGER = LogUtils.getLogger();

    private FileDialogs() {}

    public static void saveZip(String title, String suggested, Consumer<Path> then) {
        choose(true, title, suggested, chosen -> {
            Path p = Path.of(chosen);
            then.accept(p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".zip") ? p : Path.of(chosen + ".zip"));
        });
    }

    public static void openZip(String title, Consumer<Path> then) {
        choose(false, title, null, chosen -> then.accept(Path.of(chosen)));
    }

    //? if >=26.1 {
    /*private static void choose(boolean save, String title, @Nullable String suggested, Consumer<String> then) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        // SDL dialogs are opened from the main thread; SDL keeps pointers to the filter and its strings until it calls
        // back, so they live off the Java heap until then and are freed on the main thread afterwards
        mc.execute(() -> {
            java.nio.ByteBuffer name = org.lwjgl.system.MemoryUtil.memUTF8("Zip");
            java.nio.ByteBuffer pattern = org.lwjgl.system.MemoryUtil.memUTF8("zip");
            org.lwjgl.sdl.SDL_DialogFileFilter.Buffer filters = org.lwjgl.sdl.SDL_DialogFileFilter.calloc(1);
            filters.get(0).set(name, pattern);
            int props = org.lwjgl.sdl.SDLProperties.SDL_CreateProperties();
            org.lwjgl.sdl.SDL_DialogFileCallback[] callback = new org.lwjgl.sdl.SDL_DialogFileCallback[1];
            callback[0] = org.lwjgl.sdl.SDL_DialogFileCallback.create((userdata, files, filter) -> {
                // files: null on an error, an empty list when cancelled, else the chosen paths
                String chosen = null;
                if (files == 0L) {
                    LOGGER.warn("Crystal: file dialog failed: {}", org.lwjgl.sdl.SDLError.SDL_GetError());
                } else if (org.lwjgl.system.MemoryUtil.memGetAddress(files) != 0L) {
                    chosen = org.lwjgl.system.MemoryUtil.memUTF8(org.lwjgl.system.MemoryUtil.memGetAddress(files));
                }
                mc.execute(() -> {
                    callback[0].free();
                    filters.free();
                    org.lwjgl.system.MemoryUtil.memFree(name);
                    org.lwjgl.system.MemoryUtil.memFree(pattern);
                    org.lwjgl.sdl.SDLProperties.SDL_DestroyProperties(props);
                });
                if (chosen != null) {
                    String path = chosen;
                    start(() -> then.accept(path));
                }
            });
            org.lwjgl.sdl.SDLProperties.SDL_SetPointerProperty(props, org.lwjgl.sdl.SDLDialog.SDL_PROP_FILE_DIALOG_FILTERS_POINTER, filters.address());
            org.lwjgl.sdl.SDLProperties.SDL_SetNumberProperty(props, org.lwjgl.sdl.SDLDialog.SDL_PROP_FILE_DIALOG_NFILTERS_NUMBER, 1);
            org.lwjgl.sdl.SDLProperties.SDL_SetPointerProperty(props, org.lwjgl.sdl.SDLDialog.SDL_PROP_FILE_DIALOG_WINDOW_POINTER, mc.getWindow().handle());
            org.lwjgl.sdl.SDLProperties.SDL_SetStringProperty(props, org.lwjgl.sdl.SDLDialog.SDL_PROP_FILE_DIALOG_TITLE_STRING, title);
            if (suggested != null) {
                org.lwjgl.sdl.SDLProperties.SDL_SetStringProperty(props, org.lwjgl.sdl.SDLDialog.SDL_PROP_FILE_DIALOG_LOCATION_STRING, suggested);
            }
            org.lwjgl.sdl.SDLDialog.SDL_ShowFileDialogWithProperties(
                save ? org.lwjgl.sdl.SDLDialog.SDL_FILEDIALOG_SAVEFILE : org.lwjgl.sdl.SDLDialog.SDL_FILEDIALOG_OPENFILE, callback[0], 0L, props);
        });
    }
    *///?} else {
    private static void choose(boolean save, String title, @Nullable String suggested, Consumer<String> then) {
        start(() -> {
            String chosen;
            try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
                org.lwjgl.PointerBuffer filter = stack.mallocPointer(1);
                filter.put(stack.UTF8("*.zip")).flip();
                chosen = save
                    ? org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_saveFileDialog(title, suggested, filter, "Zip")
                    : org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog(title, null, filter, "Zip", false);
            }
            if (chosen != null) {
                then.accept(chosen);
            }
        });
    }
    //?}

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

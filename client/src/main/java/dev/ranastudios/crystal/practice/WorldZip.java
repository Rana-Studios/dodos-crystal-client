package dev.ranastudios.crystal.practice;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Export and import of practice worlds as .zip. Imports come from strangers, so
 * every entry is checked before anything is written: no path may leave the new
 * world folder, and size and entry count are capped by bytes actually read.
 */
public final class WorldZip {
    /** Real practice worlds are a few MB; this only stops zip bombs. */
    public static final long MAX_BYTES = 512L * 1024 * 1024;
    public static final int MAX_ENTRIES = 20_000;

    public static final class BadZipException extends IOException {
        public BadZipException(String message) {
            super(message);
        }
    }

    private WorldZip() {}

    /** Zips the world folder with crystal.json at the zip's root. */
    public static void export(Path worldDir, Path zipFile) throws IOException {
        Path tmp = zipFile.resolveSibling(zipFile.getFileName() + ".tmp");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tmp));
             Stream<Path> files = Files.walk(worldDir)) {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile).sorted()::iterator) {
                Path rel = worldDir.relativize(file);
                if (WorldStore.skipped(rel)) {
                    continue;
                }
                zip.putNextEntry(new ZipEntry(rel.toString().replace('\\', '/')));
                Files.copy(file, zip);
                zip.closeEntry();
            }
        }
        Files.move(tmp, zipFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Extracts into {@code target}, which must not exist yet. Accepts crystal.json
     * at the zip root or inside one top-level folder (how most people zip a folder).
     * On any failure the partial folder is removed.
     */
    public static void extract(Path zipFile, Path target, long maxBytes, int maxEntries) throws IOException {
        String prefix = rootPrefix(zipFile, maxEntries);
        if (Files.exists(target)) {
            throw new IOException("target exists: " + target);
        }
        Path base = target.toAbsolutePath().normalize();
        Files.createDirectories(base);
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(zipFile))) {
            long total = 0;
            byte[] buf = new byte[64 * 1024];
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                String name = e.getName();
                if (!name.startsWith(prefix)) {
                    continue;
                }
                String rel = name.substring(prefix.length());
                if (rel.isEmpty()) {
                    continue;
                }
                Path out = safeResolve(base, rel);
                if (e.isDirectory()) {
                    Files.createDirectories(out);
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (OutputStream os = Files.newOutputStream(out)) {
                    for (int n; (n = zip.read(buf)) > 0; ) {
                        total += n;
                        if (total > maxBytes) {
                            throw new BadZipException("unpacks to more than " + maxBytes / (1024 * 1024) + " MB");
                        }
                        os.write(buf, 0, n);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            deleteTree(base);
            throw e;
        }
    }

    /** "" or "folder/" — wherever crystal.json sits. Rejects unsafe names up front. */
    static String rootPrefix(Path zipFile, int maxEntries) throws IOException {
        List<String> metas = new ArrayList<>();
        int count = 0;
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(zipFile))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (++count > maxEntries) {
                    throw new BadZipException("more than " + maxEntries + " files");
                }
                String name = e.getName();
                // Checked against a dummy base: same rules as the real extraction
                safeResolve(Path.of("/zipcheck").toAbsolutePath(), name);
                String[] parts = name.split("/");
                if (parts[parts.length - 1].equals(WorldStore.META) && parts.length <= 2 && !e.isDirectory()) {
                    metas.add(parts.length == 1 ? "" : parts[0] + "/");
                }
            }
        }
        if (metas.size() != 1) {
            throw new BadZipException(metas.isEmpty() ? "not a Crystal world (no crystal.json)" : "more than one world in the zip");
        }
        return metas.getFirst();
    }

    /** Resolves a zip entry name under base, refusing anything that could land outside it. */
    static Path safeResolve(Path base, String name) throws BadZipException {
        if (name.isEmpty() || name.contains("\\") || name.contains(":") || name.startsWith("/") || name.contains("\0")) {
            throw new BadZipException("unsafe path in zip: " + name);
        }
        for (String part : name.split("/")) {
            if (part.equals("..")) {
                throw new BadZipException("unsafe path in zip: " + name);
            }
        }
        Path out = base.resolve(name).normalize();
        if (!out.startsWith(base)) {
            throw new BadZipException("unsafe path in zip: " + name);
        }
        return out;
    }

    public static void deleteTree(Path dir) {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) walk.sorted(java.util.Comparator.reverseOrder())::iterator) {
                Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Extracts {@code .zip} and {@code .tar.gz} archives without extra libraries. Entries that would end up outside the
 * target directory (absolute paths, {@code ..}, links pointing outside) are refused, and the total size is limited.
 * Tar entries keep their execute permission on macOS and Linux, symbolic links are recreated there.
 */
final class Archives {

    /** The largest total size that is extracted. */
    private static final long MAX_TOTAL_BYTES = 4L * 1024 * 1024 * 1024;
    /** The size of a tar block. */
    private static final int BLOCK = 512;

    /** Not instantiable. */
    private Archives() {
    }

    /**
     * Extracts an archive, the format is taken from the file name.
     *
     * @param archive verified archive on disk
     * @param name original archive name including its format extension
     * @param target  the directory to extract into
     * @throws IOException if the archive is broken, unsupported or unsafe
     */
    static void extract(Path archive, String name, Path target) throws IOException {
        name = name.toLowerCase(Locale.ROOT);
        Files.createDirectories(target);
        Path root = target.toAbsolutePath().normalize();
        if (name.endsWith(".zip")) extractZip(archive, root);
        else if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) extractTarGz(archive, root);
        else throw new IOException("Unsupported archive " + name);
    }

    /**
     * @param archive the zip file
     * @param root    the normalized target directory
     * @throws IOException if extracting fails
     */
    private static void extractZip(Path archive, Path root) throws IOException {
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(Files.newInputStream(archive)))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                Path path = resolve(root, entry.getName());
                if (entry.isDirectory()) {
                    Files.createDirectories(path);
                    continue;
                }
                Files.createDirectories(path.getParent());
                total += copy(zip, path, Long.MAX_VALUE, MAX_TOTAL_BYTES - total);
            }
        }
    }

    /**
     * Reads a gzip compressed tar file: ustar, GNU long names and pax path headers.
     *
     * @param archive the tar.gz file
     * @param root    the normalized target directory
     * @throws IOException if extracting fails
     */
    private static void extractTarGz(Path archive, Path root) throws IOException {
        long total = 0;
        try (InputStream in = new GZIPInputStream(new BufferedInputStream(Files.newInputStream(archive)), 65536)) {
            byte[] header = new byte[BLOCK];
            String longName = null;
            String longLink = null;
            while (true) {
                if (!readBlock(in, header)) break;
                if (isZero(header)) break;
                String name = text(header, 0, 100);
                int mode = (int) octal(header, 100, 8);
                long size = octal(header, 124, 12);
                char type = (char) header[156];
                String link = text(header, 157, 100);
                if ("ustar".equals(text(header, 257, 5))) {
                    String prefix = text(header, 345, 155);
                    if (!prefix.isEmpty()) name = prefix + "/" + name;
                }
                if (type == 'L' || type == 'K' || type == 'x' || type == 'g') {
                    String data = new String(readData(in, size), StandardCharsets.UTF_8);
                    if (type == 'L') longName = trimNul(data);
                    else if (type == 'K') longLink = trimNul(data);
                    else if (type == 'x') {
                        String path = pax(data, "path");
                        String linkPath = pax(data, "linkpath");
                        if (path != null) longName = path;
                        if (linkPath != null) longLink = linkPath;
                    }
                    continue;
                }
                if (longName != null) name = longName;
                if (longLink != null) link = longLink;
                longName = null;
                longLink = null;
                Path path = resolve(root, name);
                switch (type) {
                    case '5' -> {
                        Files.createDirectories(path);
                        skip(in, size);
                    }
                    case '2' -> {
                        skip(in, size);
                        symlink(root, path, link);
                    }
                    case '1' -> {
                        skip(in, size);
                        Path source = resolve(root, link);
                        if (Files.isRegularFile(source) && (!Files.exists(path) || !Files.isSameFile(source, path))) {
                            Files.createDirectories(path.getParent());
                            Files.deleteIfExists(path);
                            try (InputStream linked = Files.newInputStream(source)) {
                                total += copy(linked, path, Files.size(source), MAX_TOTAL_BYTES - total);
                            }
                        }
                    }
                    case '0', '\0', '7' -> {
                        Files.createDirectories(path.getParent());
                        total += copy(in, path, size, MAX_TOTAL_BYTES - total);
                        skip(in, padding(size));
                        applyMode(path, mode);
                    }
                    default -> skip(in, size + padding(size));
                }
            }
        }
    }

    /**
     * Resolves an entry name inside the target directory.
     *
     * @param root the normalized target directory
     * @param name the entry name
     * @return the path of the entry
     * @throws IOException if the entry would end up outside the target directory
     */
    private static Path resolve(Path root, String name) throws IOException {
        String clean = name.replace('\\', '/');
        if (clean.startsWith("/") || clean.matches("^[A-Za-z]:.*")) throw new IOException("Archive entry with an absolute path: " + name);
        Path path = root.resolve(clean).normalize();
        if (!path.startsWith(root)) throw new IOException("Archive entry outside the target directory: " + name);
        return path;
    }

    /**
     * Creates a symbolic link if it stays inside the target directory. Skipped on Windows.
     *
     * @param root   the normalized target directory
     * @param path   the link
     * @param target the link target as stored in the archive
     * @throws IOException if the link points outside the target directory
     */
    private static void symlink(Path root, Path path, String target) throws IOException {
        if (OperatingSystem.isWindows() || target == null || target.isEmpty()) return;
        Path linkTarget = Path.of(target);
        if (linkTarget.isAbsolute() || !path.getParent().resolve(linkTarget).normalize().startsWith(root)) {
            throw new IOException("Archive link outside the target directory: " + target);
        }
        Files.createDirectories(path.getParent());
        Files.deleteIfExists(path);
        Files.createSymbolicLink(path, linkTarget);
    }

    /**
     * Copies a number of bytes into a file.
     *
     * @param in    the source
     * @param file  the file
     * @param size  how many bytes to copy, {@code Long.MAX_VALUE} for everything
     * @param limit how many bytes may still be written in total
     * @return the bytes written
     * @throws IOException if reading or writing fails or the limit is exceeded
     */
    private static long copy(InputStream in, Path file, long size, long limit) throws IOException {
        byte[] buffer = new byte[65536];
        long written = 0;
        DownloadManager.Job job = DownloadManager.current();
        try (OutputStream out = Files.newOutputStream(file)) {
            while (written < size) {
                if (job != null) job.checkpoint();
                int read = in.read(buffer, 0, (int) Math.min(buffer.length, size - written));
                if (read < 0) {
                    if (size == Long.MAX_VALUE) break;
                    throw new EOFException("Unexpected end of the archive");
                }
                written += read;
                if (written > limit) throw new IOException("The archive is too large");
                out.write(buffer, 0, read);
                if (job != null) job.recordWritten(read);
            }
        }
        return written;
    }

    /**
     * Sets the execute permission of a file if the tar mode has one. Only on macOS and Linux.
     *
     * @param file the file
     * @param mode the tar mode
     */
    private static void applyMode(Path file, int mode) {
        if (OperatingSystem.isWindows() || (mode & 0111) == 0) return;
        try {
            Set<PosixFilePermission> permissions = EnumSet.copyOf(Files.getPosixFilePermissions(file));
            permissions.addAll(EnumSet.of(PosixFilePermission.OWNER_EXECUTE, PosixFilePermission.GROUP_EXECUTE, PosixFilePermission.OTHERS_EXECUTE));
            Files.setPosixFilePermissions(file, permissions);
        } catch (IOException | UnsupportedOperationException ignored) {
        }
    }

    /**
     * @param in     the stream
     * @param header the block to fill
     * @return {@code false} at the end of the stream
     * @throws IOException if reading fails in the middle of a block
     */
    private static boolean readBlock(InputStream in, byte[] header) throws IOException {
        int read = in.readNBytes(header, 0, BLOCK);
        if (read == 0) return false;
        if (read < BLOCK) throw new EOFException("Unexpected end of the archive");
        return true;
    }

    /**
     * @param in   the stream
     * @param size the size of the data
     * @return the data, the padding is skipped
     * @throws IOException if reading fails or the data is too large
     */
    private static byte[] readData(InputStream in, long size) throws IOException {
        if (size < 0 || size > 1024 * 1024) throw new IOException("Invalid archive header");
        byte[] data = in.readNBytes((int) size);
        if (data.length < size) throw new EOFException("Unexpected end of the archive");
        skip(in, padding(size));
        return data;
    }

    /**
     * @param in    the stream
     * @param count how many bytes to skip
     * @throws IOException if the stream ends early
     */
    private static void skip(InputStream in, long count) throws IOException {
        if (count <= 0) return;
        in.skipNBytes(count);
    }

    /**
     * @param size the size of an entry
     * @return the padding up to the next block
     */
    private static long padding(long size) {
        long rest = size % BLOCK;
        return rest == 0 ? 0 : BLOCK - rest;
    }

    /**
     * @param block a block
     * @return {@code true} if it only contains zeros
     */
    private static boolean isZero(byte[] block) {
        for (byte b : block) if (b != 0) return false;
        return true;
    }

    /**
     * @param block  a header block
     * @param offset the start
     * @param length the length
     * @return the text up to the first zero byte
     */
    private static String text(byte[] block, int offset, int length) {
        int end = offset;
        while (end < offset + length && block[end] != 0) end++;
        return new String(block, offset, end - offset, StandardCharsets.UTF_8);
    }

    /**
     * @param block  a header block
     * @param offset the start
     * @param length the length
     * @return the octal number of the field
     * @throws IOException if the field is no number
     */
    private static long octal(byte[] block, int offset, int length) throws IOException {
        String value = text(block, offset, length).trim();
        if (value.isEmpty()) return 0;
        try {
            return Long.parseLong(value, 8);
        } catch (NumberFormatException e) {
            throw new IOException("Invalid archive header");
        }
    }

    /**
     * @param value a text that may end with zero bytes or a line break
     * @return the text without them
     */
    private static String trimNul(String value) {
        int end = value.indexOf('\0');
        return (end < 0 ? value : value.substring(0, end)).strip();
    }

    /**
     * @param data the records of a pax header
     * @param key  the key
     * @return the value or {@code null} if the key is missing
     */
    private static String pax(String data, String key) {
        for (String line : data.split("\n")) {
            int space = line.indexOf(' ');
            int equals = line.indexOf('=');
            if (space < 0 || equals < space) continue;
            if (line.substring(space + 1, equals).equals(key)) return line.substring(equals + 1);
        }
        return null;
    }
}

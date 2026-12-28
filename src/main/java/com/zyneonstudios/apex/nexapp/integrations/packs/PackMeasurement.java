package com.zyneonstudios.apex.nexapp.integrations.packs;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The pack part of the measurement ({@code --measure}): a test instance with a large world, a large resource pack and
 * many small files, exported as {@code .nexpack} and imported again, with the time and the highest heap use of both
 * steps. Only used by the measurement, never in a normal start.
 */
public final class PackMeasurement {

    /** The name of the test instance in the library. */
    public static final String INSTANCE_NAME = "Measurement";

    /** The top level folders of the test instance that go into the pack. */
    private static final List<String> INCLUDED = List.of("saves", "resourcepacks", "config");

    /** The size of one region file of the test world, in megabytes. */
    private static final int REGION_MB = 32;

    /** One megabyte. */
    private static final int MEGABYTE = 1024 * 1024;

    /**
     * How large the test instance is.
     *
     * @param worldMb    the size of the world, in megabytes, split into region files of {@link #REGION_MB}
     * @param packMb     the size of the resource pack, in megabytes
     * @param smallFiles how many small files the world and the config folder get together
     */
    public record Sizes(int worldMb, int packMb, int smallFiles) {

        /** The sizes the measurement uses: a world of 1 GB, a resource pack of 256 MB and 600 small files. */
        public static final Sizes DEFAULT = new Sizes(1024, 256, 600);
    }

    /**
     * One measured step.
     *
     * @param ms         how long it took, in milliseconds
     * @param heapPeakMb the highest heap use during the step, in megabytes
     */
    public record Step(long ms, double heapPeakMb) {
    }

    /**
     * Both measured steps.
     *
     * @param export the export of the test instance
     * @param load   the import of the written pack
     * @param packMb the size of the written pack, in megabytes
     */
    public record Result(Step export, Step load, double packMb) {
    }

    /**
     * Only static methods.
     */
    private PackMeasurement() {
    }

    /**
     * Finds the test instance, or creates it with its files.
     *
     * @param instances the instances of the app
     * @param idFile    the file that keeps the id of the test instance between the runs
     * @param sizes     how large a new test instance is
     * @return the test instance
     * @throws IOException if it can't be created
     */
    public static LocalInstance fixture(LocalInstances instances, Path idFile, Sizes sizes) throws IOException {
        if (Files.isRegularFile(idFile)) {
            LocalInstance known = instances.get(Files.readString(idFile, StandardCharsets.UTF_8).strip());
            if (known != null) return known;
        }
        LocalInstance instance = instances.create(INSTANCE_NAME, "1.0", "1.21.4", ModLoader.VANILLA, null);
        fill(instance.directory(), sizes);
        Files.createDirectories(idFile.getParent());
        Files.writeString(idFile, instance.id(), StandardCharsets.UTF_8);
        return instance;
    }

    /**
     * Writes the files of the test instance. The content is random, so it compresses as little as real worlds do, and
     * always the same, so every measurement writes the same pack.
     *
     * @param directory the game directory
     * @param sizes     how large the files are
     * @throws IOException if a file can't be written
     */
    static void fill(Path directory, Sizes sizes) throws IOException {
        Random random = new Random(42);
        byte[] buffer = new byte[MEGABYTE];
        Path world = Files.createDirectories(directory.resolve("saves").resolve(INSTANCE_NAME + " World"));
        Files.write(world.resolve("level.dat"), bytes(random, 4096));
        Path region = Files.createDirectories(world.resolve("region"));
        for (int index = 0; index * REGION_MB < sizes.worldMb(); index++) {
            int megabytes = Math.min(REGION_MB, sizes.worldMb() - index * REGION_MB);
            try (OutputStream output = Files.newOutputStream(region.resolve("r." + index + ".0.mca"))) {
                for (int written = 0; written < megabytes; written++) {
                    random.nextBytes(buffer);
                    output.write(buffer);
                }
            }
        }
        Path data = Files.createDirectories(world.resolve("data"));
        Path config = Files.createDirectories(directory.resolve("config"));
        for (int index = 0; index < sizes.smallFiles(); index++) {
            if (index % 2 == 0) {
                Files.write(data.resolve("map_" + index + ".dat"), bytes(random, 2048));
            } else {
                Files.writeString(config.resolve("mod" + index + ".toml"), "enabled = true\nvalue = " + random.nextInt() + "\n", StandardCharsets.UTF_8);
            }
        }
        Path packs = Files.createDirectories(directory.resolve("resourcepacks"));
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(packs.resolve(INSTANCE_NAME + ".zip")))) {
            zip.setLevel(Deflater.NO_COMPRESSION);
            zip.putNextEntry(new ZipEntry("pack.mcmeta"));
            zip.write("{\"pack\":{\"pack_format\":46,\"description\":\"Measurement\"}}".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("assets/measurement/textures/blob.bin"));
            for (int written = 0; written < sizes.packMb(); written++) {
                random.nextBytes(buffer);
                zip.write(buffer);
            }
            zip.closeEntry();
        }
    }

    /**
     * @param random the source of the bytes
     * @param size   how many
     * @return that many random bytes
     */
    private static byte[] bytes(Random random, int size) {
        byte[] bytes = new byte[size];
        random.nextBytes(bytes);
        return bytes;
    }

    /**
     * Exports the test instance as {@code .nexpack} and imports the pack again, then removes the imported instance and
     * the pack.
     *
     * @param instance  the test instance
     * @param instances the instances of the app
     * @param exporter  the export
     * @param installer the import
     * @param folder    where the pack is written for the time of the measurement
     * @return the times and the highest heap use of both steps
     * @throws IOException          if a step fails
     * @throws InterruptedException if the export is interrupted
     */
    public static Result run(LocalInstance instance, LocalInstances instances, PackExporter exporter, PackInstaller installer,
                             Path folder) throws IOException, InterruptedException {
        Path target = Files.createDirectories(folder).resolve("measurement" + PackExporter.Format.NEXPACK.extension());
        Files.deleteIfExists(target);
        try {
            resetPeaks();
            long start = System.nanoTime();
            exporter.export(instance, null, PackExporter.Format.NEXPACK, target, INCLUDED);
            Step export = new Step((System.nanoTime() - start) / 1_000_000, peakMb());
            double packMb = Files.size(target) / (double) MEGABYTE;
            resetPeaks();
            start = System.nanoTime();
            PackInstaller.Result imported = installer.importArchive(target, new PackInstaller.Options(null, null, null));
            Step load = new Step((System.nanoTime() - start) / 1_000_000, peakMb());
            instances.delete(imported.instanceId());
            return new Result(export, load, Math.round(packMb * 10) / 10.0);
        } finally {
            Files.deleteIfExists(target);
        }
    }

    /**
     * Forgets the highest use of every heap pool, so {@link #peakMb()} only covers what follows.
     */
    private static void resetPeaks() {
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP && pool.isValid()) pool.resetPeakUsage();
        }
    }

    /**
     * @return the highest use of all heap pools together since {@link #resetPeaks()}, in megabytes. The pools reach
     * their peaks at different times, so this is an upper bound
     */
    private static double peakMb() {
        long bytes = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP && pool.isValid()) bytes += pool.getPeakUsage().getUsed();
        }
        return Math.round(bytes / (double) MEGABYTE * 10) / 10.0;
    }
}

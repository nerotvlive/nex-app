package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.packs.PackExporter;
import com.zyneonstudios.apex.nexapp.integrations.packs.PackMeasurement;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.metrics.Metrics;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The commands the frontend drives the measurement with ({@code --measure}, see the Gradle task {@code measure}). They
 * are only registered while the app measures itself, a normal start doesn't know them: {@code measure.result} (the
 * result of a measured step of the frontend), {@code measure.memory} (the memory after a phase), {@code measure.prepare}
 * (creates the test instance), {@code measure.pack} (export and import of it) and {@code measure.finish} (quits).
 */
final class MeasureCommands {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Measure");

    /** How long the app may measure before it quits by itself, in case the frontend never finishes, in milliseconds. */
    private static final long LIMIT = 20 * 60_000;

    /** Not instantiable. */
    private MeasureCommands() {
    }

    /**
     * Registers the commands, only while the app measures itself, and quits the app after {@link #LIMIT}.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        if (Main.getMeasureStep() == null) return;
        router.register("measure.result", MeasureCommands::result);
        router.register("measure.memory", request -> memory(request.string("phase")));
        router.register("measure.prepare", _ -> prepare());
        router.register("measure.pack", _ -> pack());
        router.register("measure.finish", _ -> finish());
        Thread.ofPlatform().daemon().name("nex-measure-limit").start(() -> {
            try {
                Thread.sleep(LIMIT);
            } catch (InterruptedException e) {
                return;
            }
            LOGGER.warn("The measurement didn't finish in time, quitting");
            Main.stop(2);
        });
    }

    /**
     * @param request the payload contains the {@code phase}, the {@code name} and the {@code values}, an object of
     *                numbers
     * @return an empty object
     */
    private static Object result(IpcRequest request) {
        JsonNode values = request.field("values");
        if (values == null || !values.isObject()) throw IpcException.badRequest("No values");
        Map<String, Double> numbers = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> entry : values.properties()) {
            if (entry.getValue().isNumber()) numbers.put(entry.getKey(), entry.getValue().asDouble());
        }
        Metrics.get().result(request.string("phase"), request.string("name"), numbers);
        return Map.of();
    }

    /**
     * Collects the garbage first, so the heap shows what the app really keeps, then writes and returns the memory.
     *
     * @param phase the phase that just ended
     * @return the live heap, the heap taken from the system, the memory outside the heap and the threads
     */
    private static Map<String, Number> memory(String phase) {
        MemoryMXBean bean = ManagementFactory.getMemoryMXBean();
        bean.gc();
        Map<String, Number> values = new LinkedHashMap<>();
        values.put("heapLiveMb", megabytes(bean.getHeapMemoryUsage().getUsed()));
        values.put("heapCommittedMb", megabytes(bean.getHeapMemoryUsage().getCommitted()));
        values.put("nonHeapMb", megabytes(bean.getNonHeapMemoryUsage().getUsed()));
        values.put("threads", ManagementFactory.getThreadMXBean().getThreadCount());
        Metrics.get().result("memory", phase == null ? "?" : phase, values);
        return values;
    }

    /**
     * Creates the test instance if it doesn't exist yet.
     *
     * @return how long it took, in milliseconds
     */
    private static Map<String, Number> prepare() {
        long start = System.nanoTime();
        fixture();
        long ms = (System.nanoTime() - start) / 1_000_000;
        Metrics.get().result("prepare", "fixture", Map.of("ms", ms));
        return Map.of("ms", ms);
    }

    /**
     * Exports the test instance and imports it again.
     *
     * @return the times, the highest heap use and the size of the pack
     */
    private static Map<String, Number> pack() {
        try {
            PackMeasurement.Result result = PackMeasurement.run(fixture(), Main.getNEXApp().getInstances(),
                    new PackExporter(ContentCommands.manager().cache()), PackCommands.installer(), Main.getAppDirectory().resolve("temp"));
            Metrics.get().result("pack", "export", Map.of("ms", result.export().ms(), "heapPeakMb", result.export().heapPeakMb(), "packMb", result.packMb()));
            Metrics.get().result("pack", "import", Map.of("ms", result.load().ms(), "heapPeakMb", result.load().heapPeakMb()));
            return Map.of("exportMs", result.export().ms(), "importMs", result.load().ms());
        } catch (IOException e) {
            LOGGER.warn("The pack measurement failed: " + e.getMessage());
            throw IpcException.internal("The pack measurement failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * @return the test instance, created if it doesn't exist yet
     */
    private static LocalInstance fixture() {
        Path idFile = Main.getAppDirectory().resolve("measurement-instance.txt");
        try {
            return PackMeasurement.fixture(Main.getNEXApp().getInstances(), idFile, PackMeasurement.Sizes.DEFAULT);
        } catch (IOException e) {
            LOGGER.warn("The test instance couldn't be created: " + e.getMessage());
            throw IpcException.internal("The test instance couldn't be created");
        }
    }

    /**
     * Writes a last snapshot and quits the app shortly after the answer.
     *
     * @return an empty object
     */
    private static Object finish() {
        Metrics.get().result("memory", "end", Map.of("threads", ManagementFactory.getThreadMXBean().getThreadCount()));
        LOGGER.info("Measurement step " + Main.getMeasureStep() + " done, quitting");
        Thread.ofPlatform().daemon().name("nex-measure-finish").start(() -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                return;
            }
            Main.stop(0);
        });
        return Map.of();
    }

    /**
     * @param bytes a size in bytes
     * @return the size in megabytes, rounded to one decimal
     */
    private static double megabytes(long bytes) {
        return Math.round(bytes / 1024.0 / 1024.0 * 10) / 10.0;
    }
}

package com.zyneonstudios.apex.nexapp.integrations.packs;

import com.zyneonstudios.apex.nexapp.integrations.content.ContentCache;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentPlatforms;
import com.zyneonstudios.apex.nexapp.integrations.modrinth.ModrinthApi;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks the pack part of the measurement with a small test instance. */
class PackMeasurementTest {

    /** A temporary folder per test. */
    @TempDir
    Path folder;

    /**
     * The test instance is created once and found again, export and import leave no instance and no pack behind.
     *
     * @throws Exception if a step fails
     */
    @Test
    void exportsAndImportsTheTestInstance() throws Exception {
        ContentPlatforms.modrinth(new ModrinthApi("http://127.0.0.1:1", "test"));
        LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
        Path idFile = folder.resolve("measurement-instance.txt");
        PackMeasurement.Sizes sizes = new PackMeasurement.Sizes(40, 2, 10);
        LocalInstance instance = PackMeasurement.fixture(instances, idFile, sizes);
        assertEquals(instance.id(), PackMeasurement.fixture(instances, idFile, sizes).id());
        Path region = instance.directory().resolve("saves").resolve(PackMeasurement.INSTANCE_NAME + " World").resolve("region");
        assertEquals(40L * 1024 * 1024, Files.size(region.resolve("r.0.0.mca")) + Files.size(region.resolve("r.1.0.mca")));
        PackMeasurement.Result result = PackMeasurement.run(instance, instances, new PackExporter(new ContentCache(folder.resolve("cache"))),
                new PackInstaller(instances, folder.resolve("packs")), folder.resolve("temp"));
        assertTrue(result.packMb() > 40);
        assertTrue(result.export().heapPeakMb() > 0);
        assertEquals(1, instances.list().size());
        try (var files = Files.list(folder.resolve("temp"))) {
            assertFalse(files.findAny().isPresent());
        }
    }
}

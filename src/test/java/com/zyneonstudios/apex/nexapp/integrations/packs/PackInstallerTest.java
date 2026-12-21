package com.zyneonstudios.apex.nexapp.integrations.packs;

import com.sun.net.httpserver.HttpServer;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentPlatforms;
import com.zyneonstudios.apex.nexapp.integrations.modrinth.ModrinthApi;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests installing Modrinth packs and the checks for paths and hosts.
 */
class PackInstallerTest {

    /** A temporary folder per test. */
    @TempDir
    Path folder;

    /**
     * @return a {@code .mrpack} with an index and one override
     * @throws IOException if writing fails
     */
    private static byte[] mrpack() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("modrinth.index.json"));
            zip.write(("{\"formatVersion\":1,\"game\":\"minecraft\",\"versionId\":\"2.0\",\"name\":\"Pack\",\"files\":[],"
                    + "\"dependencies\":{\"minecraft\":\"1.21.4\",\"fabric-loader\":\"0.16.9\"}}").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("overrides/config/test.txt"));
            zip.write("hello".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    /**
     * A Modrinth pack becomes a linked Fabric instance with its overrides; editable is off and auto updates on.
     *
     * @throws Exception if the server or the install fails
     */
    @Test
    void installsModrinthPack() throws Exception {
        byte[] pack = mrpack();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:";
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            byte[] body;
            if (path.equals("/project/P1")) {
                body = "{\"id\":\"P1\",\"slug\":\"pack\",\"title\":\"Cool Pack\",\"project_type\":\"modpack\",\"description\":\"Short\",\"body\":\"# Long\"}".getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/version/V1")) {
                String url = base + server.getAddress().getPort() + "/files/pack.mrpack";
                body = ("{\"id\":\"V1\",\"project_id\":\"P1\",\"version_number\":\"2.0\",\"files\":[{\"filename\":\"pack.mrpack\",\"primary\":true,\"url\":\"" + url + "\",\"size\":" + pack.length + "}]}").getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/files/pack.mrpack")) {
                body = pack;
            } else {
                body = "{}".getBytes(StandardCharsets.UTF_8);
            }
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            ContentPlatforms.modrinth(new ModrinthApi(base + server.getAddress().getPort(), "test"));
            LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
            PackInstaller installer = new PackInstaller(instances, folder.resolve("packs"));
            PackInstaller.Result result = installer.installModrinth("P1", "V1", new PackInstaller.Options(null, null, null));
            LocalInstance instance = instances.get(result.instanceId());
            assertNotNull(instance);
            assertEquals("Cool Pack", instance.name());
            assertEquals("1.21.4", instance.minecraftVersion());
            assertEquals(ModLoader.FABRIC, instance.loader());
            assertEquals("0.16.9", instance.loaderVersion());
            assertTrue(instance.autoUpdate());
            assertFalse(instance.editable());
            assertEquals("hello", Files.readString(instance.directory().resolve("config").resolve("test.txt")));
            PackLink link = PackLink.read(instance.directory());
            assertNotNull(link);
            assertEquals("modrinth", link.source());
            assertEquals("V1", link.versionId());
            assertEquals(java.util.List.of("config/test.txt"), link.files());
        } finally {
            server.stop(0);
        }
    }

    /**
     * Paths that leave the game directory and hosts the format doesn't allow are refused.
     */
    @Test
    void refusesUnsafeValues() {
        assertThrows(IOException.class, () -> PackInstaller.safePath("../evil.jar"));
        assertThrows(IOException.class, () -> PackInstaller.safePath("/abs/x"));
        assertThrows(IOException.class, () -> PackInstaller.safePath("C:/x"));
        assertTrue(PackInstaller.allowedHost("https://cdn.modrinth.com/data/x.jar"));
        assertFalse(PackInstaller.allowedHost("http://cdn.modrinth.com/data/x.jar"));
        assertFalse(PackInstaller.allowedHost("https://evil.example/x.jar"));
    }
}

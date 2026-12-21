package com.zyneonstudios.apex.nexapp.integrations.content;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.curseforge.CurseforgeApi;
import com.zyneonstudios.apex.nexapp.integrations.modrinth.ModrinthApi;
import com.zyneonstudios.apex.nexapp.ipc.commands.CurseforgeCommands;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;

import java.util.List;
import java.util.Locale;

/**
 * The platforms content comes from and how their names for mod loaders map to the ones of the app.
 */
public final class ContentPlatforms {

    /** The source name of Modrinth. */
    public static final String MODRINTH = "modrinth";

    /** The source name of CurseForge. */
    public static final String CURSEFORGE = "curseforge";

    /** The shared Modrinth client, created on first use. */
    private static volatile ModrinthApi modrinth;

    /**
     * Only static methods.
     */
    private ContentPlatforms() {
    }

    /**
     * @return the Modrinth client with a user agent that names the app and its version
     */
    public static ModrinthApi modrinth() {
        ModrinthApi api = modrinth;
        if (api == null) {
            String version = Main.getNEXApp() == null ? "dev" : Main.getNEXApp().getVersion();
            api = new ModrinthApi(ModrinthApi.DEFAULT_URL, "ZyneonStudios/NEX-App/" + version + " (https://github.com/nerotvlive/nex-app)");
            modrinth = api;
        }
        return api;
    }

    /**
     * Replaces the Modrinth client, for tests.
     *
     * @param api the client
     */
    public static void modrinth(ModrinthApi api) {
        modrinth = api;
    }

    /**
     * @return the CurseForge client of the app
     */
    public static CurseforgeApi curseforge() {
        return CurseforgeCommands.api();
    }

    /**
     * @param loader the mod loader of an instance
     * @return the Modrinth loader names whose mods run on it (Quilt also runs Fabric mods), empty for Vanilla
     */
    public static List<String> modrinthLoaders(ModLoader loader) {
        return switch (loader) {
            case FABRIC -> List.of("fabric");
            case QUILT -> List.of("quilt", "fabric");
            case FORGE -> List.of("forge");
            case NEOFORGE -> List.of("neoforge");
            case VANILLA -> List.of();
        };
    }

    /**
     * @param loader the mod loader of an instance
     * @return the CurseForge loader names, in lower case, whose mods run on it, empty for Vanilla
     */
    public static List<String> curseforgeLoaders(ModLoader loader) {
        return modrinthLoaders(loader);
    }

    /**
     * @param gameVersions the game versions of a CurseForge file, which also name loaders and sides
     * @param loader       the mod loader of the instance
     * @return {@code true} if the file names a loader that fits, or names none at all
     */
    public static boolean curseforgeFits(List<String> gameVersions, ModLoader loader) {
        List<String> wanted = curseforgeLoaders(loader);
        boolean namesLoader = false;
        for (String value : gameVersions) {
            String name = value.toLowerCase(Locale.ROOT);
            if (List.of("forge", "fabric", "quilt", "neoforge").contains(name)) {
                namesLoader = true;
                if (wanted.contains(name)) return true;
            }
        }
        return !namesLoader;
    }
}

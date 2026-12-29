package com.zyneonstudios.apex.nexapp.integrations.content;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.curseforge.CurseforgeApi;
import com.zyneonstudios.apex.nexapp.integrations.modrinth.ModrinthApi;
import com.zyneonstudios.apex.nexapp.integrations.nex.RemoteZyndex;
import com.zyneonstudios.apex.nexapp.integrations.nex.ZyndexSources;
import com.zyneonstudios.apex.nexapp.ipc.commands.CurseforgeCommands;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;

import java.nio.file.Path;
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

    /** The source name of NEX, the pack index of the NEX App. */
    public static final String NEX = "nex";

    /** The address of the index of NEX. */
    public static final String NEX_URL = "https://zyneonapex.github.io/nex-repository/zyndex/index.json";

    /** The reader of NEX, created on first use. */
    private static volatile RemoteZyndex nex;

    /** The indexes the user added as search sources, created on first use. */
    private static volatile ZyndexSources zyndexSources;

    /** The shared Modrinth client, created on first use. */
    private static volatile ModrinthApi modrinth;

    /** The CurseForge client that replaces the one of the app, {@code null} for the one of the app. */
    private static volatile CurseforgeApi curseforge;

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
     * @return the reader of NEX; its files are kept in {@code <app>/cache/zyndex}
     */
    public static RemoteZyndex nex() {
        RemoteZyndex index = nex;
        if (index == null) {
            index = new RemoteZyndex(NEX_URL, Main.getAppDirectory() == null ? null : Main.getAppDirectory().resolve("cache").resolve("zyndex"));
            nex = index;
        }
        return index;
    }

    /**
     * Replaces the reader of NEX, for tests.
     *
     * @param index the reader
     */
    public static void nex(RemoteZyndex index) {
        nex = index;
    }

    /**
     * @return the indexes the user added, kept in {@code <app>/data/searchSources.json}
     */
    public static ZyndexSources zyndexSources() {
        ZyndexSources current = zyndexSources;
        if (current == null) {
            synchronized (ContentPlatforms.class) {
                current = zyndexSources;
                if (current == null) {
                    Path app = Main.getAppDirectory();
                    current = new ZyndexSources(app.resolve("data").resolve("searchSources.json"), app.resolve("cache").resolve("zyndex"));
                    zyndexSources = current;
                }
            }
        }
        return current;
    }

    /**
     * Replaces the added indexes, for tests.
     *
     * @param sources the indexes
     */
    public static void zyndexSources(ZyndexSources sources) {
        zyndexSources = sources;
    }

    /**
     * @param source a source name
     * @return {@code true} for NEX and the indexes the user added, whose packs are read from Zyndex 2 indexes
     */
    public static boolean isZyndex(String source) {
        return NEX.equals(source) || ZyndexSources.isAdded(source);
    }

    /**
     * @param source {@code nex} or the id of an added index
     * @return the reader of the index, {@code null} if the source is unknown
     */
    public static RemoteZyndex zyndex(String source) {
        if (NEX.equals(source)) return nex();
        if (ZyndexSources.isAdded(source)) return zyndexSources().reader(source);
        return null;
    }

    /**
     * @return the CurseForge client of the app
     */
    public static CurseforgeApi curseforge() {
        CurseforgeApi api = curseforge;
        return api != null ? api : CurseforgeCommands.api();
    }

    /**
     * Replaces the CurseForge client, for tests.
     *
     * @param api the client, {@code null} for the one of the app again
     */
    public static void curseforge(CurseforgeApi api) {
        curseforge = api;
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

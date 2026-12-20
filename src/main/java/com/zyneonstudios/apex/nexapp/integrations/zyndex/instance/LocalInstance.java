package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types.ZyndexModpack;
import com.zyneonstudios.apex.nexapp.minecraft.GameTarget;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Path;

/**
 * A game instance on this computer. It is a modpack version of the local Zyndex with a few extra values: the name,
 * the creation time, the last start and the settings that differ from the defaults.
 *
 * <p>The modpack values are used like this: {@link #version()} is the version of the instance, the first entry of
 * {@link #gameVersions()} is the Minecraft version, the first entry of {@link #modLoaders()} is the mod loader,
 * {@link #filePath()} is the game directory and {@link #fileName()} the name of that folder.
 */
public interface LocalInstance extends ZyndexModpack {

    /**
     * @return the name shown in the library
     */
    String name();

    /**
     * @return the Minecraft version, for example {@code 1.21.4}
     */
    String minecraftVersion();

    /**
     * @return the mod loader, {@link ModLoader#VANILLA} if none is set
     */
    ModLoader loader();

    /**
     * @return the version of the mod loader, {@code null} for Vanilla or the recommended version
     */
    String loaderVersion();

    /**
     * @return the game directory of the instance, the folder with its {@code nexInstance.json}
     */
    Path directory();

    /**
     * @return when the instance was created, in milliseconds since the epoch
     */
    long created();

    /**
     * @return when the instance was last started, in milliseconds since the epoch, {@code null} if never
     */
    Long lastPlayed();

    /**
     * @return the id of the installed game version (for example the id of the Fabric profile) that this instance
     * started with last time, {@code null} if it never started
     */
    String installedVersion();

    /**
     * @return a copy of the settings of this instance that differ from the defaults, from its {@code nexSettings.json},
     * see {@link InstanceSettings}
     */
    ObjectNode settings();

    /**
     * @return the modpack resource this instance is the latest version of: title, summary, description, style,
     * categories and the other values of the index entry
     */
    ZyndexResource resource();

    /**
     * @return the Minecraft version and mod loader to install for this instance
     */
    default GameTarget target() {
        return new GameTarget(minecraftVersion(), loader(), loaderVersion());
    }
}

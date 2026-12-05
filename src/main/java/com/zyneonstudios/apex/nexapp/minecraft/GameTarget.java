package com.zyneonstudios.apex.nexapp.minecraft;

import java.util.Objects;

/**
 * What should be installed: a Minecraft version and optionally a mod loader.
 *
 * @param minecraftVersion the Minecraft version, for example {@code 1.21.1}
 * @param loader           the mod loader, {@link ModLoader#VANILLA} for none
 * @param loaderVersion    the version of the mod loader, {@code null} for the recommended or latest one
 */
public record GameTarget(String minecraftVersion, ModLoader loader, String loaderVersion) {

    /**
     * Checks the values.
     *
     * @param minecraftVersion the Minecraft version
     * @param loader           the mod loader, {@code null} is treated as {@link ModLoader#VANILLA}
     * @param loaderVersion    the loader version, blank values are treated as {@code null}
     */
    public GameTarget {
        Objects.requireNonNull(minecraftVersion, "minecraftVersion");
        loader = loader == null ? ModLoader.VANILLA : loader;
        loaderVersion = loaderVersion == null || loaderVersion.isBlank() ? null : loaderVersion.strip();
    }

    /**
     * @param minecraftVersion the Minecraft version
     * @return a target without mod loader
     */
    public static GameTarget vanilla(String minecraftVersion) {
        return new GameTarget(minecraftVersion, ModLoader.VANILLA, null);
    }
}

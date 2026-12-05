package com.zyneonstudios.apex.nexapp.minecraft;

/**
 * The mod loaders a game can be installed with.
 */
public enum ModLoader {

    /** Plain Minecraft without a mod loader. */
    VANILLA,
    /** Fabric, installed from the Fabric meta server. */
    FABRIC,
    /** Quilt, installed from the Quilt meta server. */
    QUILT,
    /** Minecraft Forge, installed by running its installer profile. */
    FORGE,
    /** NeoForge, installed by running its installer profile. */
    NEOFORGE
}

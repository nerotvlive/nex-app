package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

/**
 * Supported resource types.
 */
public enum ZyndexResourceType {

    /** A resource with custom version metadata. */
    CUSTOM,
    /** A Minecraft data pack. */
    DATAPACK,
    /** A downloadable file. */
    FILE,
    /** An individual Minecraft mod. */
    MOD,
    /** A distribution of mods and game configuration. */
    MOD_PACK,
    /** A Minecraft resource pack. */
    RESOURCE_PACK,
    /** A shader pack. */
    SHADER_PACK,
    /** A saved Minecraft world. */
    WORLD
}

package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexPackFormat;

/**
 * A Minecraft data or resource pack with compatibility information from pack.mcmeta.
 * The format bounds can also describe the supported_formats range of older packs.
 */
public interface ZyndexMinecraftPack extends ZyndexFile {

    /** {@return the legacy pack_format value, or null if absent or unspecified} */
    Integer packFormat();

    /**
     * Returns the inclusive lower format bound, using minor version 0 for a major-only minimum.
     *
     * @return the minimum supported format, or null if unspecified
     */
    ZyndexPackFormat minPackFormat();

    /**
     * Returns the inclusive upper format bound, using Integer.MAX_VALUE as the minor version
     * when the pack accepts any minor version of the given major version.
     *
     * @return the maximum supported format, or null if unspecified
     */
    ZyndexPackFormat maxPackFormat();
}

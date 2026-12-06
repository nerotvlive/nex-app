package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;

/** A distributable Minecraft world save. */
public interface ZyndexWorld extends ZyndexModdedFile {

    /** {@return {@link ZyndexResourceType#WORLD}} */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.WORLD;
    }

    /** {@return the world's saved Minecraft DataVersion from level.dat, or null if unspecified} */
    Integer dataVersion();

    /** {@return the relative archive directory containing level.dat, an empty string for the archive root, or null if unknown} */
    String worldDirectory();
}

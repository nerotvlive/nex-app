package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;

/** An individual Minecraft mod. */
public interface ZyndexMod extends ZyndexModdedFile {

    /** {@return {@link ZyndexResourceType#MOD}} */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.MOD;
    }

    /** {@return the mod identifiers provided by this file, or an empty array if unspecified} */
    String[] modIds();

    /** {@return the minimum required Java major version, or null if unspecified} */
    Integer minimumJavaVersion();
}
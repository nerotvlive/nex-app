package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;

/** A data pack that adds or changes server-side Minecraft game data. */
public interface ZyndexDatapack extends ZyndexMinecraftPack {

    /** {@return {@link ZyndexResourceType#DATAPACK}} */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.DATAPACK;
    }

    /** {@return the Minecraft feature flags required by this pack, or an empty array if none are declared} */
    String[] requiredFeatures();
}
package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;

/** A resource pack that changes Minecraft assets such as textures, sounds and models. */
public interface ZyndexResourcepack extends ZyndexMinecraftPack {

    /** {@return {@link ZyndexResourceType#RESOURCE_PACK}} */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.RESOURCE_PACK;
    }

    /** {@return the advertised base texture resolution in pixels, or null for mixed or unspecified resolutions} */
    Integer textureResolution();
}
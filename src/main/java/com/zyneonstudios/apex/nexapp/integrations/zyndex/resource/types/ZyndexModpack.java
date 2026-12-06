package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;

public interface ZyndexModpack extends ZyndexFile {

    /**
     * Overrides the resource type from FILE to MOD_PACK
     * @return defaults to MOD_PACK
     */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.MOD_PACK;
    }

    /** @return if the pack should auto update */
    boolean autoUpdate();

    /** @return if the pack is editable */
    boolean editable();
}
package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;

public interface ZyndexWorld extends ZyndexFile {

    /**
     * Overrides the resource type from FILE to WORLD
     * @return defaults to WORLD
     */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.WORLD;
    }
}
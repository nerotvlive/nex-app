package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;

public interface ZyndexDatapack extends ZyndexFile {

    /**
     * Overrides the resource type from FILE to DATAPACK
     * @return defaults to DATAPACK
     */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.DATAPACK;
    }
}
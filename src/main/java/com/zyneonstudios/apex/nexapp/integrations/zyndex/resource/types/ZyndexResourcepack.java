package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;

public interface ZyndexResourcepack extends ZyndexFile {

    /**
     * Overrides the resource type from FILE to RESOURCE_PACK
     * @return defaults to RESOURCE_PACK
     */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.RESOURCE_PACK;
    }
}
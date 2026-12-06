package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;

public interface ZyndexMod extends ZyndexFile {

    /**
     * Overrides the resource type from FILE to MOD
     * @return defaults to MOD
     */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.MOD;
    }
}
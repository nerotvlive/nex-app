package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;

public interface ZyndexShaderpack extends ZyndexFile {

    /**
     * Overrides the resource type from FILE to SHADER_PACK
     * @return defaults to SHADER_PACK
     */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.SHADER_PACK;
    }
}
package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;

import java.util.Map;

/** A shader pack for Minecraft's rendering pipeline. */
public interface ZyndexShaderpack extends ZyndexFile {

    /** {@return {@link ZyndexResourceType#SHADER_PACK}} */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.SHADER_PACK;
    }

    /** {@return the supported shader loader IDs, such as iris or optifine, or an empty array if unspecified} */
    String[] shaderLoaders();

    /** {@return the declared version requirements by shader loader ID, or an empty map if unspecified} */
    Map<String, String> shaderLoaderVersions();

    /** {@return the minimum required OpenGL version, or null if unspecified} */
    String minimumOpenGlVersion();
}
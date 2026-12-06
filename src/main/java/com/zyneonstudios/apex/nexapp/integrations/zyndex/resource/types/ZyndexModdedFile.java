package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import java.util.Map;

/** A Minecraft file that declares which mod loaders can load it. */
public interface ZyndexModdedFile extends ZyndexFile {

    /** {@return the supported loader IDs, including vanilla for unmodded worlds, or an empty array if unspecified} */
    String[] modLoaders();

    /** {@return version requirements by loader ID, in each loader's own syntax, or an empty map if unspecified} */
    Map<String, String> modLoaderVersions();
}

package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

/** Metadata describing a resource in an index. */
public interface ZyndexResource {

    /** @return the display title */
    String getTitle();
    /** @return the identifier */
    String getId();
    /** @return the slug */
    String getSlug();
    /** @return the version */
    String getVersion();

    /** @return the short summary */
    String getSummary();
    /** @return the full description */
    String getDescription();

    /** @return the resource categories */
    ZyndexResourceCategory[] getCategories();
    /** @return the supported environment */
    ZyndexResourceEnvironment getEnvironment();

    /** Supported resource types. */
    enum ZyndexResourceType {
        CUSTOM,
        DATAPACK,
        FILE,
        MOD,
        MOD_PACK,
        RESOURCE_PACK,
        SHADER_PACK,
        WORLD
    }

}

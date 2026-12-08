package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;

/** A distributable modpack and its launch compatibility metadata. */
public interface ZyndexModpack extends ZyndexModdedFile {

    /** {@return {@link ZyndexResourceType#MOD_PACK}} */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.MOD_PACK;
    }

    /** {@return the archive or manifest format ID, such as modrinth or curseforge, or null if unspecified} */
    String archiveFormat();

    /** {@return the minimum required Java major version, or null if unspecified} */
    Integer minimumJavaVersion();

    /** {@return whether the pack supports automatic updates} */
    boolean autoUpdate();

    /** {@return whether the pack is editable} */
    boolean editable();
}
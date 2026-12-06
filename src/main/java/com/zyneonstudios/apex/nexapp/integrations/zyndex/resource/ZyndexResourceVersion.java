package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

import java.net.URL;

public interface ZyndexResourceVersion {

    /** @return the type of the version as ZyndexResourceVersionType enum */
    ZyndexResourceVersionType versionType();

    /** @return the type of the Zyndex resource as ZyndexResourceType enum */
    ZyndexResourceType type();

    /** @return the download URL of this version */
    URL downloadUrl();

    /** @return the publisher of this version */
    String publisher();

    String[] gameVersions();
}